# -*- coding: utf-8 -*-
"""全端点单发基准探针。

覆盖口径（243 个 OpenAPI 端点全部出现在报告中，不遗漏）：
- read/ext 的 GET：带真实路径参数发送；read 发 3 次取中位，ext 只发 1 次（避免重复触发外部调用）
- 非 GET：仅当 OpenAPI 声明了必填请求体时发送空 JSON `{}`，预期 422 —— 只验证路由与鉴权链路，不执行业务
- risky：不发送（删除/备份/导入/触发工作流/长任务），仅记录并说明排除原因

输出：perf/results/probe_results.jsonl（逐端点）与 perf/results/probe_summary.md（汇总）
"""
import json
import statistics
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = "http://127.0.0.1:8011"
ENDPOINTS = "perf/config/endpoints.json"
# utf-8-sig：PowerShell Set-Content -Encoding UTF8 会写 BOM，带 BOM 的 token 会让
# urllib 拒绝非 ASCII header（表现为全部请求 000，是工具缺陷而非服务缺陷）
ADMIN_TOKEN = open("perf/config/admin_token.txt", encoding="utf-8-sig").read().strip()
USER_TOKEN = open("perf/config/user_token.txt", encoding="utf-8").read().strip()
OUT_JSONL = "perf/results/probe_results.jsonl"
OUT_MD = "perf/results/probe_summary.md"

# 路径参数取真实存在的业务 ID（来自沙箱快照），保证命中真实查询分支而非 404
PATH_VALUES = {
    "channel_id": "13",
    "material_id": "5081",
    "placement_id": "1",
    "review_id": "112",
    "script_id": "131",
    "workflow_id": "wf-20261124-0014",
    "episode_id": "100",
    "comment_id": "1",
    "feedback_id": "1",
    "user_id": "2",
    "admin_id": "1",
    "table": "material",
    "pk_value": "5081",
    "log_id": "1",
    "template_id": "1",
    "stat_id": "1",
    "item_id": "1",
    "path": "test.mp3",
    "filename": "test.mp3",
    "task_id": "1",
    "key": "test",
    "name": "test",
    "action": "approve",
    "status": "pending",
}

# SSE 长连接会挂起整个探针，单独跳过
SKIP_PATHS = {"/admin/api/v1/events/stream"}


def resolve_path(path: str) -> str:
    for k, v in PATH_VALUES.items():
        path = path.replace("{%s}" % k, urllib.parse.quote(v))
    return path


def fetch_spec() -> dict:
    with urllib.request.urlopen(BASE + "/openapi.json", timeout=10) as r:
        return json.loads(r.read().decode("utf-8"))


def body_required(op: dict) -> bool:
    rb = op.get("requestBody") or {}
    schema = (((rb.get("content") or {}).get("application/json") or {}).get("schema") or {})
    return bool(schema.get("required"))


def default_query(op: dict) -> dict:
    out = {}
    for p in op.get("parameters") or []:
        if p.get("in") != "query":
            continue
        name = p.get("name")
        schema = p.get("schema") or {}
        if "default" in schema:
            out[name] = schema["default"]
        elif "example" in schema:
            out[name] = schema["example"]
        elif p.get("required"):
            return None  # 必填且无默认值 -> 放弃发送，避免产生错误语义的请求
    return out


def send(method: str, url: str, token: str, body=None, timeout: float = 10) -> tuple[str, float, int]:
    headers = {"Authorization": "Bearer " + token, "Accept": "application/json"}
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            raw = r.read()
            return str(r.status), round((time.perf_counter() - t0) * 1000, 2), len(raw)
    except urllib.error.HTTPError as e:
        raw = e.read()
        return str(e.code), round((time.perf_counter() - t0) * 1000, 2), len(raw)
    except Exception:
        return "000", round((time.perf_counter() - t0) * 1000, 2), 0


