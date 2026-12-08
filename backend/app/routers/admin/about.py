"""B 端关于路由：暴露系统元信息 + 检查更新。

端点：
- GET /admin/api/v1/about            返回 _build_info.py 写入的版本/日期/SHA
- GET /admin/api/v1/about/check-update 比对本地版本与远端最新版本

设计要点：
- 仅查询公开仓库的 release 元信息，不携带任何认证 token
- 失败安全降级：网络/限速/解析错误时返回 has_update=False, source='local'，
  避免 /check-update 端点 500 污染前端更新检查逻辑
- 缓存 5 分钟内复用上次结果，避免触发 GitHub 限速（60/小时/IP）
"""
from __future__ import annotations

import platform as _platform
import re
import sys
import time
from datetime import datetime, timedelta, timezone
from typing import Any
from urllib.parse import urlparse

import httpx
from fastapi import APIRouter, Depends, HTTPException
from loguru import logger

from app.core.auth import AdminPayload, require_admin
from app.core.response import success
from app.services.upgrade_service import (
    get_upgrade_state,
    pick_release_asset,
    start_upgrade,
)

router = APIRouter(prefix="/admin/api/v1/about", tags=["关于"])

# 项目仓库（用于检查更新与 release_url 跳转）
# 从 settings.REPO_URL 读取（用户可在 .env 中配置），避免硬编码占位符
# 留空时 check-update 端点自动降级为本地版本检测
from app.config import get_settings as _get_settings

# clone URL 常见的 `.git` 后缀（统一在这里定义，避免同一正则散落多处）
_GIT_SUFFIX_PATTERN = r"\.git$"


def _clean_repo_web_url(repo_url: str) -> str:
    """规范化仓库网页地址：去空白/尾斜杠/query/fragment，并去掉 clone 的 .git 后缀。"""
    raw = (repo_url or "").strip()
    if not raw:
        return ""
    parsed = urlparse(raw)
    if parsed.scheme and parsed.netloc:
        path = re.sub(_GIT_SUFFIX_PATTERN, "", parsed.path.rstrip("/"), flags=re.IGNORECASE)
        return f"{parsed.scheme}://{parsed.netloc}{path}"
    return re.sub(_GIT_SUFFIX_PATTERN, "", raw.rstrip("/"), flags=re.IGNORECASE)


_REPO_URL = _clean_repo_web_url(_get_settings().REPO_URL)


def _build_releases_api_url(repo_url: str) -> str:
    """由仓库网页地址推导 GitHub Releases API 地址。

    仓库地址是给人看的 `https://github.com/{owner}/{repo}`，直接拼
    `/releases/latest` 会落到网页路由并返回 302，后台把 302 记为
    bad_response，更新检查永远无法确认。GitHub 的 release 数据必须走
    `api.github.com/repos/{owner}/{repo}/releases/latest`。
    非 GitHub 地址保持旧的拼接方式，避免影响自建 Git 服务。

    兼容 clone URL 的 `.git` 后缀、http/https、`www.github.com` 以及带
    query/fragment 的粘贴地址——这些写法都要落到同一个 API，而不是网页 URL。
    """
    cleaned = _clean_repo_web_url(repo_url)
    if not cleaned:
        return ""
    parsed = urlparse(cleaned)
    hostname = (parsed.hostname or "").lower()
    if hostname in {"github.com", "www.github.com"}:
        parts = [p for p in parsed.path.strip("/").split("/") if p]
        if len(parts) >= 2:
            owner = parts[0]
            repo = re.sub(_GIT_SUFFIX_PATTERN, "", parts[1], flags=re.IGNORECASE)
            return f"https://api.github.com/repos/{owner}/{repo}/releases/latest"
    return f"{cleaned}/releases/latest"


_RELEASES_API = _build_releases_api_url(_REPO_URL)
_RELEASE_URL = f"{_REPO_URL}/releases" if _REPO_URL else ""
_PRODUCT_NAME = "MorningBrief"

# UTC+8 时区（构建日期/检查时间统一使用，与项目其他模块一致）
_CST = timezone(timedelta(hours=8))

