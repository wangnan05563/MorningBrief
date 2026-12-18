"""路径解析模块（V1.2 新增）。

核心问题：PyInstaller 打包后 __file__ 指向临时解压目录，
用户数据（SQLite、日志、.env）必须放在 exe 同级目录，否则升级后丢失。

设计原则：
- 可写数据（data/、logs/、.env）放在 exe 同级目录
- 只读资源（YAML 配置、前端静态文件）在 _MEIPASS 临时目录
- 参考 D:\\code\\otherProjects\\17_xianyu\\app\\paths.py 的成熟实现
"""
import os
import sys
from pathlib import Path


def is_frozen() -> bool:
    """是否为 PyInstaller 打包模式。"""
    return getattr(sys, "frozen", False)


def get_app_root() -> Path:
    """获取应用根目录。

    打包态：exe 所在目录（如 C:\\Program Files\\MorningBrief\\）
    开发态：backend/ 目录（app 包的父目录）
    """
    if is_frozen():
        return Path(sys.executable).parent.resolve()
    # 开发态：app/paths.py 的上两级 = backend/
    return Path(__file__).parent.parent.resolve()


def resolve_data_dir() -> Path:
    """数据目录（SQLite 数据库、WAL 文件）。"""
    data_dir = get_app_root() / "data"
    data_dir.mkdir(parents=True, exist_ok=True)
    return data_dir


def resolve_db_path() -> Path:
    """SQLite 数据库文件路径。"""
    return resolve_data_dir() / "news.db"


def resolve_bgm_dir() -> Path:
    """BGM 文件根目录（预制 + 用户上传）。

    结构：
    - data/bgm/preset/   预制 BGM，随安装包分发或用户自行放入
    - data/bgm/custom/   用户上传的 BGM，按 {channel_id}_{filename} 命名
    """
    bgm_dir = resolve_data_dir() / "bgm"
    bgm_dir.mkdir(parents=True, exist_ok=True)
    (bgm_dir / "preset").mkdir(exist_ok=True)
    (bgm_dir / "custom").mkdir(exist_ok=True)
    return bgm_dir


def resolve_avatar_dir() -> Path:
    """用户头像文件目录。

    C 端用户上传的头像图片存放在此目录，由 /avatars 静态挂载对外提供访问。
    与 bgm/ 同级：均为用户/运维产生的可写文件，放 data/ 下随 exe 同级持久化。
    """
    avatar_dir = resolve_data_dir() / "avatars"
    avatar_dir.mkdir(parents=True, exist_ok=True)
    return avatar_dir


def resolve_channel_asset_dir() -> Path:
    """频道图标/封面资源目录（T00730/T00731）。

    频道图标（channel_{id}_icon.{ext}）与预制封面（channel_{id}.jpg）存放于此，
    由 /channel-assets 静态挂载对外提供访问；与 avatars/bgm 同级持久化。
    """
    asset_dir = resolve_data_dir() / "channel_assets"
    asset_dir.mkdir(parents=True, exist_ok=True)
    return asset_dir


def resolve_feedback_attachment_dir() -> Path:
    """C 端反馈附件目录（T06375 / REQ-026 P1：截图与崩溃日志）。

    按 feedback_id 分子目录存放，仅由管理端鉴权接口读取，不做静态挂载；
    与 avatars/channel_assets 同级持久化到 data/ 下。
    """
    attachment_dir = resolve_data_dir() / "feedback_attachments"
    attachment_dir.mkdir(parents=True, exist_ok=True)
    return attachment_dir


def resolve_bundled_channel_assets_dir() -> Path:
    """随包发布的出厂频道资产目录（T00731 补全）。

    与 resolve_channel_asset_dir 的区别：本函数返回**只读**的随包资源，
    用于首次启动/升级时把出厂封面补齐到可写的 data/channel_assets。

    - 打包态：_MEIPASS/data/channel_assets（MorningBrief.spec 的 datas 打入）
    - 开发态：backend/data/channel_assets（即开发库自身的资产目录）

    注意：开发态两者同路径，播种逻辑需据此短路（见 main._seed_default_channel_assets）。
    """
    meipass = getattr(sys, "_MEIPASS", None)
    if meipass:
        return Path(meipass) / "data" / "channel_assets"
    return Path(__file__).parent.parent / "data" / "channel_assets"


def resolve_log_dir() -> Path:
    """日志目录。"""
    log_dir = get_app_root() / "logs"
    log_dir.mkdir(parents=True, exist_ok=True)
    return log_dir


def resolve_env_path() -> Path:
    """ .env 配置文件路径（exe 同级）。"""
    return get_app_root() / ".env"


def get_ffmpeg_home() -> Path | None:
    """公共 FFmpeg 安装目录（可选）。

    多项目共用的 ffmpeg 二进制放在该目录的 bin/ 下（ffmpeg.exe/ffprobe.exe + DLL），
    避免每个仓库各存一份 200MB+ 的二进制。查找顺序：
    1. 系统环境变量 FFMPEG_HOME（推荐：全局共用，所有项目统一生效）
    2. .env 配置项 FFMPEG_HOME（仅本项目生效，便于单点覆盖）

    注意：环境变量一旦显式设置（即使为空串），就不再回退 .env——避免配置错误被静默忽略。

    Returns:
        目录 Path；未配置或路径不存在时返回 None。
    """
    raw = os.environ.get("FFMPEG_HOME")
    if raw is None:
        # 延迟导入：config 在函数内才导入 paths，模块级导入会形成循环依赖
        try:
            from app.config import get_settings

            raw = get_settings().FFMPEG_HOME
        except Exception:  # noqa: BLE001 - 配置不可用时退回内置路径，不应阻碍启动
            raw = ""
    raw = (raw or "").strip()
    if not raw:
        return None
    home = Path(raw).expanduser()
    return home if home.exists() else None


