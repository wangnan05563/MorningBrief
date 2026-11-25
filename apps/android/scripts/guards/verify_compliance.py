#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""G9 合规守卫：依赖坐标、Manifest 权限、源码/文案违禁口径。"""
import argparse
import re
from pathlib import Path

from guard_common import android_root_from_args, iter_files, print_result, read_text, Violation

DEPENDENCY_RULES = [
    (r"com\.google\.android\.gms:play-services-ads", "广告 SDK：play-services-ads"),
    (r"com\.google\.android\.ads", "广告 SDK：Google Ads"),
    (r"com\.facebook\.android:audience-network-sdk", "广告 SDK：Meta Audience Network"),
    (r"com\.applovin", "广告 SDK：AppLovin"),
    (r"com\.unity3d\.ads", "广告 SDK：Unity Ads"),
    (r"com\.ironsource", "广告 SDK：ironSource"),
    (r"com\.mbridge\.msdk", "广告 SDK：Mintegral"),
    (r"com\.bytedance.*(?:openadsdk|pangle)", "广告 SDK：Pangle"),
    (r"com\.android\.billingclient:billing", "计费 SDK：Play Billing"),
    (r"com\.google\.android\.gms:play-services-wallet", "支付 SDK：Google Wallet"),
]

PERMISSION_RULES = [
    (r"com\.google\.android\.gms\.permission\.AD_ID", "广告标识权限：AD_ID"),
    (r"com\.android\.vending\.BILLING", "计费权限：BILLING"),
    (r"android\.permission\.READ_PHONE_STATE", "设备标识权限：READ_PHONE_STATE"),
    (r"android\.permission\.READ_CONTACTS", "通讯录权限：READ_CONTACTS"),
    (r"android\.permission\.ACCESS_FINE_LOCATION", "精确定位权限：ACCESS_FINE_LOCATION"),
    (r"android\.permission\.ACCESS_BACKGROUND_LOCATION", "后台定位权限：ACCESS_BACKGROUND_LOCATION"),
    (r"android\.permission\.QUERY_ALL_PACKAGES", "全应用可见权限：QUERY_ALL_PACKAGES"),
]

TEXT_RULES = [
    (r"会员专享|开通会员|付费会员|会员墙|付费解锁", "会员墙/付费闭环"),
    (r"强制登录|必须登录|登录后可见", "强制登录"),
    (r"签到(?:奖励|积分)?|积分商城|签到领", "签到积分"),
    (r"广告位|广告SDK|广告 SDK|插屏广告|激励视频", "广告位/广告 SDK 文案"),
    (r"\bVIP\b|VIP专享", "VIP 会员文案"),
    (r"advertisingId|getAdvertisingId|\bOAID\b", "广告标识采集"),
]

TEXT_SUFFIXES = {".kt", ".java", ".xml"}
GRADLE_SUFFIXES = {".kts", ".toml", ".gradle"}


def scan(android_root: Path) -> list[Violation]:
    violations: list[Violation] = []
    scanned = 0

    gradle_files = list(iter_files(android_root, GRADLE_SUFFIXES))
    for path in gradle_files:
        scanned += 1
        for line_no, line in enumerate(read_text(path).splitlines(), start=1):
            for pattern, message in DEPENDENCY_RULES:
                if re.search(pattern, line, re.IGNORECASE):
                    violations.append(Violation(path, line_no, "G9-dependency", message))
                    break

    manifests = list(iter_files(android_root, {".xml"}))
    manifests = [p for p in manifests if p.name == "AndroidManifest.xml"]
    for path in manifests:
        scanned += 1
        for line_no, line in enumerate(read_text(path).splitlines(), start=1):
            for pattern, message in PERMISSION_RULES:
                if re.search(pattern, line):
                    violations.append(Violation(path, line_no, "G9-permission", message))
                    break

    for path in iter_files(android_root, TEXT_SUFFIXES):
        if path.name == "AndroidManifest.xml":
            continue
        scanned += 1
        for line_no, line in enumerate(read_text(path).splitlines(), start=1):
            for pattern, message in TEXT_RULES:
                if re.search(pattern, line, re.IGNORECASE):
                    violations.append(Violation(path, line_no, "G9-copy", message))
                    break

    return violations


def main() -> int:
    parser = argparse.ArgumentParser(description="G9 compliance guard")
    parser.add_argument("--root", default="")
    args = parser.parse_args()
    root = android_root_from_args(args.root)
    violations = scan(root)
    return print_result("G9 合规守卫", violations, len(list(iter_files(root, {".kt", ".java", ".xml", ".kts", ".toml", ".gradle"}))))


if __name__ == "__main__":
    raise SystemExit(main())
