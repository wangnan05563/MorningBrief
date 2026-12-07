"""
MorningBrief EXE 启动入口

PyInstaller 打包后的入口脚本，负责：
1. 定位 exe 同目录的 .env 配置文件
2. 将 backend 目录加入 sys.path（让 app 包可被导入）
3. 启动 uvicorn 加载 FastAPI 应用

V1.2 起架构调整：
- SQLite 数据库文件落在 exe 同目录的 data/ 子目录（嵌入式，无需外部容器）
- 进程内 TTLCache 替代 Redis（无需外部中间件）
- 启动时由 FastAPI lifespan 自动建表，无需运维干预

T01660（路线 A 前置）：workers>1 时不再让 N 个进程各跑一份调度器/隧道，
而是拆成「1 个 sched 进程（承担全应用只需跑一次的副作用）+ N 个 api 进程（纯 HTTP）」。
"""
import logging
import os
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.request
import webbrowser
from pathlib import Path


log = logging.getLogger(__name__)


def _ensure_std_streams() -> None:
    """为 PyInstaller ``console=False`` 兜底标准流。

    windowed 模式下 Python 不分配控制台，``sys.stdout`` / ``sys.stderr`` 可能是
    ``None``。launcher 里的 print、loguru 的 stderr sink、colorama 初始化都会
    直接或间接写这两个流，缺失时会在启动最早期抛 AttributeError。这里统一
    指向 os.devnull：既不产生可见控制台，也不让日志代码崩溃；文件日志仍由
    logging_setup 正常写入 logs/。
    """
    if sys.stdout is None:
        sys.stdout = open(os.devnull, "w", encoding="utf-8")
    if sys.stderr is None:
        sys.stderr = open(os.devnull, "w", encoding="utf-8")


def get_app_dir() -> Path:
    """
    获取应用根目录。

    PyInstaller 打包后 sys.frozen 为 True，exe 路径在 sys.executable。
    开发模式下使用 __file__ 定位。返回 exe 同目录（.env 与配置文件所在位置）。
    """
    if getattr(sys, 'frozen', False):
        # PyInstaller 打包模式：exe 所在目录
        return Path(sys.executable).parent
    # 开发模式：backend/ 目录
    return Path(__file__).parent


def setup_environment():
    """
    配置运行时环境。

    将 backend 目录加入 sys.path，确保 app 包可被导入。
    切换工作目录到 exe 同目录，让 .env 和相对路径配置生效。
    """
    app_dir = get_app_dir()

    # backend 目录包含 app 包，需加入 sys.path
    # 打包后 app 包在 _internal/app/ 下（PyInstaller COLLECT 模式）
    if getattr(sys, 'frozen', False):
        # 打包模式：_internal 目录包含所有 Python 包
        internal_dir = app_dir / "_internal"
        if internal_dir.exists():
            sys.path.insert(0, str(internal_dir))
    else:
        # 开发模式：backend 目录本身
        sys.path.insert(0, str(app_dir))

    # 切换工作目录，让 .env 文件能被 pydantic-settings 加载
    os.chdir(app_dir)

    # 设置环境变量，确保日志目录指向 exe 同目录而非容器内路径
    if not os.environ.get("LOG_DIR"):
        os.environ["LOG_DIR"] = str(app_dir / "logs")


def _kill_tree(proc: subprocess.Popen) -> None:
    """结束 sched 子进程及其子进程树。

    Windows 上 proc.terminate() 只杀父进程，uvicorn/APScheduler 所在的子孙进程会残留
    并继续占用端口与调度器（T01659 实测），故 Windows 走 taskkill /F /T。
    """
    if proc.poll() is not None:
        return
    try:
        if os.name == "nt":
            subprocess.run(
                ["taskkill", "/F", "/T", "/PID", str(proc.pid)],
                capture_output=True, timeout=15,
            )
        else:
            proc.terminate()
        proc.wait(timeout=15)
    except Exception:
        try:
            proc.kill()
        except Exception:
            pass


