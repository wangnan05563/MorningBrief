#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""G11 日志卫生守卫：敏感日志、明文令牌、println、外部存储通道。"""
import argparse
import re
from pathlib import Path

from guard_common import android_root_from_args, is_comment_line, iter_files, print_result, read_text, Violation

RULES = [
    (r"\bprintln\s*\(", "禁止 println"),
    (r"\bSystem\.out\.print", "禁止 System.out"),
    (r"\bprintStackTrace\s*\(", "禁止 printStackTrace"),
    (
        r"Log\.(?:v|d|i|w|e|wtf)\s*\([^)]*(?:token|openid|accessToken|refreshToken|url|fileName|filePath)",
        "日志包含 token/openid/URL/文件名",
    ),
    (
        r"(?i)\b[A-Za-z0-9_]*(?:accessToken|refreshToken|openid|token|secret|password)[A-Za-z0-9_]*\s*=\s*\"[^\"]{8,}\"",
        "源码出现明文敏感字段",
    ),
    (
        r"getExternalStorage|getExternalFilesDir|getExternalCacheDir|Environment\.getExternalStorage|MediaStore\.",
        "外部存储/公共媒体库通道",
    ),
]


def scan(android_root: Path) -> list[Violation]:
    violations: list[Violation] = []
    scanned = 0
    for path in iter_files(android_root, {".kt", ".java"}):
        scanned += 1
        for line_no, line in enumerate(read_text(path).splitlines(), start=1):
            if is_comment_line(line):
                continue
            for pattern, message in RULES:
                if re.search(pattern, line):
                    violations.append(Violation(path, line_no, "G11-log", message))
                    break
    return violations


def main() -> int:
    parser = argparse.ArgumentParser(description="G11 log hygiene guard")
    parser.add_argument("--root", default="")
    args = parser.parse_args()
    root = android_root_from_args(args.root)
    violations = scan(root)
    scanned = len(list(iter_files(root, {".kt", ".java"})))
    return print_result("G11 日志卫生守卫", violations, scanned)


if __name__ == "__main__":
    raise SystemExit(main())
