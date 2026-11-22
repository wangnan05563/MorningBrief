"""系统清理：__pycache__ 状态统计必须与预览同口径。

根因：状态接口的 `_scan_pycache` 把 `__pycache__` 自己放进了 os.walk 的剪枝集合，
于是永远走不进目标目录，basename 判断也不成立；而 `_cleanup_pycache` 不剪这个目录，
预览能报出 20 个目录 / 6.01 MB。结果就是状态卡写「PyCache 0 目录」，
用户点预览却被告知有 6 MB 可清——两个入口对同一块盘给出相反结论。
"""
from pathlib import Path

from app.services.maintenance_service import MaintenanceService


def _make_cache_dir(root: Path, rel: str, size: int = 1024) -> Path:
    cache_dir = root / rel / "__pycache__"
    cache_dir.mkdir(parents=True)
    (cache_dir / "module.cpython-312.pyc").write_bytes(b"x" * size)
    return cache_dir


def test_scan_pycache_counts_real_dirs_and_ignores_venv(tmp_path):
    _make_cache_dir(tmp_path, "app/services", 2 * 1024 * 1024)
    _make_cache_dir(tmp_path, "app/api", 1024 * 1024)
    # 第三方依赖目录里的缓存不应算进项目可清理空间
    _make_cache_dir(tmp_path, ".venv/lib/python3.12/site-packages/pkg")
    _make_cache_dir(tmp_path, "node_modules/pkg")

    stats = MaintenanceService(db=None)._scan_pycache(tmp_path)

    assert stats["count"] == 2
    assert stats["size_mb"] == 3.0


def test_scan_and_cleanup_preview_share_the_same_pycache_scope(tmp_path):
    _make_cache_dir(tmp_path, "app")
    _make_cache_dir(tmp_path, "app/deep/nested")
    _make_cache_dir(tmp_path, ".venv/lib/python3.12/site-packages/pkg")

    svc = MaintenanceService(db=None)
    scan = svc._scan_pycache(tmp_path)
    preview = svc._cleanup_pycache(tmp_path, dry_run=True)

    assert scan["count"] == preview["count"] == 2
    # 预览不能真的删目录
    assert (tmp_path / "app" / "__pycache__").exists()
    assert (tmp_path / "app/deep/nested" / "__pycache__").exists()