# 缓存窗口：5 分钟内复用上次成功结果，避免每次轮询都打 GitHub API 触发限速
# GitHub 公共 API 未认证限速为 60 次/小时/IP，5 分钟缓存可将上限压到 12 次/小时
_CACHE_TTL_SECONDS = 300
# HTTP 请求超时：连接 3s + 读取 5s，避免 GitHub API 偶发慢响应阻塞 check-update
_HTTP_TIMEOUT = httpx.Timeout(connect=3.0, read=5.0, write=1.0, pool=1.0)
# 请求头：GitHub API 要求 User-Agent 标识客户端；不携带任何 token
_HTTP_HEADERS = {
    "User-Agent": "MorningBrief-UpdateChecker/1.0",
    "Accept": "application/vnd.github+json",
}

# 内存缓存：进程级单例，所有请求共享
# 为什么不用 functools.lru_cache：lru_cache 无法缓存异常分支，
# 且这里需要存储 _cached_at 时间戳
_cache: dict[str, Any] = {"data": None, "fetched_at": 0.0}


def _safe_build_info() -> dict[str, str]:
    """读取 _build_info.py，缺字段兜底为 'unknown'。

    try/except 防止 _build_info.py 缺失或字段被删导致 About 页崩溃。
    """
    try:
        from app import _build_info  # type: ignore[attr-defined]
    except Exception:
        return {"version": "unknown", "build_date": "unknown", "git_sha": "unknown"}
    return {
        "version": getattr(_build_info, "__version__", "unknown"),
        "build_date": getattr(_build_info, "build_date", "unknown"),
        "git_sha": getattr(_build_info, "git_sha", "unknown"),
    }


def _now_iso() -> str:
    """当前 UTC+8 时间 ISO 字符串（秒精度）。"""
    return datetime.now(_CST).isoformat(timespec="seconds")


# ---------------------------------------------------------------------------
# 版本号比较：semver 核心 + 项目自用的第四段构建序号
# ---------------------------------------------------------------------------
# 项目版本是 1.0.20261117.003 这种四段格式，只取前三段会把 .003/.004 看成同一个版本，
# 更新检查会静默显示「已是最新」。这里允许三段及以上的纯数字段，比较时按最长位补零。
_VERSION_RE = re.compile(
    r"^[vV]?(\d+\.\d+\.\d+(?:\.\d+)*)(?:[-+][0-9A-Za-z.-]+)*$"
)


def _parse_version(raw: str) -> tuple[int, ...] | None:
    """解析 'v1.2.3' / '1.2.3' / '1.0.20261117.003' / 'v1.2.3-beta' 为整数元组。

    非版本号（如 'unknown'、'main'、空串）返回 None，
    比较时按保守策略处理，保证 has_update 永远不会误判为 True。
    """
    if not raw or raw == "unknown":
        return None
    m = _VERSION_RE.match(raw.strip())
    if not m:
        return None
    return tuple(int(part) for part in m.group(1).split("."))


def _is_newer(current: str, latest: str) -> bool:
    """latest 是否严格大于 current。

    任一端无法解析时返回 False（保守策略，避免误报让用户徒劳升级）。
    为什么不 fallback 到 (0,0,0)：current='unknown' 时若按 (0,0,0) 比较，
    任何远端 release 都会被判为「有更新」，让用户徒劳升级。
    两端段数不同时按长的那端补零，避免 1.0.20261117 被误判为小于 1.0.20261117.003。
    """
    c = _parse_version(current)
    l = _parse_version(latest)
    if c is None or l is None:
        return False
    width = max(len(c), len(l))
    c = c + (0,) * (width - len(c))
    l = l + (0,) * (width - len(l))
    return l > c


# ---------------------------------------------------------------------------
# GitHub Releases API 调用
# ---------------------------------------------------------------------------

