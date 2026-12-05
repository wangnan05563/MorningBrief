#!/usr/bin/env python3
"""T07202 视觉矩阵基线对比。

输入两个目录树：baseline/<profile>/<theme>/<page>.png 与 actual/<profile>/<theme>/<page>.png。
输出 PASS/DIFF 明细、Markdown/JSON 报告，并在 --fail-on-diff 时以非零退出码结束。

设计约束：
- 只比较同名 PNG，不把新增页面静默当成通过；缺失基线/实际图都会标 DIFF。
- 容差同时约束「超阈值像素占比」和「平均绝对误差」，避免局部大块错误被平均掉。
- 默认容差与 matrix/tolerance.json 保持一致；CI 可用 CLI 覆盖。
"""
from __future__ import annotations

import argparse
import json
import sys
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable

import numpy as np
from PIL import Image


@dataclass
class ItemResult:
    relative_path: str
    status: str
    width: int | None = None
    height: int | None = None
    diff_pixels: int = 0
    total_pixels: int = 0
    diff_ratio: float = 0.0
    mae: float = 0.0
    max_delta: int = 0
    reason: str = ""
    owner: str = ""
    disposition: str = ""


def iter_pngs(root: Path) -> dict[str, Path]:
    return {
        path.relative_to(root).as_posix(): path
        for path in sorted(root.rglob("*.png"))
    }


def compare_image(
    baseline_path: Path,
    actual_path: Path,
    pixel_threshold: int,
    max_diff_ratio: float,
    max_mae: float,
    owner: str,
) -> ItemResult:
    rel = baseline_path.name
    with Image.open(baseline_path) as baseline_image:
        baseline = np.asarray(baseline_image.convert("RGB"), dtype=np.int16)
    with Image.open(actual_path) as actual_image:
        actual = np.asarray(actual_image.convert("RGB"), dtype=np.int16)

    if baseline.shape != actual.shape:
        return ItemResult(
            relative_path=rel,
            status="DIFF",
            width=int(baseline.shape[1]),
            height=int(baseline.shape[0]),
            diff_ratio=1.0,
            mae=255.0,
            reason=f"尺寸不一致：baseline={baseline.shape[1]}x{baseline.shape[0]}，actual={actual.shape[1]}x{actual.shape[0]}",
            owner=owner,
            disposition="待 UI owner 确认：统一视口后重采集",
        )

    delta = np.abs(baseline - actual)
    max_delta = np.max(delta)
    diff_mask = np.max(delta, axis=2) > pixel_threshold
    diff_pixels = int(np.count_nonzero(diff_mask))
    total_pixels = int(diff_mask.size)
    diff_ratio = diff_pixels / total_pixels if total_pixels else 0.0
    mae = float(np.mean(delta))

    passed = diff_ratio <= max_diff_ratio and mae <= max_mae
    reason = "" if passed else (
        f"diff_ratio={diff_ratio:.4%} > {max_diff_ratio:.4%} 或 "
        f"mae={mae:.3f} > {max_mae:.3f}"
    )
    return ItemResult(
        relative_path=rel,
        status="PASS" if passed else "DIFF",
        width=int(baseline.shape[1]),
        height=int(baseline.shape[0]),
        diff_pixels=diff_pixels,
        total_pixels=total_pixels,
        diff_ratio=diff_ratio,
        mae=mae,
        max_delta=int(max_delta),
        reason=reason,
        owner=owner,
        disposition="无需处置" if passed else "待 UI owner 确认：确认是否预期变更并留审批记录",
    )


