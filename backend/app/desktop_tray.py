"""Windows 任务栏托盘图标（零第三方依赖）。

T08595：桌面端以 ``console=False`` 打包后没有控制台窗口，需要一个常驻托盘
作为「打开主界面 / 退出」的唯一入口。这里直接用 Win32 ``Shell_NotifyIconW``
实现，避免为一个小功能引入 pystray / Pillow / pywin32 等运行时依赖。

设计约束（与任务单一致）：
- 右键菜单只有「打开」「退出」两项，不提供设置/关于等扩展项；
- 「打开」只负责唤起主界面，不改变业务状态；
- 「退出」由调用方注入的回调完成优雅停机，本模块只负责结束消息循环并移除图标；
- 任何回调都在独立线程执行，避免浏览器启动/服务停机阻塞托盘消息循环。

该模块只在 Windows 上可用；非 Windows 导入不会报错，实例化时抛出 RuntimeError。
"""
from __future__ import annotations

import ctypes
import logging
import os
import sys
import threading
from pathlib import Path
from typing import Callable

logger = logging.getLogger(__name__)

# 托盘菜单项：顺序与文案即最终 UI，测试会断言这里只有两项。
_ID_OPEN = 1001
_ID_EXIT = 1002
MENU_ITEMS: tuple[tuple[str, int], ...] = (("打开", _ID_OPEN), ("退出", _ID_EXIT))

# 托盘图标文件缺失时使用系统默认应用图标，保证功能可用优先。
_ICON_FILE_NAME = "MorningBrief.ico"


def _default_icon_path() -> Path | None:
    """按「打包内资源 → exe 同级 → 源码 release/assets」顺序查找产品图标。"""
    candidates: list[Path] = []
    if getattr(sys, "frozen", False):
        # PyInstaller onedir：数据文件在 _MEIPASS（即 _internal）下；
        # 同时兼容把 ico 放在 exe 同级的手工部署方式。
        meipass = getattr(sys, "_MEIPASS", None)
        if meipass:
            candidates.append(Path(meipass) / _ICON_FILE_NAME)
        candidates.append(Path(sys.executable).parent / _ICON_FILE_NAME)
    else:
        # backend/app/desktop_tray.py → 仓库根目录
        candidates.append(Path(__file__).resolve().parents[2] / "release" / "assets" / _ICON_FILE_NAME)

    for path in candidates:
        try:
            if path.is_file():
                return path
        except OSError:
            continue
    return None


