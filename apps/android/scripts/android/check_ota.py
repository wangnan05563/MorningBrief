#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""MorningBrief Android OTA manifest / APK 可达性与完整性检查（T06358）。

背景：COS 默认域名对 APK 的 GET 会返回 403 DownloadForbidden，而 HEAD 仍为 200。
因此只做 HEAD 会把「不可下载」误判成「已发布」。本脚本必须实际 GET 并流式计算
SHA-256，才能作为应用内更新链路的放行证据。

用法（标准库，无需第三方依赖）：

    python check_ota.py                      # 检查默认生产清单并下载 APK 校验
    python check_ota.py --no-download        # 只校验清单字段与 APK HEAD（不作为放行证据）
    python check_ota.py --manifest URL --expect-sha256 HEX
    python check_ota.py --json               # 机器可读输出

退出码：0 全部通过；1 任一检查失败；2 参数/网络异常。
"""
import argparse
import hashlib
import json
import re
import sys
import urllib.error
import urllib.request
from datetime import datetime

DEFAULT_MANIFEST = (
    "https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/android/latest.json"
)
SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
TIMEOUT_SEC = 30


class CheckError(RuntimeError):
    pass


def _get(url, method="GET", timeout=TIMEOUT_SEC):
    req = urllib.request.Request(url, method=method, headers={"User-Agent": "MorningBrief-OTA-Check/1.0"})
    return urllib.request.urlopen(req, timeout=timeout)


def check_manifest(url):
    errors = []
    with _get(url) as resp:
        if resp.status != 200:
            raise CheckError("清单 HTTP %s" % resp.status)
        body = resp.read()
        content_type = resp.headers.get("Content-Type", "")
    try:
        data = json.loads(body.decode("utf-8"))
    except Exception as exc:  # noqa: BLE001
        raise CheckError("清单不是合法 JSON：%s" % exc) from exc

    def require(cond, msg):
        if not cond:
            errors.append(msg)

    version_code = data.get("versionCode")
    min_version_code = data.get("minVersionCode")
    version_name = str(data.get("versionName") or "").strip()
    apk_url = str(data.get("url") or "").strip()
    sha256 = str(data.get("sha256") or "").strip().lower()
    rollout = data.get("rolloutPercent")
    published_at = str(data.get("publishedAt") or "").strip()

    require(isinstance(version_code, int) and version_code > 0, "versionCode 必须为正整数")
    require(isinstance(min_version_code, int) and min_version_code > 0, "minVersionCode 必须为正整数")
    if isinstance(version_code, int) and isinstance(min_version_code, int):
        require(min_version_code <= version_code, "minVersionCode 不能大于 versionCode")
    require(bool(version_name), "versionName 不能为空")
    require(apk_url.startswith("https://"), "APK url 必须是 https")
    require(bool(SHA256_RE.match(sha256)), "sha256 必须是 64 位小写十六进制")
    require(isinstance(rollout, (int, float)) and 0 <= rollout <= 100, "rolloutPercent 必须在 0~100")
    try:
        datetime.fromisoformat(published_at.replace("Z", "+00:00"))
    except Exception:
        errors.append("publishedAt 不是 ISO-8601 时间")

    return {
        "manifest_url": url,
        "content_type": content_type,
        "versionCode": version_code,
        "versionName": version_name,
        "minVersionCode": min_version_code,
        "url": apk_url,
        "sha256": sha256,
        "rolloutPercent": rollout,
        "publishedAt": published_at,
        "errors": errors,
    }


def head_apk(url):
    try:
        with _get(url, method="HEAD") as resp:
            return resp.status, resp.headers.get("Content-Length")
    except urllib.error.HTTPError as exc:
        return exc.code, None


def download_and_hash(url):
    digest = hashlib.sha256()
    total = 0
    with _get(url, timeout=180) as resp:
        if resp.status != 200:
            raise CheckError("APK GET HTTP %s" % resp.status)
        while True:
            chunk = resp.read(1024 * 256)
            if not chunk:
                break
            total += len(chunk)
            digest.update(chunk)
    return total, digest.hexdigest()


def main(argv=None):
    parser = argparse.ArgumentParser(description="检查 MorningBrief OTA 清单与实际 APK 下载")
    parser.add_argument("--manifest", default=DEFAULT_MANIFEST, help="latest.json 地址")
    parser.add_argument("--no-download", action="store_true", help="只做 HEAD，不下载 APK（不作为放行证据）")
    parser.add_argument("--expect-sha256", default="", help="可选的期望 SHA-256")
    parser.add_argument("--json", action="store_true", help="输出 JSON")
    args = parser.parse_args(argv)

    try:
        result = check_manifest(args.manifest)
        errors = result["errors"]
        apk_url = result["url"]
        if args.no_download:
            status, length = head_apk(apk_url)
            result["apk_head_status"] = status
            result["apk_head_length"] = length
            if status != 200:
                errors.append("APK HEAD HTTP %s" % status)
        else:
            size, actual = download_and_hash(apk_url)
            result["apk_download_bytes"] = size
            result["apk_actual_sha256"] = actual
            if size <= 0:
                errors.append("APK 下载为空")
            if actual != result["sha256"]:
                errors.append("APK SHA-256 与清单不一致")
            if args.expect_sha256 and actual.lower() != args.expect_sha256.lower():
                errors.append("APK SHA-256 与 --expect-sha256 不一致")
        if args.expect_sha256 and result["sha256"] != args.expect_sha256.lower():
            errors.append("清单 sha256 与 --expect-sha256 不一致")
        result["ok"] = not errors
    except (CheckError, urllib.error.URLError, urllib.error.HTTPError, TimeoutError) as exc:
        result = {"ok": False, "errors": [str(exc)], "manifest_url": args.manifest}
        if args.json:
            print(json.dumps(result, ensure_ascii=False, indent=2))
        else:
            print("FAIL: %s" % exc)
        return 2

    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        print("manifest: %s" % result["manifest_url"])
        print("version: %s (%s), min=%s, rollout=%s%%" % (
            result["versionName"], result["versionCode"], result["minVersionCode"], result["rolloutPercent"]))
        print("apk: %s" % apk_url)
        if "apk_download_bytes" in result:
            print("download: %s bytes" % result["apk_download_bytes"])
            print("sha256: %s (manifest %s)" % (result["apk_actual_sha256"], result["sha256"]))
        elif "apk_head_status" in result:
            print("head: HTTP %s, length=%s" % (result["apk_head_status"], result["apk_head_length"]))
        if errors:
            print("FAIL:")
            for item in errors:
                print(" - %s" % item)
        else:
            print("PASS: OTA 清单与 APK 下载校验通过")
    return 0 if result["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