def main() -> None:
    spec = fetch_spec()
    data = json.load(open(ENDPOINTS, encoding="utf-8"))
    rows = []
    for ep in data["endpoints"]:
        path, method, kind = ep["path"], ep["method"], ep["kind"]
        op = (spec["paths"].get(path) or {}).get(method.lower(), {})
        token = ADMIN_TOKEN if ep["auth"] == "admin" else USER_TOKEN
        rec = {"method": method, "path": path, "kind": kind, "auth": ep["auth"],
               "summary": ep["summary"]}
        if path in SKIP_PATHS:
            rec.update(status="skipped", code="-", ms=0, note="SSE 长连接，不纳入性能测试")
            rows.append(rec)
            continue
        if kind == "risky":
            rec.update(status="skipped", code="-", ms=0,
                       note="危险/长任务端点，未发送请求（报告中单列）")
            rows.append(rec)
            continue
        if method == "GET":
            q = default_query(op)
            if q is None:
                rec.update(status="skipped", code="-", ms=0,
                           note="必填 query 参数无默认值，未构造请求")
                rows.append(rec)
                continue
            url = BASE + resolve_path(path)
            if q:
                url += "?" + urllib.parse.urlencode(q)
            times = []
            code, ms, size = send(method, url, token)
            times.append(ms)
            # read 类重复 3 次取中位数，压低单次抖动；ext 类只发一次避免重复外部调用
            if kind == "read":
                for _ in range(2):
                    c2, m2, s2 = send(method, url, token)
                    times.append(m2)
                    code, ms, size = c2, m2, s2
            rec.update(status="tested", code=code, ms=round(statistics.median(times), 2),
                       bytes=size, note="")
        else:
            if not body_required(op):
                rec.update(status="skipped", code="-", ms=0,
                           note="无必填请求体，空 body 会执行业务，未发送")
                rows.append(rec)
                continue
            url = BASE + resolve_path(path)
            code, ms, size = send(method, url, token, body={})
            rec.update(status="tested", code=code, ms=ms, bytes=size,
                       note="空 body 探针，预期 422（验证路由/鉴权链路，不执行业务）")
        rows.append(rec)
        print(f'{rec["status"]:8} {rec["code"]:5} {rec["ms"]:9.2f}ms {method:6} {path}', flush=True)

    with open(OUT_JSONL, "w", encoding="utf-8") as f:
        for r in rows:
            f.write(json.dumps(r, ensure_ascii=False) + "\n")

    tested = [r for r in rows if r["status"] == "tested"]
    skipped = [r for r in rows if r["status"] == "skipped"]
    codes = {}
    for r in tested:
        codes[r["code"]] = codes.get(r["code"], 0) + 1
    slow = sorted([r for r in tested if r["ms"] >= 500], key=lambda x: -x["ms"])[:15]
    lines = ["# 全端点单发基准探针汇总\n",
             f"- 端点总数：{len(rows)}",
             f"- 已实测：{len(tested)}；未发送：{len(skipped)}",
             f"- 响应码分布：{json.dumps(codes, ensure_ascii=False)}",
             f"- 实测耗时中位：{statistics.median([r['ms'] for r in tested]) if tested else 0:.2f} ms",
             f"- 最慢端点 TOP15：\n",
             "| 方法 | 路径 | 码 | 耗时(ms) |", "|---|---|---|---:|"]
    for r in slow:
        lines.append(f'| {r["method"]} | {r["path"]} | {r["code"]} | {r["ms"]:.2f} |')
    lines.append("\n## 未发送端点清单\n")
    lines.append("| 方法 | 路径 | 原因 |")
    lines.append("|---|---|---|")
    for r in skipped:
        lines.append(f'| {r["method"]} | {r["path"]} | {r["note"]} |')
    open(OUT_MD, "w", encoding="utf-8").write("\n".join(lines) + "\n")
    print(json.dumps({"total": len(rows), "tested": len(tested), "skipped": len(skipped),
                      "codes": codes}, ensure_ascii=False))


if __name__ == "__main__":
    main()