if os.name == "nt":
    from ctypes import wintypes

    # ---- Win32 常量 ----
    WM_DESTROY = 0x0002
    WM_CLOSE = 0x0010
    WM_COMMAND = 0x0111
    WM_NULL = 0x0000
    WM_LBUTTONUP = 0x0202
    WM_LBUTTONDBLCLK = 0x0203
    WM_RBUTTONUP = 0x0205
    WM_APP = 0x8000
    WM_TRAYICON = WM_APP + 20

    NIF_MESSAGE = 0x00000001
    NIF_ICON = 0x00000002
    NIF_TIP = 0x00000004
    NIM_ADD = 0x00000000
    NIM_DELETE = 0x00000002

    IMAGE_ICON = 1
    LR_LOADFROMFILE = 0x00000010
    LR_DEFAULTSIZE = 0x00000040
    IDI_APPLICATION = 32512

    MF_STRING = 0x00000000
    TPM_RIGHTBUTTON = 0x0002
    TPM_RETURNCMD = 0x0100

    ERROR_CLASS_ALREADY_EXISTS = 1410

    WNDPROC = ctypes.WINFUNCTYPE(
        ctypes.c_ssize_t, wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM
    )

    class WNDCLASSW(ctypes.Structure):
        _fields_ = [
            ("style", wintypes.UINT),
            ("lpfnWndProc", WNDPROC),
            ("cbClsExtra", ctypes.c_int),
            ("cbWndExtra", ctypes.c_int),
            ("hInstance", wintypes.HINSTANCE),
            ("hIcon", wintypes.HANDLE),
            ("hCursor", wintypes.HANDLE),
            ("hbrBackground", wintypes.HANDLE),
            ("lpszMenuName", wintypes.LPCWSTR),
            ("lpszClassName", wintypes.LPCWSTR),
        ]

    class GUID(ctypes.Structure):
        _fields_ = [
            ("Data1", wintypes.DWORD),
            ("Data2", wintypes.WORD),
            ("Data3", wintypes.WORD),
            ("Data4", ctypes.c_ubyte * 8),
        ]

    class NOTIFYICONDATAW(ctypes.Structure):
        """Vista+ 完整结构；cbSize 用 sizeof 传入即可。"""

        _fields_ = [
            ("cbSize", wintypes.DWORD),
            ("hWnd", wintypes.HWND),
            ("uID", wintypes.UINT),
            ("uFlags", wintypes.UINT),
            ("uCallbackMessage", wintypes.UINT),
            ("hIcon", wintypes.HANDLE),
            ("szTip", wintypes.WCHAR * 128),
            ("dwState", wintypes.DWORD),
            ("dwStateMask", wintypes.DWORD),
            ("szInfo", wintypes.WCHAR * 256),
            # 原生结构这里是 uTimeout / uVersion 的 union；只使用 NIM_ADD 时
            # 该字段不参与行为，保留为 UINT 即可保证后续字段偏移正确。
            ("uVersion", wintypes.UINT),
            ("szInfoTitle", wintypes.WCHAR * 64),
            ("dwInfoFlags", wintypes.DWORD),
            ("guidItem", GUID),
            ("hBalloonIcon", wintypes.HANDLE),
        ]

    class _Win32Tray:
        """隐藏消息窗口 + Shell_NotifyIcon 的最小实现。"""

        _CLASS_NAME = "MorningBriefTrayWindow"

        def __init__(
            self,
            on_open: Callable[[], None] | None = None,
            on_exit: Callable[[], None] | None = None,
            icon_path: str | Path | None = None,
        ) -> None:
            self._on_open = on_open
            self._on_exit = on_exit
            self._icon_path = Path(icon_path) if icon_path else _default_icon_path()

            self._hwnd: int | None = None
            self._hicon: int | None = None
            self._owns_icon = False
            self._nid: NOTIFYICONDATAW | None = None
            self._wndproc: WNDPROC | None = None
            self._taskbar_created = 0
            self._stop_requested = threading.Event()

            self._user32 = ctypes.WinDLL("user32", use_last_error=True)
            self._kernel32 = ctypes.WinDLL("kernel32", use_last_error=True)
            self._shell32 = ctypes.WinDLL("shell32", use_last_error=True)
            self._gdi32 = ctypes.WinDLL("gdi32", use_last_error=True)
            self._configure_signatures()

        # ------------------------------------------------------------------
        # Win32 函数签名
        # ------------------------------------------------------------------
        def _configure_signatures(self) -> None:
            u = self._user32
            k = self._kernel32
            s = self._shell32

            k.GetModuleHandleW.argtypes = [wintypes.LPCWSTR]
            k.GetModuleHandleW.restype = wintypes.HMODULE

            u.RegisterClassW.argtypes = [ctypes.POINTER(WNDCLASSW)]
            u.RegisterClassW.restype = wintypes.ATOM
            u.UnregisterClassW.argtypes = [wintypes.LPCWSTR, wintypes.HINSTANCE]
            u.UnregisterClassW.restype = wintypes.BOOL
            u.CreateWindowExW.argtypes = [
                wintypes.DWORD, wintypes.LPCWSTR, wintypes.LPCWSTR, wintypes.DWORD,
                ctypes.c_int, ctypes.c_int, ctypes.c_int, ctypes.c_int,
                wintypes.HWND, wintypes.HMENU, wintypes.HINSTANCE, wintypes.LPVOID,
            ]
            u.CreateWindowExW.restype = wintypes.HWND
            u.DestroyWindow.argtypes = [wintypes.HWND]
            u.DestroyWindow.restype = wintypes.BOOL
            u.DefWindowProcW.argtypes = [
                wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM,
            ]
            u.DefWindowProcW.restype = ctypes.c_ssize_t
            u.GetMessageW.argtypes = [
                ctypes.POINTER(wintypes.MSG), wintypes.HWND, wintypes.UINT, wintypes.UINT,
            ]
            u.GetMessageW.restype = ctypes.c_int
            u.TranslateMessage.argtypes = [ctypes.POINTER(wintypes.MSG)]
            u.TranslateMessage.restype = wintypes.BOOL
            u.DispatchMessageW.argtypes = [ctypes.POINTER(wintypes.MSG)]
            u.DispatchMessageW.restype = ctypes.c_ssize_t
            u.PostQuitMessage.argtypes = [ctypes.c_int]
            u.PostQuitMessage.restype = None
            u.PostMessageW.argtypes = [wintypes.HWND, wintypes.UINT, wintypes.WPARAM, wintypes.LPARAM]
            u.PostMessageW.restype = wintypes.BOOL
            u.RegisterWindowMessageW.argtypes = [wintypes.LPCWSTR]
            u.RegisterWindowMessageW.restype = wintypes.UINT
            u.LoadIconW.argtypes = [wintypes.HINSTANCE, ctypes.c_void_p]
            u.LoadIconW.restype = wintypes.HANDLE
            u.LoadImageW.argtypes = [
                wintypes.HINSTANCE, wintypes.LPCWSTR, wintypes.UINT,
                ctypes.c_int, ctypes.c_int, wintypes.UINT,
            ]
            u.LoadImageW.restype = wintypes.HANDLE
            u.DestroyIcon.argtypes = [wintypes.HANDLE]
            u.DestroyIcon.restype = wintypes.BOOL
            u.CreatePopupMenu.argtypes = []
            u.CreatePopupMenu.restype = wintypes.HMENU
            u.AppendMenuW.argtypes = [
                wintypes.HMENU, wintypes.UINT, ctypes.c_size_t, wintypes.LPCWSTR,
            ]
            u.AppendMenuW.restype = wintypes.BOOL
            u.DestroyMenu.argtypes = [wintypes.HMENU]
            u.DestroyMenu.restype = wintypes.BOOL
            u.TrackPopupMenu.argtypes = [
                wintypes.HMENU, wintypes.UINT, ctypes.c_int, ctypes.c_int,
                ctypes.c_int, wintypes.HWND, wintypes.LPVOID,
            ]
            u.TrackPopupMenu.restype = ctypes.c_int
            u.GetCursorPos.argtypes = [ctypes.POINTER(wintypes.POINT)]
            u.GetCursorPos.restype = wintypes.BOOL
            u.SetForegroundWindow.argtypes = [wintypes.HWND]
            u.SetForegroundWindow.restype = wintypes.BOOL

            s.Shell_NotifyIconW.argtypes = [wintypes.DWORD, ctypes.POINTER(NOTIFYICONDATAW)]
            s.Shell_NotifyIconW.restype = wintypes.BOOL

        # ------------------------------------------------------------------
        # 生命周期
        # ------------------------------------------------------------------
        def run(self) -> int:
            """创建托盘并进入消息循环；WM_QUIT 后返回退出码。"""
            if self._stop_requested.is_set():
                return 0

            try:
                self._create_window()
                self._add_icon()
                if self._stop_requested.is_set():
                    # stop() 可能早于窗口创建完成；补发一次关闭消息，避免卡在消息循环。
                    self.stop()
                msg = wintypes.MSG()
                while True:
                    ret = self._user32.GetMessageW(ctypes.byref(msg), None, 0, 0)
                    if ret == 0:
                        break
                    if ret == -1:
                        raise OSError("GetMessageW 失败")
                    self._user32.TranslateMessage(ctypes.byref(msg))
                    self._user32.DispatchMessageW(ctypes.byref(msg))
                return int(msg.wParam)
            finally:
                self._remove_icon()
                if self._hwnd:
                    self._user32.DestroyWindow(self._hwnd)
                    self._hwnd = None
                self._unregister_class()

        def stop(self) -> None:
            """线程安全地请求退出消息循环。"""
            self._stop_requested.set()
            if self._hwnd:
                self._user32.PostMessageW(self._hwnd, WM_CLOSE, 0, 0)

        # ------------------------------------------------------------------
        # 窗口 / 图标
        # ------------------------------------------------------------------
        def _create_window(self) -> None:
            hinstance = self._kernel32.GetModuleHandleW(None)
            self._wndproc = WNDPROC(self._handle_message)

            wc = WNDCLASSW()
            wc.lpfnWndProc = self._wndproc
            wc.hInstance = hinstance
            wc.lpszClassName = self._CLASS_NAME

            atom = self._user32.RegisterClassW(ctypes.byref(wc))
            if not atom:
                err = ctypes.get_last_error()
                if err != ERROR_CLASS_ALREADY_EXISTS:
                    raise OSError(err, "RegisterClassW 失败")

            hwnd = self._user32.CreateWindowExW(
                0, self._CLASS_NAME, "MorningBrief", 0,
                0, 0, 0, 0, None, None, hinstance, None,
            )
            if not hwnd:
                err = ctypes.get_last_error()
                self._unregister_class()
                raise OSError(err, "CreateWindowExW 失败")
            self._hwnd = hwnd
            self._taskbar_created = self._user32.RegisterWindowMessageW("TaskbarCreated")

        def _load_icon(self) -> int | None:
            if self._icon_path:
                handle = self._user32.LoadImageW(
                    None, str(self._icon_path), IMAGE_ICON, 0, 0,
                    LR_LOADFROMFILE | LR_DEFAULTSIZE,
                )
                if handle:
                    self._owns_icon = True
                    return int(handle)
                logger.warning("托盘图标加载失败，回退系统默认图标: %s", self._icon_path)

            handle = self._user32.LoadIconW(None, ctypes.c_void_p(IDI_APPLICATION))
            return int(handle) if handle else None

        def _add_icon(self) -> None:
            if not self._hwnd:
                return
            if self._hicon is None:
                self._hicon = self._load_icon()

            nid = NOTIFYICONDATAW()
            nid.cbSize = ctypes.sizeof(NOTIFYICONDATAW)
            nid.hWnd = self._hwnd
            nid.uID = 1
            nid.uFlags = NIF_MESSAGE | NIF_ICON | NIF_TIP
            nid.uCallbackMessage = WM_TRAYICON
            nid.hIcon = self._hicon or 0
            nid.szTip = "MorningBrief"
            if not self._shell32.Shell_NotifyIconW(NIM_ADD, ctypes.byref(nid)):
                raise OSError(ctypes.get_last_error(), "Shell_NotifyIconW(NIM_ADD) 失败")
            self._nid = nid

        def _remove_icon(self) -> None:
            if self._nid is not None:
                try:
                    self._shell32.Shell_NotifyIconW(NIM_DELETE, ctypes.byref(self._nid))
                except Exception:
                    logger.debug("移除托盘图标失败", exc_info=True)
                self._nid = None
            if self._hicon and self._owns_icon:
                try:
                    self._user32.DestroyIcon(self._hicon)
                except Exception:
                    pass
                self._hicon = None
                self._owns_icon = False

        def _unregister_class(self) -> None:
            if self._wndproc is None:
                return
            try:
                self._user32.UnregisterClassW(
                    self._CLASS_NAME, self._kernel32.GetModuleHandleW(None)
                )
            except Exception:
                pass
            self._wndproc = None

        # ------------------------------------------------------------------
        # 消息处理
        # ------------------------------------------------------------------
        def _handle_message(self, hwnd, msg, wparam, lparam):  # type: ignore[no-untyped-def]
            if self._taskbar_created and msg == self._taskbar_created:
                # Explorer 重启后任务栏图标会消失，需要重新注册。
                try:
                    self._add_icon()
                except Exception:
                    logger.exception("Explorer 重启后重新添加托盘图标失败")
                return 0

            if msg == WM_TRAYICON:
                event = int(lparam) & 0xFFFF
                if event in (WM_LBUTTONUP, WM_LBUTTONDBLCLK):
                    self._invoke_open()
                elif event == WM_RBUTTONUP:
                    self._show_menu()
                return 0

            if msg == WM_COMMAND:
                command = int(wparam) & 0xFFFF
                if command == _ID_OPEN:
                    self._invoke_open()
                elif command == _ID_EXIT:
                    self._invoke_exit()
                return 0

            if msg == WM_CLOSE:
                self._remove_icon()
                self._user32.DestroyWindow(hwnd)
                return 0

            if msg == WM_DESTROY:
                self._user32.PostQuitMessage(0)
                return 0

            return self._user32.DefWindowProcW(hwnd, msg, wparam, lparam)

        def _show_menu(self) -> None:
            if not self._hwnd:
                return
            menu = self._user32.CreatePopupMenu()
            if not menu:
                return
            try:
                for label, command in MENU_ITEMS:
                    self._user32.AppendMenuW(menu, MF_STRING, command, label)

                point = wintypes.POINT()
                self._user32.GetCursorPos(ctypes.byref(point))
                # 先置前台，否则点击菜单外部时菜单不会自动消失。
                self._user32.SetForegroundWindow(self._hwnd)
                command = self._user32.TrackPopupMenu(
                    menu,
                    TPM_RIGHTBUTTON | TPM_RETURNCMD,
                    point.x, point.y, 0, self._hwnd, None,
                )
                self._user32.PostMessageW(self._hwnd, WM_NULL, 0, 0)
                if command:
                    self._user32.PostMessageW(self._hwnd, WM_COMMAND, command, 0)
            finally:
                self._user32.DestroyMenu(menu)

        # ------------------------------------------------------------------
        # 回调
        # ------------------------------------------------------------------
        def _invoke_open(self) -> None:
            if self._on_open:
                self._spawn(self._on_open, "打开主界面")

        def _invoke_exit(self) -> None:
            self._stop_requested.set()
            if self._on_exit:
                self._spawn(self._on_exit, "退出应用")
            else:
                self.stop()

        @staticmethod
        def _spawn(callback: Callable[[], None], label: str) -> None:
            def _run() -> None:
                try:
                    callback()
                except Exception:
                    logger.exception("托盘回调失败: %s", label)

            threading.Thread(target=_run, name=f"morningbrief-tray-{label}", daemon=True).start()


class TrayIcon:
    """跨平台门面：Windows 下委托给 Win32 实现，其他系统明确报错。"""

    def __init__(
        self,
        on_open: Callable[[], None] | None = None,
        on_exit: Callable[[], None] | None = None,
        icon_path: str | Path | None = None,
    ) -> None:
        if os.name != "nt":
            raise RuntimeError("系统托盘仅支持 Windows")
        self._impl = _Win32Tray(on_open=on_open, on_exit=on_exit, icon_path=icon_path)

    def run(self) -> int:
        return self._impl.run()

    def stop(self) -> None:
        self._impl.stop()

    @staticmethod
    def is_supported() -> bool:
        return os.name == "nt"