def write_markdown(
    path: Path,
    baseline_root: Path,
    actual_root: Path,
    results: list[ItemResult],
    tolerance: dict,
) -> None:
    diffs = [item for item in results if item.status == "DIFF"]
    passes = [item for item in results if item.status == "PASS"]
    generated = datetime.now(timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M:%S %z")
    lines = [
        "# MorningBrief Android 视觉矩阵差异报告",
        "",
        f"- 生成时间：{generated}",
        f"- 基线目录：`{baseline_root}`",
        f"- 实际目录：`{actual_root}`",
        f"- 容差：单通道像素阈值 `{tolerance['pixel_threshold']}`，"
        f"差异像素占比 ≤ `{tolerance['max_diff_ratio']:.4%}`，MAE ≤ `{tolerance['max_mae']}`",
        f"- 矩阵期望：`{tolerance.get('expected_count', len(results))}` 张，实际参与对比 `{len(results)}` 张",
        f"- 结论：**{'PASS' if not diffs else 'DIFF'}**（PASS {len(passes)} / DIFF {len(diffs)} / 总计 {len(results)}）",
        "",
    ]
    if diffs:
        lines += [
            "## 差异项",
            "",
            "| 页面 | 状态 | 差异像素 | 差异占比 | MAE | 最大通道差 | 原因 | Owner | 处置结论 |",
            "| --- | --- | ---: | ---: | ---: | ---: | --- | --- | --- |",
        ]
        for item in diffs:
            lines.append(
                f"| `{item.relative_path}` | {item.status} | {item.diff_pixels} | "
                f"{item.diff_ratio:.4%} | {item.mae:.3f} | {item.max_delta} | "
                f"{item.reason or '-'} | {item.owner} | {item.disposition} |"
            )
        lines.append("")
    else:
        lines += [
            "## 差异项",
            "",
            "无。全部页面在设定容差内与基线一致。",
            "",
        ]

    lines += [
        "## 全量结果",
        "",
        "| 页面 | 状态 | 尺寸 | 差异像素 | 差异占比 | MAE | Owner |",
        "| --- | --- | --- | ---: | ---: | ---: | --- |",
    ]
    for item in results:
        size = f"{item.width}x{item.height}" if item.width else "-"
        lines.append(
            f"| `{item.relative_path}` | {item.status} | {size} | "
            f"{item.diff_pixels} | {item.diff_ratio:.4%} | {item.mae:.3f} | {item.owner} |"
        )
    lines += [
        "",
        "> 说明：截图前通过测试 Activity 隐藏系统栏，并按状态栏高度裁掉顶部；"
        "如出现 DIFF，先确认是否为预期视觉变更，再更新基线并保留审批记录。",
        "",
    ]
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text("\n".join(lines), encoding="utf-8")


def main(argv: Iterable[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Compare MorningBrief visual matrix baseline and actual screenshots.")
    parser.add_argument("--baseline", required=True, type=Path)
    parser.add_argument("--actual", required=True, type=Path)
    parser.add_argument("--report-md", required=True, type=Path)
    parser.add_argument("--report-json", required=True, type=Path)
    parser.add_argument("--config", type=Path, default=None)
    parser.add_argument("--pixel-threshold", type=int, default=None)
    parser.add_argument("--max-diff-ratio", type=float, default=None)
    parser.add_argument("--max-mae", type=float, default=None)
    parser.add_argument("--owner", default=None)
    parser.add_argument("--fail-on-diff", action="store_true")
    args = parser.parse_args(list(argv) if argv is not None else None)

    config = {
        "pixel_threshold": 10,
        "max_diff_ratio": 0.0015,
        "max_mae": 1.0,
        "owner": "@android-ui",
    }
    if args.config and args.config.exists():
        config.update(json.loads(args.config.read_text(encoding="utf-8")))
    if args.pixel_threshold is not None:
        config["pixel_threshold"] = args.pixel_threshold
    if args.max_diff_ratio is not None:
        config["max_diff_ratio"] = args.max_diff_ratio
    if args.max_mae is not None:
        config["max_mae"] = args.max_mae
    if args.owner is not None:
        config["owner"] = args.owner

    baseline_files = iter_pngs(args.baseline)
    actual_files = iter_pngs(args.actual)
    expected_paths: set[str] = set()
    if all(key in config for key in ("profiles", "themes", "screens")):
        expected_paths = {
            f"{profile}/{theme}/{screen}.png"
            for profile in config["profiles"]
            for theme in config["themes"]
            for screen in config["screens"]
        }
    all_paths = sorted(expected_paths | set(baseline_files) | set(actual_files))
    results: list[ItemResult] = []
    for relative in all_paths:
        baseline = baseline_files.get(relative)
        actual = actual_files.get(relative)
        if baseline is None and actual is None:
            results.append(
                ItemResult(
                    relative_path=relative,
                    status="DIFF",
                    reason="基线与实际截图均缺失，矩阵未采集或基线未建立",
                    owner=config["owner"],
                    disposition="待 UI owner 处理：重新采集并补齐基线",
                )
            )
            continue
        if baseline is None:
            results.append(
                ItemResult(
                    relative_path=relative,
                    status="DIFF",
                    reason="实际截图存在但基线缺失，需确认是否新增页面并补基线",
                    owner=config["owner"],
                    disposition="待 UI owner 确认：补充基线或删除误采集",
                )
            )
            continue
        if actual is None:
            results.append(
                ItemResult(
                    relative_path=relative,
                    status="DIFF",
                    reason="实际截图缺失，可能是采集失败或页面未渲染",
                    owner=config["owner"],
                    disposition="待 UI owner 确认：重跑采集并排查渲染失败",
                )
            )
            continue
        result = compare_image(
            baseline,
            actual,
            pixel_threshold=config["pixel_threshold"],
            max_diff_ratio=config["max_diff_ratio"],
            max_mae=config["max_mae"],
            owner=config["owner"],
        )
        result.relative_path = relative
        results.append(result)

    config["expected_count"] = len(expected_paths)
    report = {
        "generated_at": datetime.now(timezone.utc).astimezone().isoformat(),
        "baseline": str(args.baseline),
        "actual": str(args.actual),
        "tolerance": config,
        "summary": {
            "expected": len(expected_paths),
            "total": len(results),
            "pass": sum(1 for item in results if item.status == "PASS"),
            "diff": sum(1 for item in results if item.status == "DIFF"),
            "status": "PASS" if all(item.status == "PASS" for item in results) else "DIFF",
        },
        "items": [asdict(item) for item in results],
    }
    args.report_json.parent.mkdir(parents=True, exist_ok=True)
    args.report_json.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    write_markdown(args.report_md, args.baseline, args.actual, results, config)

    summary = report["summary"]
    print(
        f"Visual matrix: {summary['status']} "
        f"({summary['pass']} PASS / {summary['diff']} DIFF / "
        f"{summary['expected']} expected, {summary['total']} compared)"
    )
    if args.fail_on_diff and summary["diff"] > 0:
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
