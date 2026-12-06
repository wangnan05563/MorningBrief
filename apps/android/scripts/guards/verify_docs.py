#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""G12 文档守卫：TODO/TBD、开发域名、繁体字、越界承诺、本地失效链接。"""
import argparse
import re
from pathlib import Path
from urllib.parse import urlparse

from guard_common import print_result, read_text, repo_root_from_args, Violation

DOCS = [
    "docs/README.md",
    "docs/product/android/MorningBrief-Android-App-PRD-v1.2-20261124.md",
    "README.md",
    "apps/android/README.md",
]

TODO_RULES = [
    # 只认独立标记（TODO: / - TODO / 行首 TODO），不把规格里「无 TODO/TBD」这类
    # 规则描述当成未完成项；TODO/TBD 连写同样不算独立标记。
    (r"(?<![A-Za-z/])(?:TODO|TBD)(?![/A-Za-z])", "TODO 未完成标记"),
]

DEV_HOST_RULES = [
    (r"\blocalhost\b", "开发域名：localhost"),
    (r"\b127\.0\.0\.1\b", "开发域名：127.0.0.1"),
    (r"\b0\.0\.0\.0\b", "开发域名：0.0.0.0"),
    (r"\b192\.168\.\d{1,3}\.\d{1,3}\b", "开发域名：192.168.x.x"),
    (r"\b10\.\d{1,3}\.\d{1,3}\.\d{1,3}\b", "开发域名：10.x.x.x"),
    (r"\b172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3}\b", "开发域名：172.16-31.x.x"),
]

# 繁体字集合刻意只放简体文档中不会正常出现的字，避免把「环境/方案/行为」误判。
TRADITIONAL_CHARS = set("與為這個來時間發現進開關於後麼應該選擇確認資訊網頁檔測試環偵錯錄製權驗證")

PROMISE_RULES = [
    (r"永久免费|永不收费|终身免费", "越界承诺：永久免费"),
    (r"100%\s*(?:安全|无风险|有效|成功)", "越界承诺：100% 效果"),
    (r"绝对安全|零风险|稳赚|保证赚钱", "越界承诺：绝对化收益/安全"),
    (r"全网唯一|全网第一|行业最强", "越界承诺：排他性宣传"),
]

LINK_RE = re.compile(r"\[[^\]]+\]\(([^)]+)\)")


def _local_target(doc: Path, target: str) -> Path | None:
    parsed = urlparse(target.strip())
    if parsed.scheme in ("http", "https", "mailto", "tel"):
        return None
    if target.startswith("#"):
        return None
    clean = target.split("#", 1)[0].split("?", 1)[0].strip()
    if not clean:
        return None
    return (doc.parent / clean).resolve()


def scan(repo_root: Path) -> list[Violation]:
    violations: list[Violation] = []
    scanned = 0
    for rel in DOCS:
        path = repo_root / rel
        if not path.is_file():
            violations.append(Violation(path, 1, "G12-doc", f"缺少文档：{rel}"))
            continue
        scanned += 1
        text = read_text(path)
        for line_no, line in enumerate(text.splitlines(), start=1):
            for pattern, message in TODO_RULES + DEV_HOST_RULES + PROMISE_RULES:
                if re.search(pattern, line, re.IGNORECASE):
                    violations.append(Violation(path, line_no, "G12-doc", message))
                    break
            for char in TRADITIONAL_CHARS:
                if char in line:
                    violations.append(Violation(path, line_no, "G12-traditional", f"繁体字：{char}"))
                    break
            for match in LINK_RE.finditer(line):
                target = _local_target(path, match.group(1))
                if target is not None and not target.exists():
                    violations.append(Violation(path, line_no, "G12-link", f"本地链接失效：{match.group(1)}"))
    return violations


def main() -> int:
    parser = argparse.ArgumentParser(description="G12 documentation guard")
    parser.add_argument("--root", default="")
    args = parser.parse_args()
    root = repo_root_from_args(args.root)
    violations = scan(root)
    return print_result("G12 文档守卫", violations, len([r for r in DOCS if (root / r).is_file()]))


if __name__ == "__main__":
    raise SystemExit(main())