def _ffmpeg_binary_candidates(binary_name: str) -> list[Path]:
    """按优先级返回某 ffmpeg 二进制的候选路径。

    顺序：公共目录 FFMPEG_HOME/bin → 应用自带 ffmpeg/bin → 打包态 _internal/ffmpeg/bin。
    """
    app_root = get_app_root()
    candidates: list[Path] = []
    ffmpeg_home = get_ffmpeg_home()
    if ffmpeg_home is not None:
        candidates.append(ffmpeg_home / "bin" / binary_name)
    candidates.extend([
        app_root / "ffmpeg" / "bin" / binary_name,
        app_root / "_internal" / "ffmpeg" / "bin" / binary_name,
    ])
    return candidates


def resolve_ffmpeg_path() -> str:
    """FFmpeg 可执行文件路径。

    优先使用公共目录 FFMPEG_HOME/bin（多项目共用），其次应用自带的 ffmpeg.exe
    （./ffmpeg/bin/，保证滤镜支持一致性——loudnorm/silenceremove 等滤镜需要完整构建，
    精简版 ffmpeg 不支持）。打包模式下 ffmpeg 在 _internal/ffmpeg/bin/ 下，需额外检查。
    仅当以上位置都没有时，才回退到系统 PATH。
    """
    for candidate in _ffmpeg_binary_candidates("ffmpeg.exe"):
        if candidate.exists():
            return str(candidate)
    return "ffmpeg"


def resolve_ffprobe_path() -> str:
    """FFprobe 可执行文件路径。

    与 resolve_ffmpeg_path 对称：优先公共目录 FFMPEG_HOME/bin，其次应用自带，回退 PATH。
    打包模式下 ffprobe 在 _internal/ffmpeg/bin/ 下，需额外检查。
    """
    for candidate in _ffmpeg_binary_candidates("ffprobe.exe"):
        if candidate.exists():
            return str(candidate)
    return "ffprobe"


def resolve_admin_dist() -> Path | None:
    """B 端运营后台静态资源目录（Vue 构建产物）。

    查找顺序：
    1. exe 同级 admin-web/dist（build-exe.ps1 外置复制，便于前端独立更新）
    2. _MEIPASS/app/static/admin/dist（PyInstaller datas 打包态）
    3. backend/app/static/admin/dist（开发态）
    """
    app_root = get_app_root()
    # 优先：exe 同级外置目录（build-exe.ps1 复制到此，前端可独立更新无需重建 exe）
    ext_dist = app_root / "admin-web" / "dist"
    if ext_dist.exists():
        return ext_dist
    if is_frozen():
        meipass = getattr(sys, "_MEIPASS", None)
        if meipass:
            packed = Path(meipass) / "app" / "static" / "admin" / "dist"
            if packed.exists():
                return packed
    # 开发态：项目根目录下的 apps/admin-web/dist（vite 构建产物）
    dev_dist = app_root.parent / "apps" / "admin-web" / "dist"
    return dev_dist if dev_dist.exists() else None


def resolve_rss_sources_path() -> Path:
    """RSS 源配置文件路径（rss.yaml，只读资源）。

    rss.yaml 为只读资源，打包态随 PyInstaller datas 打入 _MEIPASS，
    开发态位于 backend/app/workflow/crawler/sources/rss.yaml。
    与 resolve_bgm_dir 等可写数据路径不同：可写数据走 exe 同级目录，
    只读资源走打包目录，避免升级时 rss.yaml 被旧版本覆盖。
    """
    if is_frozen():
        meipass = getattr(sys, "_MEIPASS", None)
        if meipass:
            return Path(meipass) / "app" / "workflow" / "crawler" / "sources" / "rss.yaml"
    # 开发态：app/paths.py 的上两级 = backend/
    return get_app_root() / "app" / "workflow" / "crawler" / "sources" / "rss.yaml"


def resolve_book_rss_sources_path() -> Path:
    """书籍 RSS 预制源配置文件路径（book_rss.yaml，只读资源）。

    与 resolve_rss_sources_path 完全对称：仅 audiobook 频道使用，隔离于通用资讯 RSS。
    打包态随 PyInstaller datas 打入 _MEIPASS，开发态位于 crawler/sources/book_rss.yaml。
    """
    if is_frozen():
        meipass = getattr(sys, "_MEIPASS", None)
        if meipass:
            return Path(meipass) / "app" / "workflow" / "crawler" / "sources" / "book_rss.yaml"
    # 开发态：app/paths.py 的上两级 = backend/
    return get_app_root() / "app" / "workflow" / "crawler" / "sources" / "book_rss.yaml"


def resolve_book_fulltext_sources_path() -> Path:
    """书籍「全文」预制源配置文件路径（book_fulltext.yaml，T00603，只读资源）。

    与 resolve_book_rss_sources_path 完全对称：条目为书籍章节全文渠道
    （wikisource / gutendex），面向 audiobook 频道的得到式形态。
    打包态随 PyInstaller datas 打入 _MEIPASS，开发态位于 crawler/sources/book_fulltext.yaml。
    """
    if is_frozen():
        meipass = getattr(sys, "_MEIPASS", None)
        if meipass:
            return Path(meipass) / "app" / "workflow" / "crawler" / "sources" / "book_fulltext.yaml"
    # 开发态：app/paths.py 的上两级 = backend/
    return get_app_root() / "app" / "workflow" / "crawler" / "sources" / "book_fulltext.yaml"
