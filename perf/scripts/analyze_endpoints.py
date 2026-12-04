# -*- coding: utf-8 -*-
"""按端点聚合各阶段 jsonl，输出 Markdown 表（用于定位慢端点与并发劣化）。

输入：perf/results/<phase>.jsonl（引擎输出）
输出：perf/results/endpoint_breakdown.md
"""
import glob
import json
import os
import statistics
from collections import defaultdict


def pct(vals, p):
    if not vals:
        return 0.0
    s = sorted(vals)
    k = max(0, min(len(s) - 1, int(round(p / 100.0 * (len(s) - 1)))))
    return round(s[k], 2)


def load(path):
    rows = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                d = json.loads(line)
                rows.append((d["label"], str(d["code"]), float(d["el"])))
    return rows


def main():
    phases = sorted(glob.glob("perf/results/*_t*.jsonl"))
    # 按阶段分组展示：并发档位 -> 端点
    lines = ["# 分端点性能明细（按阶段）\n"]
    for path in phases:
        name = os.path.basename(path).replace(".jsonl", "")
        rows = load(path)
        if not rows:
            continue
        by = defaultdict(list)
        for label, code, el in rows:
            by[label].append((code, el))
        lines.append(f"## {name}（{len(rows)} 样本）\n")
        lines.append("| 端点 | 请求数 | 错误数 | 错误率 | p50(ms) | p90(ms) | p95(ms) | p99(ms) | max(ms) |")
        lines.append("|---|---:|---:|---:|---:|---:|---:|---:|---:|")
        for label, lst in sorted(by.items(), key=lambda kv: -pct([e for _, e in kv[1]], 95)):
            codes = [c for c, _ in lst]
            els = [e for _, e in lst]
            errs = sum(1 for c in codes if c not in ("200", "201", "204"))
            lines.append(
                f"| {label} | {len(lst)} | {errs} | {100.0 * errs / len(lst):.2f}% | "
                f"{pct(els, 50)} | {pct(els, 90)} | {pct(els, 95)} | {pct(els, 99)} | {max(els):.2f} |"
            )
        lines.append("")
    open("perf/results/endpoint_breakdown.md", "w", encoding="utf-8").write("\n".join(lines))
    print("written perf/results/endpoint_breakdown.md, phases:", len(phases))


if __name__ == "__main__":
    main()