def _build_local_response(
    current: str, *, error: str | None = None, reason: str | None = None
) -> dict[str, Any]:
    """构造降级响应：网络失败或缓存未命中时使用。

    为什么失败时仍返回 has_update=False 而非 5xx：
    /admin/api/v1/about/check-update 是元信息端点，500 会污染前端更新检查逻辑，
    返回 200 + source='local' + reason/error 让前端按需提示。

    source='local' 的含义是「没能确认」，不是「已是最新」——UI 不得据此显示
    绿色「已是最新」（M94）。reason 给机器判定，error 给人读的一句话。
    """
    resp: dict[str, Any] = {
        "current": current,
        "latest": current,
        "has_update": False,
        "release_url": _RELEASE_URL,
        "checked_at": _now_iso(),
        "source": "local",
    }
    if reason:
        resp["reason"] = reason
        resp["error"] = error or _UPDATE_REASON_TEXT.get(reason, "暂时无法确认是否有新版本")
    elif error:
        resp["error"] = error
    return resp


# 降级原因 → 用户可读文案（前端直接展示，不再自行猜测错误类型）
_UPDATE_REASON_TEXT: dict[str, str] = {
    "repo_not_configured": "未配置代码仓库地址（REPO_URL），已跳过更新检查",
    "no_release": "代码仓库暂无正式发布版本",
    "rate_limited": "更新服务访问受限（GitHub 频率限制），请稍后重试",
    "network": "无法连接更新服务，请检查网络后重试",
    "bad_response": "更新服务返回异常，请稍后重试",
}


async def _fetch_latest_release() -> tuple[dict[str, Any] | None, str]:
    """调用 GitHub Releases API 获取最新 release，同时返回失败原因。

    返回 (release, "")；失败时为 (None, reason)，reason 取值见 _UPDATE_REASON_TEXT。
    任何异常都吞掉并记录日志——这个端点不允许 500。
    """
    try:
        async with httpx.AsyncClient(timeout=_HTTP_TIMEOUT, headers=_HTTP_HEADERS) as client:
            resp = await client.get(_RELEASES_API)
        # 404：仓库无任何 release（仅 tag 或预发布），不是错误，正常降级
        if resp.status_code == 404:
            logger.info("[about] GitHub 返回 404：仓库暂无正式 release")
            return None, "no_release"
        # 403 通常为限速触发（GitHub 未认证 60/小时/IP）
        if resp.status_code == 403:
            remaining = resp.headers.get("X-RateLimit-Remaining", "?")
            logger.warning(
                "[about] GitHub API 限速或拒绝访问 (403)，剩余配额={}", remaining
            )
            return None, "rate_limited"
        if resp.status_code != 200:
            logger.warning("[about] GitHub API 非预期状态码: {}", resp.status_code)
            return None, "bad_response"
        data = resp.json()
        # 必要字段缺失视为无效响应
        if not isinstance(data, dict) or "tag_name" not in data:
            logger.warning("[about] GitHub API 响应缺少 tag_name 字段")
            return None, "bad_response"
        return {
            "tag_name": str(data.get("tag_name", "")).strip(),
            "html_url": str(data.get("html_url", _RELEASE_URL)),
            "published_at": str(data.get("published_at", "")),
            "name": str(data.get("name", "")),
            # 更新包资产：供前端"立即更新"一键下载安装；无 zip 时为 None
            "asset": pick_release_asset(data),
        }, ""
    except httpx.TimeoutException:
        logger.warning("[about] GitHub API 请求超时，降级返回本地版本")
        return None, "network"
    except httpx.HTTPError as e:
        logger.warning("[about] GitHub API 网络错误: {}", e)
        return None, "network"
    except Exception as e:
        # JSON 解析、未知异常等：吞掉防止 check-update 端点 500
        logger.warning("[about] GitHub API 未知异常: {}", e)
        return None, "bad_response"


@router.get("")
async def get_about(
    admin: AdminPayload = Depends(require_admin),
) -> dict[str, Any]:
    """系统元信息：版本、构建日期、Git SHA、Python 版本、平台。

    需 admin 权限：与 B 端其他 /admin/api/v1/* 接口保持一致的鉴权策略。
    """
    info = _safe_build_info()
    return success(data={
        "product": _PRODUCT_NAME,
        "version": info["version"],
        "build_date": info["build_date"],
        "git_sha": info["git_sha"],
        "python": f"{sys.version_info.major}.{sys.version_info.minor}.{sys.version_info.micro}",
        "platform": _platform.system().lower(),
        # 外链单一来源（FR-UX-404）：关于页的项目类链接一律由此拼装，
        # 未配置时前端隐藏这些入口，而不是留着 example.com 占位。
        "repo_url": _REPO_URL,
        # 交互式文档只在 development 挂载（main.py 的 docs_url 受 is_dev 控制），
        # 生产为 None → 前端隐藏「API 文档」入口，避免点开 404 死链。
        "docs_enabled": bool(_get_settings().is_dev),
    })


