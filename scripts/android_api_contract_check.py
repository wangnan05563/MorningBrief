#!/usr/bin/env python3
"""T07192：Android C 端 REST API 契约检查。

对运行中的后端逐项校验 Android `ContentApi` 使用的响应结构。
默认检查隔离测试实例 http://127.0.0.1:8001，可用 --base-url 覆盖。
"""
from __future__ import annotations

import argparse
import json
import sys
import urllib.request

REQUIRED_EPISODE_FIELDS = {
    "id": int,
    "date": str,
    "title": str,
    "duration": int,
    "audio_url": str,
    "channel_id": int,
    "status": str,
}


def fetch(base: str, path: str) -> dict:
    with urllib.request.urlopen(base.rstrip("/") + path, timeout=10) as response:
        assert response.status == 200, f"{path} HTTP {response.status}"
        payload = json.loads(response.read().decode("utf-8"))
    assert payload.get("code") == 0, f"{path} business code={payload.get('code')}"
    assert isinstance(payload.get("data"), (dict, list)), f"{path} missing data"
    return payload["data"]


def check_episode(item: dict, where: str) -> None:
    for key, expected in REQUIRED_EPISODE_FIELDS.items():
        assert key in item, f"{where} missing {key}"
        assert isinstance(item[key], expected), f"{where}.{key} type={type(item[key]).__name__}"
    assert item["duration"] > 0, f"{where}.duration must be positive"
    assert item["audio_url"].startswith("http"), f"{where}.audio_url is not a URL"


def check_history_episode(item: dict, where: str) -> None:
    for key, expected in (("id", int), ("date", str), ("title", str), ("duration", int), ("channel_id", int)):
        assert key in item, f"{where} missing {key}"
        assert isinstance(item[key], expected), f"{where}.{key} type={type(item[key]).__name__}"
    assert item["duration"] > 0, f"{where}.duration must be positive"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", default="http://127.0.0.1:8001")
    args = parser.parse_args()

    channels = fetch(args.base_url, "/api/v1/channels")
    assert isinstance(channels.get("list"), list) and channels["list"], "channels.list empty"
    for channel in channels["list"]:
        for key, expected in (("id", int), ("name", str), ("channel_type", str)):
            assert isinstance(channel.get(key), expected), f"channel.{key} invalid"

    today = fetch(args.base_url, "/api/v1/episodes/today")
    assert isinstance(today, list) and today, "episodes/today empty"
    for episode in today:
        check_episode(episode, "today")

    history = fetch(args.base_url, "/api/v1/episodes/history?page=1&size=5")
    assert isinstance(history.get("list"), list), "history.list missing"
    assert isinstance(history.get("total"), int), "history.total missing"
    assert len(history["list"]) <= 5, "history page size exceeded"
    for episode in history["list"]:
        check_history_episode(episode, "history")

    episode_id = today[0]["id"]
    detail = fetch(args.base_url, f"/api/v1/episodes/{episode_id}")
    check_episode(detail, "detail")
    assert detail["id"] == episode_id, "detail id mismatch"

    script = fetch(args.base_url, f"/api/v1/episodes/{episode_id}/script")
    assert script.get("episode_id") == episode_id, "script episode_id mismatch"
    assert isinstance(script.get("script"), str) and script["script"].strip(), "script empty"

    print(f"PASS channels={len(channels['list'])} today={len(today)} history={len(history['list'])}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
