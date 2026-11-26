#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""G10 设计令牌守卫：feature 层硬编码色值、dp/sp 尺寸、字重/字体族与自建排版。"""
import argparse
import re
from pathlib import Path

from guard_common import android_root_from_args, is_comment_line, iter_files, print_result, read_text, Violation

RULES = [
    (r"Color\(\s*0x[0-9A-Fa-f]{6,8}", "硬编码色值：Color(0x...)"),
    (r"0x[0-9A-Fa-f]{8}", "硬编码 ARGB 色值"),
    (r"Color\.(?:Black|White|Red|Green|Blue|Yellow|Cyan|Magenta|Gray|LightGray|DarkGray)", "硬编码命名色"),
    (r"\b\d+(?:\.\d+)?\.(?:dp|sp)\b", "硬编码尺寸：数字 dp/sp"),
    (r"\bDp\(\s*\d", "硬编码 Dp(...)"),
    (r"\bTextUnit\(\s*\d", "硬编码 TextUnit(...)"),
    (r"FontWeight\.[A-Za-z]", "硬编码字重：FontWeight.*，改用 MorningBriefFontWeights"),
    (r"TextStyle\(", "硬编码 TextStyle，改用 MaterialTheme.typography"),
    (r"FontFamily\.", "硬编码字体族：FontFamily.*"),
    (r"\bTypography\(", "Feature 层禁止自建 Typography"),
]


def scan(android_root: Path) -> list[Violation]:
    feature_root = android_root / "feature"
    if not feature_root.is_dir():
        return []
    violations: list[Violation] = []
    scanned = 0
    for path in iter_files(feature_root, {".kt", ".java"}):
        scanned += 1
        for line_no, line in enumerate(read_text(path).splitlines(), start=1):
            if is_comment_line(line):
                continue
            for pattern, message in RULES:
                if re.search(pattern, line):
                    violations.append(Violation(path, line_no, "G10-token", message))
                    break
    return violations


def main() -> int:
    parser = argparse.ArgumentParser(description="G10 design token guard")
    parser.add_argument("--root", default="")
    args = parser.parse_args()
    root = android_root_from_args(args.root)
    violations = scan(root)
    scanned = len(list(iter_files(root / "feature", {".kt", ".java"}))) if (root / "feature").is_dir() else 0
    return print_result("G10 设计令牌守卫", violations, scanned)


if __name__ == "__main__":
    raise SystemExit(main())