@router.get("/check-update")
async def check_update(
    admin: AdminPayload = Depends(require_admin),
) -> dict[str, Any]:
    """检查更新：调用 GitHub Releases API 比对版本。

    流程：
    1. 缓存命中（< 5 分钟）直接返回缓存结果
    2. 缓存过期则发起 GitHub API 请求
    3. 请求成功：与 current 比较版本，缓存结果
    4. 请求失败：降级返回 has_update=False, source='local'（不缓存失败，便于下次重试）
    """
    info = _safe_build_info()
    current = info["version"]

    # 未配置仓库 URL 时直接降级，避免向空地址发请求
    if not _REPO_URL:
        return success(
            data=_build_local_response(current, reason="repo_not_configured")
        )

    # 缓存命中：5 分钟内直接复用上次结果
    now = time.monotonic()
    cached = _cache["data"]
    if cached is not None and (now - _cache["fetched_at"]) < _CACHE_TTL_SECONDS:
        # 缓存内容基于同一 current 版本构造，可直接返回
        # 若 current 变化（构建后版本升级），缓存自动失效由下次轮询刷新
        if cached.get("current") == current:
            return success(data=cached)

    # 缓存过期或 current 变化，发起 GitHub API 请求
    release, reason = await _fetch_latest_release()
    if release is None:
        # 降级：不写缓存，便于下次请求立即重试；带上原因供 UI 显示「无法确认」而非「已是最新」
        return success(data=_build_local_response(current, reason=reason))

    latest = release["tag_name"]
    has_update = _is_newer(current, latest)
    # has_update=True 时 release_url 指向具体 release 页面，否则指向 releases 列表
    release_url = release["html_url"] if has_update else _RELEASE_URL

    result: dict[str, Any] = {
        "current": current,
        "latest": latest,
        "has_update": has_update,
        "release_url": release_url,
        "checked_at": _now_iso(),
        "source": "remote",
        # 额外元信息（可选，前端用于展示发布时间）
        "published_at": release["published_at"],
        # 更新包资产（zip）：一键更新按钮的数据来源；has_update=False 或无 zip 时为 None
        "asset": release.get("asset"),
    }

    # 写入缓存：仅缓存成功响应
    _cache["data"] = result
    _cache["fetched_at"] = now
    return success(data=result)


@router.post("/upgrade")
async def trigger_upgrade(
    admin: AdminPayload = Depends(require_admin),
) -> dict[str, Any]:
    """触发一键升级：下载最新 release 更新包并安装（桌面端自动替换重启）。

    安全性：更新包地址由服务端从配置仓库的 latest release 解析，
    不接收前端传入的任意 URL，避免被当作任意下载/安装后门。
    """
    if not _REPO_URL:
        raise HTTPException(status_code=400, detail="未配置 REPO_URL，无法进行升级")
    release, _reason = await _fetch_latest_release()
    if release is None:
        raise HTTPException(status_code=400, detail="无法从仓库获取最新版本，请稍后重试")
    asset = release.get("asset")
    if not asset:
        raise HTTPException(status_code=400, detail="当前最新版本未提供更新包（zip）")
    try:
        state = start_upgrade(release["tag_name"], asset)
    except ValueError as e:
        raise HTTPException(status_code=400, detail=str(e)) from e
    return success(data=state)


@router.get("/upgrade/status")
async def upgrade_status(
    admin: AdminPayload = Depends(require_admin),
) -> dict[str, Any]:
    """查询升级进度（供前端轮询展示下载/重启状态）。"""
    return success(data=get_upgrade_state())


def _reset_cache_for_test() -> None:
    """测试专用：清空缓存。生产代码不要调用。"""
    _cache["data"] = None
    _cache["fetched_at"] = 0.0
