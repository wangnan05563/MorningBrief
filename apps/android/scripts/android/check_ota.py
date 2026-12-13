#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""MorningBrief Android OTA manifest / APK 可达性与完整性检查（T06358）。

背景：COS 默认域名对 APK 的 GET 会返回 403 DownloadForbidden，而 HEAD 仍为 200。
因此只做 HEAD 会把「不可下载」误判成「已发布」。本脚本必须实际 GET 并流式计算
SHA-256，才能作为应用内更新链路的放行证据。

用法（标准库，无需第三方依赖）：

    python check_ota.py                      # 检查默认生产清单并下载 APK 校验
    python check_ota.py --no-download        # 只校验清单字段与 APK HEAD（不作为放行证据）
    python check_ota.py --manifest URL --expect-sha256 HEX
    python check_ota.py --json               # 机器可读输出

安全与健壮性：只接受 https:// 地址（拒绝 https->http 重定向降级）；APK 下载
带 3 次重试、300 MiB 上限与 600 秒总时限。

退出码：0 全部通过；1 任一检查失败；2 参数/网络异常。
"""
import argparse
import hashlib
import http.client
import json
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime

DEFAULT_MANIFEST = (
    "https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/android/latest.json"
)
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
TIMEOUT_SEC = 30
# APK 体积上限与下载总时限：防止清单被篡改成超大资源，或慢速滴流长期占用。
MAX_APK_BYTES = 300 * 1024 * 1024
DOWNLOAD_DEADLINE_SEC = 600
DOWNLOAD_ATTEMPTS = 3


class CheckError(RuntimeError):
    pass


def _require_https(url):
    if urllib.parse.urlsplit(url).scheme != "https":
        raise CheckError("只允许 https:// 地址：%s" % url)


def _get(url, method="GET", timeout=TIMEOUT_SEC):
    _require_https(url)
    req = urllib.request.Request(url, method=method, headers={"User-Agent": "MorningBrief-OTA-Check/1.0"})
    resp = urllib.request.urlopen(req, timeout=timeout)
    # urllib 默认会跟随 302；这里拒绝 https -> http 的降级跳转。
    if urllib.parse.urlsplit(resp.geturl()).scheme != "https":
        final_url = resp.geturl()
        resp.close()
        raise CheckError("重定向到非 https 地址：%s" % final_url)
    return resp


def _is_positive_int(value):
    # bool 是 int 的子类，true/false 不能当成合法 versionCode/versionName 校验值。
    return isinstance(value, int) and not isinstance(value, bool) and value > 0


def _is_number(value):
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def check_manifest(url):
    errors = []
    with _get(url) as resp:
        if resp.status != 200:
            raise CheckError("清单 HTTP %s" % resp.status)
        body = resp.read()
        content_type = resp.headers.get("Content-Type", "")
    try:
        data = json.loads(body.decode("utf-8"))
    except Exception as exc:  # noqa: BLE001
        raise CheckError("清单不是合法 JSON：%s" % exc) from exc

    def require(cond, msg):
        if not cond:
            errors.append(msg)

    version_code = data.get("versionCode")
    min_version_code = data.get("minVersionCode")
    version_name = str(data.get("versionName") or "").strip()
    apk_url = str(data.get("url") or "").strip()
    sha256 = str(data.get("sha256") or "").strip().lower()
    rollout = data.get("rolloutPercent")
    published_at = str(data.get("publishedAt") or "").strip()

    require(_is_positive_int(version_code), "versionCode 必须为正整数")
    require(_is_positive_int(min_version_code), "minVersionCode 必须为正整数")
    if _is_positive_int(version_code) and _is_positive_int(min_version_code):
        require(min_version_code <= version_code, "minVersionCode 不能大于 versionCode")
    require(bool(version_name), "versionName 不能为空")
    require(apk_url.startswith("https://"), "APK url 必须是 https")
    require(bool(SHA256_RE.match(sha256)), "sha256 必须是 64 位小写十六进制")
    require(_is_number(rollout) and 0 <= rollout <= 100, "rolloutPercent 必须在 0~100")
    try:
        datetime.fromisoformat(published_at.replace("Z", "+00:00"))
    except Exception:
        errors.append("publishedAt 不是 ISO-8601 时间")

    return {
        "manifest_url": url,
        "content_type": content_type,
        "versionCode": version_code,
        "versionName": version_name,
        "minVersionCode": min_version_code,
        "url": apk_url,
        "sha256": sha256,
        "rolloutPercent": rollout,
        "publishedAt": published_at,
        "errors": errors,
    }


def head_apk(url):
    try:
        with _get(url, method="HEAD") as resp:
            return resp.status, resp.headers.get("Content-Length")
    except (urllib.error.HTTPError, urllib.error.URLError, http.client.HTTPException, OSError):
        # HEAD 失败不抛出：由调用方记为失败项，避免 --no-download 直接崩掉。
        return None, None


def download_and_hash(url, max_bytes=MAX_APK_BYTES, attempts=DOWNLOAD_ATTEMPTS):
    last_error = None
    for attempt in range(1, attempts + 1):
        digest = hashlib.sha256()
        total = 0
        deadline = time.monotonic() + DOWNLOAD_DEADLINE_SEC
        try:
            with _get(url) as resp:
                if resp.status != 200:
                    raise CheckError("APK GET HTTP %s" % resp.status)
                while True:
                    if time.monotonic() > deadline:
                        raise CheckError("APK 下载超时（%d 秒）" % DOWNLOAD_DEADLINE_SEC)
                    chunk = resp.read(1024 * 256)
                    if not chunk:
                        break
                    total += len(chunk)
                    if total > max_bytes:
                        raise CheckError("APK 超过大小上限 %d 字节" % max_bytes)
                    digest.update(chunk)
            return total, digest.hexdigest()
        except (http.client.HTTPException, urllib.error.URLError, OSError) as exc:
            # RemoteDisconnected / ConnectionResetError / 读取超时都落在这里：
            # 网络抖动不能以未捕获 traceback 结束，重试后统一转成 CheckError。
            last_error = exc
            if attempt < attempts:
                time.sleep(2 ** (attempt - 1))
                continue
            raise CheckError("APK 下载中断（已重试 %d 次）：%s" % (attempts, exc)) from exc
    raise CheckError("APK 下载失败：%s" % last_error)


def main(argv=None):
    parser = argparse.ArgumentParser(description="检查 MorningBrief OTA 清单与实际 APK 下载")
    parser.add_argument("--manifest", default=DEFAULT_MANIFEST, help="latest.json 地址")
    parser.add_argument("--no-download", action="store_true", help="只做 HEAD，不下载 APK（不作为放行证据）")
    parser.add_argument("--expect-sha256", default="", help="可选的期望 SHA-256")
    parser.add_argument("--json", action="store_true", help="输出 JSON")
    args = parser.parse_args(argv)

    try:
        result = check_manifest(args.manifest)
        errors = result["errors"]
        apk_url = result["url"]
        if args.no_download:
            status, length = head_apk(apk_url)
            result["apk_head_status"] = status
            result["apk_head_length"] = length
            result["evidence"] = "head-only"
            result["release_evidence"] = False
            if status != 200:
                errors.append("APK HEAD 失败（网络或 HTTP 异常）：%s" % status)
        else:
            size, actual = download_and_hash(apk_url, max_bytes=MAX_APK_BYTES)
            result["apk_download_bytes"] = size
            result["apk_actual_sha256"] = actual
            result["evidence"] = "download"
            result["release_evidence"] = True
            if size <= 0:
                errors.append("APK 下载为空")
            if actual != result["sha256"]:
                errors.append("APK SHA-256 与清单不一致")
            if args.expect_sha256 and actual.lower() != args.expect_sha256.lower():
                errors.append("APK SHA-256 与 --expect-sha256 不一致")
        if args.expect_sha256 and result["sha256"] != args.expect_sha256.lower():
            errors.append("清单 sha256 与 --expect-sha256 不一致")
        result["ok"] = not errors
    except (
        CheckError,
        urllib.error.URLError,
        urllib.error.HTTPError,
        http.client.HTTPException,
        OSError,
        ValueError,
    ) as exc:
        result = {"ok": False, "errors": [str(exc)], "manifest_url": args.manifest}
        if args.json:
            print(json.dumps(result, ensure_ascii=False, indent=2))
        else:
            print("FAIL: %s" % exc)
        return 2

    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        print("manifest: %s" % result["manifest_url"])
        print("version: %s (%s), min=%s, rollout=%s%%" % (
            result["versionName"], result["versionCode"], result["minVersionCode"], result["rolloutPercent"]))
        print("apk: %s" % apk_url)
        if "apk_download_bytes" in result:
            print("download: %s bytes" % result["apk_download_bytes"])
            print("sha256: %s (manifest %s)" % (result["apk_actual_sha256"], result["sha256"]))
        elif "apk_head_status" in result:
            print("head: HTTP %s, length=%s" % (result["apk_head_status"], result["apk_head_length"]))
            print("note: HEAD 仅证明地址可访问，不作为放行证据（NOT EVIDENCE）；请去掉 --no-download 做真实 GET。")
        if errors:
            print("FAIL:")
            for item in errors:
                print(" - %s" % item)
        elif args.no_download:
            print("HEAD-ONLY: 清单字段与 APK 地址可达；NOT EVIDENCE，不作为放行证据。")
        else:
            print("PASS: OTA 清单与 APK 下载校验通过")
    return 0 if result["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
