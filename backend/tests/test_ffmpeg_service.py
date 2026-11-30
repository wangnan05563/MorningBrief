import zipfile

from app.paths import get_ffmpeg_home, resolve_ffmpeg_path, resolve_ffprobe_path
from app.services import ffmpeg_service


def _make_public_ffmpeg_home(tmp_path):
    """构造公共 ffmpeg 目录（bin/ 下含 ffmpeg.exe + ffprobe.exe）。"""
    home = tmp_path / "Data_ffmpeg"
    bin_dir = home / "bin"
    bin_dir.mkdir(parents=True)
    for name in ("ffmpeg.exe", "ffprobe.exe"):
        (bin_dir / name).write_bytes(b"stub")
    return home, bin_dir


def test_ffmpeg_home_env_takes_priority(tmp_path, monkeypatch):
    """FFMPEG_HOME 指向公共目录时，三个解析函数都应命中该目录。"""
    home, bin_dir = _make_public_ffmpeg_home(tmp_path)
    monkeypatch.setenv("FFMPEG_HOME", str(home))

    assert get_ffmpeg_home() == home
    assert resolve_ffmpeg_path() == str(bin_dir / "ffmpeg.exe")
    assert resolve_ffprobe_path() == str(bin_dir / "ffprobe.exe")
    # 一键安装目标目录同样跟随公共目录，避免又写回仓库内
    assert ffmpeg_service._get_bundled_bin_dir() == bin_dir


def test_ffmpeg_home_missing_dir_returns_none(tmp_path, monkeypatch):
    """显式配置了不存在的目录时不回退 .env/内置路径，直接视为未配置。"""
    monkeypatch.setenv("FFMPEG_HOME", str(tmp_path / "not_exists"))

    assert get_ffmpeg_home() is None
    # 未命中时回退命令名（交由系统 PATH 解析）
    assert resolve_ffmpeg_path() == "ffmpeg"
    assert resolve_ffprobe_path() == "ffprobe"


def test_ffmpeg_home_empty_string_ignored(tmp_path, monkeypatch):
    """空串视为未配置，且不静默回退 .env（避免配置错误被掩盖）。"""
    monkeypatch.setenv("FFMPEG_HOME", "")

    assert get_ffmpeg_home() is None
    assert resolve_ffmpeg_path() == "ffmpeg"


def test_extract_binaries_keeps_shared_build_dlls(tmp_path, monkeypatch):
    bin_dir = tmp_path / "installed" / "bin"
    bin_dir.mkdir(parents=True)
    (bin_dir / "stale.dll").write_bytes(b"old")
    archive = tmp_path / "ffmpeg.zip"

    with zipfile.ZipFile(archive, "w") as zf:
        root = "ffmpeg-master-latest-win64-gpl-shared/bin"
        zf.writestr(f"{root}/ffmpeg.exe", b"ffmpeg")
        zf.writestr(f"{root}/ffprobe.exe", b"ffprobe")
        zf.writestr(f"{root}/avdevice-63.dll", b"avdevice")
        zf.writestr("ffmpeg-master-latest-win64-gpl-shared/README.txt", b"docs")

    monkeypatch.setattr(ffmpeg_service, "_get_bundled_bin_dir", lambda: bin_dir)

    ffmpeg_service._extract_binaries(str(archive))

    assert (bin_dir / "ffmpeg.exe").read_bytes() == b"ffmpeg"
    assert (bin_dir / "ffprobe.exe").read_bytes() == b"ffprobe"
    assert (bin_dir / "avdevice-63.dll").read_bytes() == b"avdevice"
    assert not (bin_dir / "stale.dll").exists()
    assert not (bin_dir / "README.txt").exists()
