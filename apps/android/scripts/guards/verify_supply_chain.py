#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""G13 供应链守卫：Gradle 分发校验、依赖版本锁定、仓库 HTTPS、权限白名单与 copyleft 依赖。"""
import argparse
import re
from pathlib import Path

from guard_common import android_root_from_args, iter_files, print_result, read_text, Violation

ALLOWED_PERMISSIONS = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK",
    "android.permission.POST_NOTIFICATIONS",
    "android.permission.WAKE_LOCK",
    # T06375：应用内下载 APK 后交给系统安装器，Android 8+ 需要该权限（用户仍可在系统设置拒绝）。
    "android.permission.REQUEST_INSTALL_PACKAGES",
}

FORBIDDEN_MODULES = [
    (r"org\.gnu", "GPL：org.gnu"),
    (r"com\.gnu", "GPL：com.gnu"),
    (r"com\.mysql:mysql-connector", "GPL：MySQL Connector"),
    (r"org\.mariadb\.jdbc", "LGPL：MariaDB JDBC"),
    (r"com\.sleepycat", "Sleepycat：Berkeley DB"),
    (r"org\.robovm", "GPL：RoboVM"),
]

DYNAMIC_VERSION = re.compile(r"(?:\+|\blatest\.|\bSNAPSHOT\b|\[|\])", re.IGNORECASE)
VERSION_LINE = re.compile(r'^\s*([A-Za-z0-9_-]+)\s*=\s*"([^"]+)"\s*$')
PERMISSION_LINE = re.compile(r'<uses-permission(?:-sdk-23)?\s+android:name="([^"]+)"')


def scan(android_root: Path) -> list[Violation]:
    violations: list[Violation] = []
    scanned = 0

    wrapper = android_root / "gradle" / "wrapper" / "gradle-wrapper.properties"
    if wrapper.is_file():
        scanned += 1
        text = read_text(wrapper)
        distribution = re.search(r"distributionUrl=([^\n]+)", text)
        if distribution:
            url = distribution.group(1).replace("\\:", ":")
            if not url.startswith("https://"):
                violations.append(Violation(wrapper, text[: distribution.start()].count("\n") + 1, "G13-wrapper", "Gradle 分发地址必须为 HTTPS"))
        else:
            violations.append(Violation(wrapper, 1, "G13-wrapper", "缺少 distributionUrl"))
        checksum = re.search(r"distributionSha256Sum=([0-9a-fA-F]{64})", text)
        if not checksum:
            violations.append(Violation(wrapper, 1, "G13-wrapper", "缺少 distributionSha256Sum（64 位 SHA-256）"))
        if not re.search(r"validateDistributionUrl=true", text):
            violations.append(Violation(wrapper, 1, "G13-wrapper", "validateDistributionUrl 必须为 true"))

    catalog = android_root / "gradle" / "libs.versions.toml"
    if catalog.is_file():
        scanned += 1
        in_versions = False
        for line_no, line in enumerate(read_text(catalog).splitlines(), start=1):
            stripped = line.strip()
            if stripped.startswith("["):
                in_versions = stripped == "[versions]"
                continue
            if not in_versions or not stripped or stripped.startswith("#"):
                continue
            match = VERSION_LINE.match(line)
            if match and DYNAMIC_VERSION.search(match.group(2)):
                violations.append(Violation(catalog, line_no, "G13-version", f"依赖版本未锁定：{match.group(1)}={match.group(2)}"))

    for path in iter_files(android_root, {".kts", ".gradle"}):
        if path.name == "settings.gradle.kts":
            scanned += 1
            for line_no, line in enumerate(read_text(path).splitlines(), start=1):
                if re.search(r'uri\("http://', line):
                    violations.append(Violation(path, line_no, "G13-repo", "Maven 仓库必须使用 HTTPS"))
        if path.name.endswith(".gradle.kts") or path.name.endswith(".gradle"):
            scanned += 1
            for line_no, line in enumerate(read_text(path).splitlines(), start=1):
                for pattern, message in FORBIDDEN_MODULES:
                    if re.search(pattern, line, re.IGNORECASE):
                        violations.append(Violation(path, line_no, "G13-copyleft", message))
                direct = re.search(r'(?:implementation|api|runtimeOnly|compileOnly)\s*\(\s*"([^"]+:[^"]+:[^"]+)"', line)
                if direct and DYNAMIC_VERSION.search(direct.group(1).split(":")[-1]):
                    violations.append(Violation(path, line_no, "G13-version", f"直接依赖版本未锁定：{direct.group(1)}"))

    manifests = [path for path in iter_files(android_root, {".xml"}) if path.name == "AndroidManifest.xml"]
    for path in manifests:
        scanned += 1
        for line_no, line in enumerate(read_text(path).splitlines(), start=1):
            for name in PERMISSION_LINE.findall(line):
                if name not in ALLOWED_PERMISSIONS:
                    violations.append(Violation(path, line_no, "G13-permission", f"权限不在白名单：{name}"))

    return violations


def main() -> int:
    parser = argparse.ArgumentParser(description="G13 supply-chain guard")
    parser.add_argument("--root", default="")
    args = parser.parse_args()
    root = android_root_from_args(args.root)
    violations = scan(root)
    return print_result("G13 供应链守卫", violations, len(list(iter_files(root, {".xml", ".kts", ".gradle", ".toml"}))))


if __name__ == "__main__":
    raise SystemExit(main())
