#!/usr/bin/env python3
"""Render docs/legal/android-privacy.md to a static HTML page for store review.

Single source: docs/legal/android-privacy.md (same body as the in-app asset).
Output: docs/legal/android-privacy.html, uploaded to COS by the release operator.

Usage:
    python render_privacy.py [--check]

--check exits non-zero when the committed HTML is stale.
"""
from __future__ import annotations

import argparse
import hashlib
import re
import sys
from pathlib import Path

try:
    import markdown
except ImportError:  # 依赖缺失时给可执行提示，而不是裸 traceback
    markdown = None

ROOT = Path(__file__).resolve().parents[4]
SRC = ROOT / "docs" / "legal" / "android-privacy.md"
OUT = ROOT / "docs" / "legal" / "android-privacy.html"
DATE_RE = re.compile(r"生效日期：(\d{4}-\d{2}-\d{2})")

TEMPLATE = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>MorningBrief Android 隐私政策</title>
<meta name="description" content="MorningBrief Android 隐私政策（生效日期 {effective_date}）">
<style>
:root {{ color-scheme: light dark; }}
* {{ box-sizing: border-box; }}
body {{
  margin: 0; padding: 32px 20px 64px;
  font: 16px/1.75 -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Microsoft YaHei", sans-serif;
  color: #1f2328; background: #f6f7f9;
}}
main {{
  max-width: 760px; margin: 0 auto; padding: 40px 44px;
  background: #fff; border-radius: 16px; box-shadow: 0 2px 16px rgba(0,0,0,.06);
}}
h1 {{ font-size: 28px; line-height: 1.35; margin: 0 0 8px; }}
h2 {{ font-size: 20px; margin: 32px 0 12px; padding-top: 8px; border-top: 1px solid #eaecef; }}
p, li {{ color: #2f353c; }}
ol, ul {{ padding-left: 1.4em; }}
li {{ margin: 6px 0; }}
code {{ padding: 2px 6px; border-radius: 6px; background: #f1f3f5; font-size: .92em; }}
footer {{ max-width: 760px; margin: 16px auto 0; color: #6b7280; font-size: 13px; text-align: center; }}
@media (max-width: 640px) {{
  body {{ padding: 16px 10px 40px; }}
  main {{ padding: 26px 20px; border-radius: 12px; }}
  h1 {{ font-size: 23px; }}
}}
</style>
</head>
<body>
<main>
{body}
</main>
<footer>
  <p>生效日期：{effective_date} · 本页与 App 内置隐私政策正文一致</p>
  <p>源文件：docs/legal/android-privacy.md</p>
</footer>
</body>
</html>
"""


def read_effective_date(source: str) -> str:
    """生效日期以 Markdown 正文为唯一来源，避免模板常量与正文漂移。"""
    match = DATE_RE.search(source)
    if not match:
        raise SystemExit("android-privacy.md 缺少「生效日期：YYYY-MM-DD」")
    return match.group(1)


def render() -> str:
    source = SRC.read_text(encoding="utf-8")
    body = markdown.markdown(source, extensions=["extra", "sane_lists"])
    return TEMPLATE.format(body=body, effective_date=read_effective_date(source))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--check", action="store_true", help="fail if output is stale")
    args = parser.parse_args()

    if markdown is None:
        print(
            "缺少依赖 Markdown：python -m pip install -r "
            "apps/android/scripts/android/requirements.txt",
            file=sys.stderr,
        )
        return 2

    html = render()
    if args.check:
        current = OUT.read_text(encoding="utf-8") if OUT.exists() else ""
        # 编辑器/Windows 可能把已提交文件写成 CRLF，比较前归一化，避免假 STALE。
        current = current.lstrip("\ufeff").replace("\r\n", "\n")
        if current != html:
            print(f"STALE: {OUT} is out of date; run render_privacy.py")
            return 1
        print(f"OK: {OUT} is up to date")
        return 0

    OUT.write_text(html, encoding="utf-8", newline="\n")
    digest = hashlib.sha256(html.encode("utf-8")).hexdigest()
    print(f"WROTE: {OUT}")
    print(f"SHA256: {digest}")
    print(f"SOURCE_SHA256: {hashlib.sha256(SRC.read_bytes()).hexdigest()}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
