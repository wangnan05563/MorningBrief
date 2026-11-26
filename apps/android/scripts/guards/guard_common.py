#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Shared helpers for MorningBrief Android quality guards (stdlib only)."""
import os
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable

_THIS_FILE = Path(__file__).resolve()
ROOT_MARKER = "settings.gradle.kts"


def find_repo_root(start: Path | None = None) -> Path:
    """Locate the repo root by the stable Gradle marker, never by a movable doc."""
    anchor = (start or _THIS_FILE).resolve()
    # 正常仓库：.../MorningBrief/apps/android/scripts/guards/guard_common.py
    for parent in anchor.parents:
        if (parent / "apps" / "android" / ROOT_MARKER).is_file():
            return parent
    # 独立复制出来的 Android 工程：.../morningbrief-android-build/scripts/guards
    for parent in anchor.parents:
        if (parent / ROOT_MARKER).is_file() and (parent / "app").is_dir():
            return parent
    return Path.cwd()


REPO_ROOT = find_repo_root()
ANDROID_ROOT = REPO_ROOT / "apps" / "android"
EXCLUDED_PARTS = {"build", ".gradle", ".git", "release", ".build-state", ".kotlin", "__pycache__"}


@dataclass(frozen=True)
class Violation:
    path: Path
    line: int
    rule: str
    message: str

    def __str__(self) -> str:
        try:
            rel = self.path.resolve().relative_to(REPO_ROOT.resolve())
        except ValueError:
            rel = self.path
        return f"{rel}:{self.line}: [{self.rule}] {self.message}"


def read_text(path: Path) -> str:
    for encoding in ("utf-8", "gbk"):
        try:
            return path.read_text(encoding=encoding)
        except UnicodeDecodeError:
            continue
    return path.read_text()


def iter_files(root: Path, suffixes: Iterable[str]) -> Iterable[Path]:
    suffixes = tuple(suffixes)
    if not root.is_dir():
        raise SystemExit(f"扫描根目录不存在：{root}")
    for current, dirs, files in os.walk(root):
        dirs[:] = [name for name in dirs if name not in EXCLUDED_PARTS]
        for name in files:
            path = Path(current) / name
            if path.suffix in suffixes:
                yield path


def is_comment_line(line: str) -> bool:
    stripped = line.strip()
    return (
        not stripped
        or stripped.startswith("//")
        or stripped.startswith("/*")
        or stripped.startswith("*")
        or stripped.startswith("<!--")
    )


def scan_lines(path: Path, rules: Iterable[tuple[str, str]], skip_comments: bool = True) -> list[Violation]:
    import re

    hits: list[Violation] = []
    for line_no, line in enumerate(read_text(path).splitlines(), start=1):
        if skip_comments and is_comment_line(line):
            continue
        for pattern, rule in rules:
            if re.search(pattern, line):
                hits.append(Violation(path, line_no, rule, line.strip()))
                break
    return hits


def print_result(name: str, violations: list[Violation], scanned: int) -> int:
    if violations:
        print(f"[{name}] FAIL：{len(violations)} 处违规 / 扫描 {scanned} 个文件")
        for violation in violations:
            print(f"  {violation}")
        return 1
    print(f"[{name}] PASS：扫描 {scanned} 个文件，0 处违规")
    return 0


def android_root_from_args(root_arg: str | None) -> Path:
    return Path(root_arg).resolve() if root_arg else ANDROID_ROOT


def repo_root_from_args(root_arg: str | None) -> Path:
    return Path(root_arg).resolve() if root_arg else REPO_ROOT