def _wait_sched_ready(sched_port: int, proc: subprocess.Popen, timeout_sec: int) -> bool:
    """等待 sched 进程就绪（lifespan 完成建表/迁移/seed）后再放 api 起来。

    api 进程以 APP_ROLE=api 启动会跳过 DDL，若 sched 还没建好表就会 500，
    所以这里用 /api/health 作为「一次性初始化已完成」的就绪探针。
    """
    url = f"http://127.0.0.1:{sched_port}/api/health"
    deadline = time.monotonic() + timeout_sec
    while time.monotonic() < deadline:
        if proc.poll() is not None:
            print(f"[launcher] sched 进程已退出（exit={proc.returncode}），放弃编排")
            return False
        try:
            with urllib.request.urlopen(url, timeout=2) as resp:  # NOSONAR: 本机回环健康检查
                if resp.status == 200:
                    return True
        except (urllib.error.URLError, OSError):
            pass
        time.sleep(0.5)
    print(f"[launcher] 等待 sched 就绪超时（{timeout_sec}s）: {url}")
    return False


def _run_split_roles(host: str, port: int, workers: int, settings) -> None:
    """workers>1 时的进程编排：1 个 sched 进程 + workers 个 api 进程（T01660）。

    sched 用独立内部端口（默认业务端口 +1，可用 SCHED_PORT 覆盖）只绑回环地址，
    避免与 api 抢同一个对外端口；api 进程由 uvicorn 的多进程 supervisor 起，
    通过 APP_ROLE=api 跳过建表/迁移/调度器/隧道这些一次性副作用。
    """
    sched_port = int(os.environ.get("SCHED_PORT") or (port + 1))
    env = {
        **os.environ,
        "APP_ROLE": "sched",
        "APP_HOST": "127.0.0.1",   # 内部角色，不对外提供服务
        "APP_PORT": str(sched_port),
        "UVICORN_WORKERS": "1",    # sched 必须单进程，否则重复调度
    }
    # 打包模式下 exe 自身就是 launcher 入口；开发模式用 python 重新执行本文件
    cmd = [sys.executable] if getattr(sys, "frozen", False) else [sys.executable, str(Path(__file__).resolve())]
    print(f"[launcher] workers={workers} → 启动 sched 进程（端口 {sched_port}）+ {workers} 个 api 进程")
    proc = subprocess.Popen(cmd, env=env, cwd=str(get_app_dir()))
    try:
        if not _wait_sched_ready(sched_port, proc, int(os.environ.get("SCHED_READY_TIMEOUT_SEC") or 120)):
            print("[launcher] sched 未就绪，回退为单进程默认角色启动（保证服务可用优先）")
            _kill_tree(proc)
            os.environ["APP_ROLE"] = "all"
            import uvicorn

            uvicorn.run("app.main:app", host=host, port=port, workers=1,
                        log_level=settings.LOG_LEVEL.lower(), log_config=None)
            return
        print(f"[launcher] sched 已就绪，启动 {workers} 个 api 进程（端口 {port}）")
        os.environ["APP_ROLE"] = "api"
        import uvicorn

        uvicorn.run("app.main:app", host=host, port=port, workers=workers,
                    log_level=settings.LOG_LEVEL.lower(), log_config=None)
    finally:
        _kill_tree(proc)
        print("[launcher] sched 进程已结束")


def _tray_enabled() -> bool:
    """是否启用桌面托盘。

    默认只在 PyInstaller 打包态启用，避免开发时每次起服务都占用任务栏；
    需要本地调试托盘时可显式设 MORNINGBRIEF_TRAY=1。
    """
    if os.name != "nt":
        return False
    mode = (os.environ.get("MORNINGBRIEF_TRAY") or "").strip().lower()
    if mode in {"0", "false", "no", "off"}:
        return False
    if mode in {"1", "true", "yes", "on"}:
        return True
    return bool(getattr(sys, "frozen", False))


def _ui_url(host: str, port: int) -> str:
    """返回本机可访问的 UI 地址。

    APP_HOST 默认是 0.0.0.0（监听所有网卡），它不是浏览器可访问的目标地址，
    本机打开一律走 127.0.0.1；用户显式配置具体网卡时仍优先回环，保证可用。
    """
    del host  # 仅保留参数语义，托盘「打开」始终访问本机服务
    return f"http://127.0.0.1:{port}/"


def _wait_for_health(base_url: str, timeout_sec: int = 30) -> bool:
    """等待 FastAPI lifespan 完成（/api/health 可用），避免打开空白页。"""
    health_url = base_url.rstrip("/") + "/api/health"
    deadline = time.monotonic() + timeout_sec
    while time.monotonic() < deadline:
        try:
            with urllib.request.urlopen(health_url, timeout=2) as resp:  # NOSONAR: 本机回环健康检查
                if resp.status == 200:
                    return True
        except (urllib.error.URLError, OSError):
            pass
        time.sleep(0.5)
    return False


