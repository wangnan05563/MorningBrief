# -*- coding: utf-8 -*-
"""从沙箱实例拉取 OpenAPI，生成全端点清单并做初步分类。

分类目的：决定每个端点在性能测试中的处理方式。
- read:  纯本地读（GET，无外部调用），纳入负载测试
- write: 本地写（POST/PUT/PATCH/DELETE），只做单发探针，避免污染与副作用
- ext:   会调用外部服务（LLM/TTS/COS/微信/爬虫/隧道），只做单发探针
- risky: 危险操作（删除库/备份/导入/导出/批量/工作流触发），不发送请求，仅记录

启发式规则先粗分，随后用 HTTP 探针的真实响应码与耗时复核。
"""
import json
import sys
import urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8011"
OUT = sys.argv[2] if len(sys.argv) > 2 else "perf/config/endpoints.json"

# 外部依赖关键词：命中即视为 ext（宁可多排除，避免压测触发真实外部调用）
EXT_KEYWORDS = (
    "ai", "tts", "audio", "cos", "crawler", "crawl", "search", "web_search",
    "workflow", "generate", "preview", "tts_preview", "sync", "import", "upload",
    "ebook", "book_pool", "tunnel", "mobile", "notification", "backup", "restore",
    "export", "batch", "db_admin", "maintenance", "review/auto", "test",
    "assistant", "stats", "client_report", "share", "qrcode", "rss",
)
# 危险/高副作用关键词：不发送请求
RISKY_KEYWORDS = (
    "delete", "remove", "clear", "reset", "restore", "backup", "import",
    "db_admin", "maintenance", "shutdown", "restart", "purge", "truncate",
    "logout", "change-password", "workflow", "generate", "publish", "trigger",
    "approve", "reject", "audit", "seed", "init",
)
# 公开端点（无需 token）
PUBLIC_PREFIXES = (
    "/api/health", "/api/v1/auth/login", "/api/v1/channels", "/api/v1/episodes",
    "/api/v1/courses", "/api/v1/comments", "/api/v1/client-report",
    "/api/v1/cos/", "/admin/api/v1/auth/login", "/api/internal/",
)


def fetch_spec() -> dict:
    with urllib.request.urlopen(BASE + "/openapi.json", timeout=10) as r:
        return json.loads(r.read().decode("utf-8"))


def classify(path: str, method: str) -> str:
    low = path.lower()
    if any(k in low for k in RISKY_KEYWORDS):
        return "risky"
    if any(k in low for k in EXT_KEYWORDS):
        return "ext"
    if method in ("GET", "HEAD"):
        return "read"
    return "write"


def main() -> None:
    spec = fetch_spec()
    rows = []
    for path, ops in spec.get("paths", {}).items():
        for method, op in ops.items():
            if method not in ("get", "post", "put", "delete", "patch"):
                continue
            auth = "admin" if path.startswith("/admin/") else (
                "public" if path.startswith(PUBLIC_PREFIXES) else "user")
            params = [
                p.get("name") for p in (op.get("parameters") or [])
                if p.get("in") in ("path", "query")
            ]
            rows.append({
                "method": method.upper(),
                "path": path,
                "summary": op.get("summary") or op.get("operationId") or "",
                "auth": auth,
                "kind": classify(path, method.upper()),
                "params": params,
                "tags": op.get("tags") or [],
            })
    rows.sort(key=lambda x: (x["path"], x["method"]))
    meta = {
        "base_url": BASE,
        "total": len(rows),
        "by_kind": {},
        "by_auth": {},
    }
    for r in rows:
        meta["by_kind"][r["kind"]] = meta["by_kind"].get(r["kind"], 0) + 1
        meta["by_auth"][r["auth"]] = meta["by_auth"].get(r["auth"], 0) + 1
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump({"meta": meta, "endpoints": rows}, f, ensure_ascii=False, indent=1)
    print(json.dumps(meta, ensure_ascii=False, indent=2))
    for r in rows:
        print(f'{r["kind"]:6} {r["auth"]:6} {r["method"]:6} {r["path"]}  {r["summary"][:40]}')


if __name__ == "__main__":
    main()