def _open_ui_when_ready(base_url: str) -> None:
    """托盘「打开」：等健康检查通过后用默认浏览器唤起主界面。"""
    if not _wait_for_health(base_url, timeout_sec=180):
        log.warning("主界面健康检查超时，服务可能仍在启动: %s", base_url)
        _show_message(
            "MorningBrief 仍在启动中，请稍后再点击托盘菜单的「打开」。\n"
            "若长时间无响应，请查看 logs/ 目录下的日志。",
            error=False,
        )
        return
    try:
        webbrowser.open(base_url, new=2)
    except Exception:
        log.exception("打开主界面失败: %s", base_url)


def _show_message(message: str, *, error: bool = True) -> None:
    """静默模式下没有控制台，用系统消息框把关键状态告知用户。"""
    try:
        import ctypes

        flags = 0x10 if error else 0x40  # MB_ICONERROR / MB_ICONINFORMATION
        ctypes.windll.user32.MessageBoxW(None, message, "MorningBrief", flags)
    except Exception:
        log.exception("显示消息框失败: %s", message)


def _show_startup_error(message: str) -> None:
    _show_message(message, error=True)


def _force_kill_self_tree() -> None:
    """最后兜底：结束本进程及所有子进程，避免退出后残留监听/隧道进程。

    正常路径会先走 uvicorn 优雅停机；只有服务线程在 25s 内仍未结束时才调用。
    这里用 taskkill /T 而不是 os._exit，确保子进程（如隧道）也被带走。
    """
    if os.name != "nt":
        return
    try:
        subprocess.run(
            ["taskkill", "/F", "/T", "/PID", str(os.getpid())],
            capture_output=True,
            timeout=10,
        )
    except Exception:
        log.exception("强制结束进程树失败")


def _run_with_tray(host: str, port: int, settings) -> int:
    """在托盘消息循环中运行 uvicorn，返回进程退出码。

    结构：
    - 主线程：Win32 托盘消息循环（必须由创建窗口的线程运行）；
    - 后台线程：uvicorn.Server，单进程，便于托盘「退出」精确控制生命周期；
    - 看门狗线程：服务异常退出时自动移除托盘，避免留下“假在线”图标。
    """
    import uvicorn

    from app.desktop_tray import TrayIcon

    base_url = _ui_url(host, port)

    server = uvicorn.Server(
        uvicorn.Config(
            "app.main:app",
            host=host,
            port=port,
            workers=1,
            log_level=settings.LOG_LEVEL.lower(),
            log_config=None,
        )
    )
    exit_requested = threading.Event()
    open_lock = threading.Lock()
    tray_box: dict[str, object] = {}

    def request_exit() -> None:
        if exit_requested.is_set():
            return
        exit_requested.set()
        # should_exit 让 uvicorn 停止接收新请求并执行 lifespan shutdown；
        # 消息循环随后退出，主线程 join 服务线程，确保不残留监听端口。
        server.should_exit = True
        tray = tray_box.get("tray")
        if tray is not None:
            tray.stop()  # type: ignore[union-attr]

    def open_ui() -> None:
        # 启动期健康检查最长 180s；重复点击「打开」不应堆积多个等待线程/浏览器标签。
        if not open_lock.acquire(blocking=False):
            return

        def worker() -> None:
            try:
                _open_ui_when_ready(base_url)
            finally:
                open_lock.release()

        threading.Thread(
            target=worker,
            name="morningbrief-open-ui",
            daemon=True,
        ).start()

    try:
        tray = TrayIcon(on_open=open_ui, on_exit=request_exit)
    except Exception:
        log.exception("系统托盘初始化失败")
        _show_startup_error(
            "MorningBrief 无法创建系统托盘图标。\n"
            "请确认 Windows 资源管理器正在运行后重试；"
            "详细原因见 logs/ 目录下的日志。"
        )
        return 1

    tray_box["tray"] = tray
    server_thread = threading.Thread(
        target=server.run,
        name="morningbrief-uvicorn",
        daemon=True,
    )
    server_thread.start()

    def watch_server() -> None:
        server_thread.join()
        if not exit_requested.is_set():
            log.error("uvicorn 服务线程已退出，正在移除托盘图标")
        tray.stop()

    threading.Thread(
        target=watch_server,
        name="morningbrief-tray-watch",
        daemon=True,
    ).start()

    try:
        tray.run()
    finally:
        # 无论托盘是正常「退出」还是异常结束，都保证 uvicorn 收到停机信号。
        server.should_exit = True
        server_thread.join(timeout=20)
        if server_thread.is_alive():
            log.warning("uvicorn 优雅停机超时，强制退出")
            server.force_exit = True
            server_thread.join(timeout=5)
        if server_thread.is_alive():
            log.error("uvicorn 仍未退出，结束本进程树以防残留子进程")
            _force_kill_self_tree()
        tray.stop()

    if not exit_requested.is_set() and not server.started:
        _show_startup_error(
            "MorningBrief 服务启动失败，请查看 logs/ 目录下的日志。"
            "常见原因是端口被占用或数据库文件无写入权限。"
        )
        return 1
    return 0


def main():
    """启动 uvicorn 服务。"""
    _ensure_std_streams()
    setup_environment()

    # 初始化日志系统（必须在 uvicorn.run 之前，以便 InterceptHandler 拦截 uvicorn 日志）
    # loguru + colorama 统一颜色渲染，避免 uvicorn 默认 ANSI 码在 cmd 窗口显示为 [32m 乱码
    from app.config import get_settings
    from app.core.logging_setup import setup_logging

    settings = get_settings()
    try:
        from app.paths import resolve_log_dir
        log_dir = str(resolve_log_dir())
    except Exception:
        log_dir = settings.LOG_DIR

    setup_logging(
        log_level=settings.LOG_LEVEL,
        log_dir=log_dir,
        log_file_max_mb=settings.LOG_FILE_MAX_MB,
        # 多 worker 时按 pid 分文件（launcher 与各 worker 各写各的），避免同文件交错
        multi_process=int(settings.UVICORN_WORKERS or 1) > 1,
    )

    import uvicorn

    app_dir = get_app_dir()

    # 从 .env 读取配置（已由 pydantic-settings 处理）
    # 默认绑定 0.0.0.0:8000，可通过 .env 的 APP_HOST/APP_PORT 覆盖
    host = os.environ.get("APP_HOST", "0.0.0.0")
    port = int(os.environ.get("APP_PORT", "8000"))
    # T01659：此前这里硬编码 workers=1，config.py 的 UVICORN_WORKERS 是从不被读取的死配置。
    # 接成真实生效，默认值仍取 settings（=1），行为与改造前完全一致。
    workers = int(settings.UVICORN_WORKERS or 1)

    # 角色已由上层编排注入（APP_ROLE=api/sched）时，本进程不再拆分，直接按该角色跑，
    # 否则 sched 子进程会再次进入编排逻辑形成递归启动。
    # sched 进程只跑一次性职责，必须是单进程（workers>1 等于又变回重复调度）。
    injected_role = (os.environ.get("APP_ROLE") or "").strip().lower()
    if injected_role == "sched":
        workers = 1

    print("=" * 50)
    print("  MorningBrief 语音新闻播报服务")
    print("=" * 50)
    print(f"  工作目录: {app_dir}")
    print(f"  监听地址: http://{host}:{port}")
    print(f"  工作进程: {workers}")
    print(f"  进程角色: {injected_role or 'all（默认，单进程全部职责）'}")
    print(f"  API 文档: http://{host}:{port}/docs")
    print(f"  健康检查: http://{host}:{port}/api/health")
    print("=" * 50)
    print()

    # 桌面托盘模式只支持单进程：托盘「退出」需要精确控制这一个 uvicorn 实例。
    # workers>1 时继续走 T01660 的 sched+api 编排（无托盘），避免破坏既有并发能力。
    if _tray_enabled() and injected_role not in ("api", "sched"):
        if workers <= 1:
            raise SystemExit(_run_with_tray(host, port, settings))
        log.warning(
            "UVICORN_WORKERS=%s 时桌面托盘不可用，将以无托盘后台模式启动；"
            "如需托盘请设置 UVICORN_WORKERS=1",
            workers,
        )

    # log_config=None：禁用 uvicorn 默认日志配置，日志已由 loguru InterceptHandler 接管
    # workers>1 的前置约束见 config.py 的 UVICORN_WORKERS 注释（写锁/缓存均为进程内状态）
    if workers > 1 and injected_role not in ("api", "sched"):
        _run_split_roles(host, port, workers, settings)
        return

    uvicorn.run(
        "app.main:app",
        host=host,
        port=port,
        workers=workers,
        log_level=settings.LOG_LEVEL.lower(),
        log_config=None,
    )


if __name__ == "__main__":
    main()
