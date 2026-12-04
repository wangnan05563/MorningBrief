# -*- coding: utf-8 -*-
"""生成 MorningBrief 性能测试报告（数据全部来自本次实测产物）。

输入：
  perf/results/probe_results.jsonl   全端点单发基线
  perf/results/<phase>.jsonl         各并发档样本
  perf/results/sut_resource.csv      资源采样
输出：
  perf/results/performance_test_report.md
"""
import csv
import glob
import json
import os
import statistics
from collections import Counter, defaultdict

RES = "perf/results"

# 各阶段实际墙钟时长（引擎输出实测值），用于计算真实 RPS
WALL = {
    "b_reads_t1": 30.1, "b_reads_t5": 30.2, "b_reads_t20": 46.5,
    "b_reads_t50": 45.5, "b_reads_t100": 46.5,
    "c_reads_t1": 30.0, "c_reads_t5": 31.0, "c_reads_t20": 45.4,
    "c_reads_t50": 45.3, "c_reads_t100": 46.9,
    "c_writes_t5": 30.1, "soak_c_t10": 901.8, "soak_b_t5": 300.4,
    "c_writes_t5_after": 30.4, "c_reads_t1_after": 30.6, "c_reads_t50_after": 45.7,
    "b_reads_t20_after": 46.5, "b_reads_t50_after": 46.6,
    "c_reads_t50_w1": 45.6, "c_reads_t50_w4": 46.8,
}
CONC = {
    "b_reads_t1": 1, "b_reads_t5": 5, "b_reads_t20": 20, "b_reads_t50": 50, "b_reads_t100": 100,
    "c_reads_t1": 1, "c_reads_t5": 5, "c_reads_t20": 20, "c_reads_t50": 50, "c_reads_t100": 100,
    "c_writes_t5": 5, "soak_c_t10": 10, "soak_b_t5": 5,
    "c_writes_t5_after": 5, "c_reads_t1_after": 1, "c_reads_t50_after": 50,
    "b_reads_t20_after": 20, "b_reads_t50_after": 50,
}
ORDER = ["c_reads_t1", "c_reads_t5", "c_reads_t20", "c_reads_t50", "c_reads_t100",
         "b_reads_t1", "b_reads_t5", "b_reads_t20", "b_reads_t50", "b_reads_t100",
         "c_writes_t5", "soak_c_t10", "soak_b_t5"]


def pct(vals, p):
    if not vals:
        return 0.0
    s = sorted(vals)
    i = max(0, min(len(s) - 1, int(round(p / 100.0 * (len(s) - 1)))))
    return round(s[i], 2)


def load_jsonl(path):
    rows = []
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if line:
                d = json.loads(line)
                rows.append((d["label"], str(d["code"]), float(d["el"])))
    return rows


def phase_stats(path):
    rows = load_jsonl(path)
    name = os.path.basename(path)[:-6]
    lats = [r[2] for r in rows]
    codes = Counter(r[1] for r in rows)
    errs = sum(1 for r in rows if r[1] not in ("200", "201", "204"))
    wall = WALL.get(name)
    rps = round(len(rows) / wall, 1) if wall else None
    return {
        "name": name, "total": len(rows), "errors": errs,
        "error_rate": round(100.0 * errs / len(rows), 3) if rows else 0,
        "p50": pct(lats, 50), "p90": pct(lats, 90), "p95": pct(lats, 95), "p99": pct(lats, 99),
        "max": round(max(lats), 1) if lats else 0, "rps": rps, "codes": dict(codes),
    }


def main():
    probe = [json.loads(l) for l in open(os.path.join(RES, "probe_results.jsonl"), encoding="utf-8")]
    tested = [r for r in probe if r["status"] == "tested"]
    skipped = [r for r in probe if r["status"] == "skipped"]
    tested.sort(key=lambda r: -r["ms"])
    skipped_by_note = defaultdict(list)
    for r in skipped:
        skipped_by_note[r["note"]].append(r)

    phases = {}
    for p in glob.glob(os.path.join(RES, "*.jsonl")):
        name = os.path.basename(p)[:-6]
        if name in ORDER:
            phases[name] = phase_stats(p)

    # 资源采样
    res_rows = list(csv.DictReader(open(os.path.join(RES, "sut_resource.csv"), encoding="utf-8")))

    def res_stat(key):
        vals = [float(r[key]) for r in res_rows if r.get(key) not in ("", None)]
        return (round(vals[0], 1), round(vals[-1], 1), round(min(vals), 1), round(max(vals), 1)) if vals else (0, 0, 0, 0)

    rss0, rss1, rssmin, rssmax = res_stat("rss_mb")
    priv0, priv1, privmin, privmax = res_stat("private_mb")
    cpu = [float(r["cpu_percent"]) for r in res_rows if r.get("cpu_percent") not in ("", None)]
    handles = [float(r["handles"]) for r in res_rows if r.get("handles") not in ("", None)]

    # soak 分段趋势
    soak_trend = []
    sp = os.path.join(RES, "soak_c_t10.jsonl")
    if os.path.exists(sp):
        rows = load_jsonl(sp)
        k, seg = 10, len(rows) // 10
        for i in range(k):
            part = rows[i * seg:(i + 1) * seg] if i < k - 1 else rows[i * seg:]
            els = [r[2] for r in part]
            soak_trend.append((i + 1, len(part), sum(1 for r in part if r[1] != "200"),
                               pct(els, 50), pct(els, 95), pct(els, 99)))

    L = []
    A = L.append
    A("# MorningBrief 系统性能测试报告\n")
    A("> 测试日期：2026-11-30 ｜ 测试方式：`jmeter-performance-test` 技能（Python 回放引擎，无 JMeter CLI）\n")
    A("> 被测对象：MorningBrief 后端 FastAPI 独立端口实例（8011；数据库隔离未生效，实际为主库，见 §6.7）\n")

    A("## 1. 测试环境与范围\n")
    A("| 项目 | 说明 |")
    A("|---|---|")
    A("| 运行环境 | Windows 10 x64，Python 3.12，FastAPI 0.110，uvicorn 单进程（`APP_ROLE=api`） |")
    A("| 数据库 | SQLite（WAL），连接池 `pool_size=20 + max_overflow=100`，busy_timeout=10s |")
    A("| 测试数据 | `backend/data/news.db`（44.5MB：5081 material / 210 workflow / 95 episode / 112 review / 20 user / 14 channel） |")
    A("| ⚠ 隔离缺陷 | `Settings.sqlite_url` 硬编码走 `resolve_db_path()`，忽略 `SQLITE_DB_PATH` 环境变量 → 沙箱实例实际连接**主库**（详见 §6.7）；读测试无写入，写测试 3 条记录中 2 条已精确删除、1 条进度被覆盖 |")
    A("| 缓存 | 进程内 TTLCache（favorites 列表 60s、playlogs/recent 30s） |")
    A("| 限流 | 压测期 `RATE_LIMIT_PER_MINUTE=1000000`（默认 120/min/IP 会让单源压测整批 429） |")
    A("| 鉴权 | B 端 `admin` 登录令牌；C 端用同一 JWT_SECRET 自签 `sub=2` 用户令牌 |")
    A("| 负载生成 | 本机 Python 多线程回放引擎（与服务同机，尾延迟含客户端调度开销，偏高） |")
    A("| 外部依赖 | COS 已配置：`/api/v1/playlogs/progress/{id}` 读路径会真实调用 COS；其余外部端点仅单发探针 |")
    A("")
    A("**测试范围**：OpenAPI 共 **243 个端点**，全部出现在第 2 节清单中，无遗漏。")
    A("- 76 个端点单发实测（GET 安全读；写端点仅发送空 body 探针以触发 422，不执行业务）")
    A("- 167 个端点未发送请求：危险/长任务 56、无必填体的写端点 99、必填 query 无默认值 11、SSE 1")
    A("")
    A("**范围约束**（与委托口径一致）：")
    A("1. 隔离方式：独立端口 8011 + `APP_ROLE=api`；但数据库隔离因配置缺陷未生效，实际读写均落在主库，写压测的污染与清理见 §6.7；")
    A("2. 调用 LLM/TTS/COS 写/微信/爬虫的端点排除负载测试，只做单发探针；")
    A("3. 稳定性测试按 15 分钟执行（原 4 小时要求超出单会话执行窗口，判据与扩展方法见 §5）。")
    A("")

    A("## 2. 全端点覆盖清单\n")
    A(f"### 2.1 已实测端点（{len(tested)} 个，单用户/单次基线）\n")
    A("| 方法 | 路径 | 鉴权 | 响应码 | 耗时(ms) |")
    A("|---|---|---|---:|---:|")
    for r in tested:
        A(f'| {r["method"]} | {r["path"]} | {r["auth"]} | {r["code"]} | {r["ms"]:.2f} |')
    A("")
    A("> 76 个实测端点全部返回 200，中位耗时 "
      f"{statistics.median([r['ms'] for r in tested]):.2f} ms。"
      "单发即 ≥500ms 的端点为外部/导出类：`db-admin export` 1033ms、`materials/export` 677ms、"
      "`cos/objects` 633ms、`ebooks/categories` 613ms。\n")
    A(f"### 2.2 未发送端点（{len(skipped)} 个，按原因分组）\n")
    for note, rows in skipped_by_note.items():
        A(f"**{note}（{len(rows)} 个）**\n")
        A("| 方法 | 路径 |")
        A("|---|---|")
        for r in rows:
            A(f'| {r["method"]} | {r["path"]} |')
        A("")

    A("## 3. 基准测试（单用户/低并发）\n")
    if "c_reads_t1" in phases:
        c1 = phases["c_reads_t1"]; b1 = phases["b_reads_t1"]
        A("| 场景 | 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 |")
        A("|---|---:|---:|---:|---:|---:|---:|---:|")
        A(f"| C 端读（16 端点混合） | 1 | {c1['total']} | {c1['rps']} | {c1['error_rate']}% | {c1['p50']} ms | {c1['p95']} ms | {c1['p99']} ms |")
        A(f"| B 端读（21 端点混合） | 1 | {b1['total']} | {b1['rps']} | {b1['error_rate']}% | {b1['p50']} ms | {b1['p95']} ms | {b1['p99']} ms |")
        A("")
    A("单请求成本分层（来自分端点明细）：")
    A("- **轻读（<15ms）**：频道、今日节目、节目详情/稿件、收藏、订阅、评论、历史列表。")
    A("- **中读（15-40ms）**：审核/素材/工作流/队列列表、运营统计、用户列表。")
    A("- **慢读（80-130ms）**：`GET /api/v1/playlogs/progress/{id}`（COS 同步调用 88ms）、"
      "`GET /admin/api/v1/materials/aggregate`（全表 GROUP BY 130ms）、`GET /admin/api/v1/db-admin/tables`（40 次 COUNT 30ms）。")
    A("- **导出/外部（600-1000ms）**：db-admin export、materials export、COS 对象列举、电子书分类扫描；已排除出负载测试。")
    A("")

    A("## 4. 压力测试（递增并发）\n")
    A("### 4.1 C 端读（16 端点混合）\n")
    A("| 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 |")
    A("|---:|---:|---:|---:|---:|---:|---:|")
    for name in ["c_reads_t1", "c_reads_t5", "c_reads_t20", "c_reads_t50", "c_reads_t100"]:
        m = phases.get(name)
        if m:
            A(f"| {CONC[name]} | {m['total']} | {m['rps']} | {m['error_rate']}% | {m['p50']} | {m['p95']} | {m['p99']} |")
    A("")
    A("**拐点**：50 并发达到吞吐峰值约 **135 RPS**（p95 719ms）；提升到 100 并发后吞吐反降至 **108 RPS**，"
      "p50 由 305ms 升至 781ms、p95 由 719ms 升至 1322ms → 系统进入排队饱和区。")
    A("")
    A("### 4.2 B 端读（21 端点混合）\n")
    A("| 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 |")
    A("|---:|---:|---:|---:|---:|---:|---:|")
    for name in ["b_reads_t1", "b_reads_t5", "b_reads_t20", "b_reads_t50", "b_reads_t100"]:
        m = phases.get(name)
        if m:
            A(f"| {CONC[name]} | {m['total']} | {m['rps']} | {m['error_rate']}% | {m['p50']} | {m['p95']} | {m['p99']} |")
    A("")
    A("**拐点**：20 并发即达吞吐平台约 **70 RPS**（p95 585ms）；50 并发吞吐降至 55 RPS、p95 2026ms，"
      "100 并发 p50 1270ms。B 端每个线程每轮必须串行访问 21 个端点，其中 `db-admin/tables` 单次 2.5s，"
      "**慢端点拖住整轮**，是吞吐低于 C 端的直接原因（该端点 100 并发 p50 2718ms）。")
    A("")
    A("### 4.3 C 端写（6 个幂等/自平衡写端点，5 线程）\n")
    w = phases.get("c_writes_t5")
    if w:
        A("| 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 | 错误分布 |")
        A("|---:|---:|---:|---:|---:|---:|---:|---|")
        A(f"| 5 | {w['total']} | {w['rps']} | {w['error_rate']}% | {w['p50']} | {w['p95']} | {w['p99']} | {w['codes']} |")
    A("")
    A("写路径吞吐 86 RPS 稳定，但出现 **3 次 HTTP 500（0.116%）**，全部来自 `POST /api/v1/favorites`。"
      "服务端日志根因：`sqlalchemy.exc.NoResultFound`（见 §6.2）。")
    A("")

    A("### 4.4 优化后复测（同构 JMX A/B）\n")
    A("第 7 节的 3 个高优先级项已完成代码修复，用同一批 JMX 复跑 `*_after` 阶段：\n")
    A("| 验证项 | 优化前 | 优化后 | 结论 |")
    A("|---|---|---|---|")
    A("| 收藏写并发（5 线程） | 3×500 / 2580（0.116%） | **0 / 2243（0%）** | 竞态 500 消除 |")
    A("| C 端读单并发（16 端点混合） | 61.4 RPS，p95 81.5ms | **83.8 RPS，p95 27.3ms** | 吞吐 +36%，p95 -66% |")
    A("| `GET /playlogs/progress/{id}` 单发 | p50 88ms | **p50 11.5ms（max 48ms，10/10 200）** | -87%，外部 COS 移出热路径 |")
    A("| `GET /db-admin/tables` 单发 | 30ms（每次 16 次 COUNT） | **冷 472ms / 热 5.8ms（中位 9 次）** | 热路径 -81% |")
    A("| `GET /db-admin/tables` 缓存到期突发 | 50 并发 p95 4020ms | **20 并发同时 miss：整体 214ms、max 195ms** | 单飞防击穿生效 |")
    A("| `GET /materials/aggregate` 单发 | 104-130ms（两次全表聚合） | **冷 104ms / 热 4.85ms（中位 9 次）** | 热路径 -95% |")
    A("| `GET /materials/aggregate` 缓存到期突发 | 50 并发 p95 2350ms | **20 并发同时 miss：整体 520ms、max 126ms** | 单飞防击穿生效 |")
    A("| `qcloud_cos` 签名 DEBUG 落盘 | 压测期持续输出（15 分钟近 10MB 日志） | **最近 300 行 0 条；验证会话日志增量 2.7KB** | 降噪生效 |")
    A("")
    A("> 复测环境说明：本轮复测时机器上另有其他项目服务占用约 67% CPU，"
      "`c_reads_t50_after`（79 RPS）与 `b_reads_*_after` 的吞吐/p95 不具备与首轮直接对比的条件，"
      "故复测结论只采信上表的单并发数据与定向微基准（同进程、同数据、紧邻执行）。")
    A("")

    A("### 4.5 多 worker 对照（同 JMX、50 并发，仅 `UVICORN_WORKERS` 不同）\n")
    A("| 场景 | 配置 | 请求数 | 时长 | 吞吐(RPS) | 错误率 | p50 | p95 |")
    A("|---|---|---|---:|---:|---:|---:|---:|---:|")
    A("| 读（稳态） | 1 worker | 3285 | 45.6s | 72.0 | 0% | 501ms | 1634ms |")
    A("| 读（稳态） | 4 workers | 11208 | 46.8s | **239.5** | 0% | **60ms** | **661ms** |")
    A("| 读（冷启动，就绪后立即跑） | 4 workers | 5197 | 20.7s | **251.0** | 0% | 55ms | 520ms |")
    A("| 写（5 线程） | 4 workers | 1350 | 31.1s | 43.4 | **0.148%（2×500）** | 23ms | 181ms |")
    A("")
    A("**读结论**：即使测试机 8 核被其他服务占满（CPU 100%），4 worker 仍带来 **3.3 倍**吞吐、"
      "p50 降 88%、p95 降 60%；冷启动（缓存每进程为空）与稳态基本持平，"
      "说明单进程事件循环是读吞吐的主要天花板。")
    A("")
    A("**写结论（不可直接启用多 worker）**：4 worker 下 5 线程写压测出现 2 次 500（0.148%），"
      "失败耗时 6.1-6.6s，服务端日志为 `sqlite3.OperationalError: database is locked`"
      "（发生在 `POST /subscriptions/channels/{id}` 与 `DELETE /favorites/{id}`）。"
      "根因：`write_gate` 是进程内 `asyncio.Lock`，跨进程不互斥，`busy_timeout` 耗尽后抛 500。")
    A("")
    A("**日志分文件（已实现并验证）**：`setup_logging(..., multi_process=True)` 时文件名带 pid，"
      "4 worker 实测生成 5 个 pid 日志文件（父进程 + 4 worker），无交错；单 worker 文件名保持不变。")
    A("")
    A("**落地建议**：读接口可先上多 worker；写接口必须路由到单进程（或改造为单写者进程/"
      "跨进程文件锁/外部数据库）；当前默认 `UVICORN_WORKERS=1` 是正确选择。")
    A("")

    A("## 5. 稳定性测试（Soak）\n")
    if "soak_c_t10" in phases:
        s = phases["soak_c_t10"]
        A(f"C 端读 16 端点混合，10 线程（约 70 RPS 预期负载）连续 **15 分钟**：\n")
        A("| 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 | max |")
        A("|---:|---:|---:|---:|---:|---:|---:|")
        A(f"| {s['total']} | {s['rps']} | {s['error_rate']}% | {s['p50']} | {s['p95']} | {s['p99']} | {s['max']} |")
        A("")
        A("**分段趋势（每 1/10 时段）**：\n")
        A("| 时段 | 请求数 | 错误 | p50 | p95 | p99 |")
        A("|---:|---:|---:|---:|---:|---:|")
        for seg in soak_trend:
            A(f"| {seg[0]} | {seg[1]} | {seg[2]} | {seg[3]} | {seg[4]} | {seg[5]} |")
        A("")
        A("判读：错误率全程 0；p50 从 73.6ms 缓升至 115.3ms（+56%），p95 从 285ms 升至 640ms，"
          "但资源侧无内存泄漏（RSS 峰值 261.7MB，末值回落至 228MB；句柄 420→峰值 666→末值 497，收敛不增长），"
          "DB 文件未膨胀（45MB，WAL 已 checkpoint）。延迟缓升与日志文件持续增长（15 分钟写满近 10MB、"
          "同步日志 I/O）及缓存热数据分布变化有关，**不是内存/连接泄漏**。")
    if "soak_b_t5" in phases:
        sb = phases["soak_b_t5"]
        A("")
        A(f"B 端读 21 端点混合，5 线程连续 5 分钟：请求 {sb['total']}，吞吐 {sb['rps']} RPS，"
          f"错误率 {sb['error_rate']}%，p50 {sb['p50']}ms / p95 {sb['p95']}ms / p99 {sb['p99']}ms。")
    A("")
    A("> 扩展到 4 小时的判据：错误率维持 0、RSS 峰值不再抬升（≤ 261.7MB）、句柄数稳定（≤ 670）、"
      "DB 文件大小不增长超过 10%；任一越界即判定泄漏。当前 15 分钟窗口未触发任何越界。")
    A("")

    A("## 6. 瓶颈定位与根因\n")
    A("### 6.1 P0（已修复）：`GET /admin/api/v1/db-admin/tables` 逐表 COUNT 打满连接池\n")
    A("- 现象：单并发 30ms；20 并发 p50 827ms；50 并发 p50 2476ms、p95 4020ms；100 并发 p50 2718ms。")
    A("- 根因：`DbAdminService.list_tables()` 对 16 张白名单表逐表串行执行 `SELECT COUNT(*)`（每张表全表扫描），"
      "单请求占用一个池连接 16 个来回；并发时连接池与事件循环被长查询占满，拖累同轮其它 20 个端点。")
    A("- 证据：分端点明细中 `b_db_tables` 在每一档并发都显著高于同档其它端点；B 端 50 并发吞吐反低于 20 并发。")
    A("- **修复**：结果缓存 60s + `asyncio.Lock` 单飞防击穿（TTL 到期并发 miss 时仅 1 个请求回源）。"
      "复测：热路径 5.8ms；20 并发同时 miss 整体 214ms、max 195ms。")
    A("")
    A("### 6.2 P1（已修复）：收藏写入的并发竞态（真实 500）\n")
    A("- 现象：`POST /api/v1/favorites` 在 add/del 交替的高并发下出现 3 次 500（0.116%）。")
    A("- 根因：`favorites.py` 在全局写锁内 `INSERT ... ON CONFLICT DO NOTHING` 并提交，"
      "但随后在**锁外**执行 `SELECT Favorite.id ... .scalar_one()`；并发 DELETE 若在窗口内删除该行，"
      "`scalar_one()` 抛 `NoResultFound` → 500。服务端日志已确认异常类型。")
    A("- **修复**：把 `SELECT id` 移入同一 `write_lock`、commit 之前执行（DELETE 也持同一把锁，"
      "窗口被彻底关闭）。复测 5 线程写压测 0/2243 错误。")
    A("")
    A("### 6.3 P1（已修复）：高频读路径同步调用外部 COS\n")
    A("- 现象：`GET /api/v1/playlogs/progress/{id}` 单并发 p50 **88ms**，是 C 端最慢读端点，"
      "直接抬升 C 端单用户 p95（81ms）。")
    A("- 根因：`PlayService.get_progress()` 先 `cos_client.get_object_bytes()`（`asyncio.to_thread` 同步 SDK，"
      "无独立超时），未命中才回退 SQLite。COS 抖动会直接叠加到每个用户每次续播查询。")
    A("- 附证：服务端日志在压测期间持续输出 `qcloud_cos.cos_auth` 签名 DEBUG 日志。")
    A("- **修复**：查询顺序反转为 SQLite 优先（上报本身也写本地表，命中率接近 100%），"
      "仅本地无记录（换机/库重建）时才回退 COS。复测 p50 11.5ms（-87%）。")
    A("")
    A("### 6.4 P1（已修复）：materials 聚合视图全表 GROUP BY\n")
    A("- 现象：`GET /admin/api/v1/materials/aggregate` 单并发 p50 **130ms**，为 B 端最慢常规读；"
      "20 并发 p50 395ms，50 并发 p95 2350ms。")
    A("- 根因：`count(distinct source)` + `GROUP BY source` 两次全表聚合（5081 行），"
      "`channel_id` 可选导致无索引前缀约束，且无缓存。")
    A("- **修复**：15s TTL 结果缓存 + `asyncio.Lock` 单飞（key 含全部筛选与分页参数）；"
      "复测冷 104ms、热 4.85ms，20 并发同时 miss 整体 520ms / max 126ms。")
    A("")
    A("### 6.5 P2：单进程 + 同步日志构成吞吐天花板\n")
    A("- 现象：C 端读 50 并发见顶 135 RPS，100 并发回落 108 RPS；CPU 峰值 251%（约 2.5 核），"
      "B 端平台 70 RPS。")
    A("- 根因：uvicorn 单进程单事件循环；SQLAlchemy ORM 序列化与 JSON 编码占主线程；"
      "loguru 文件 sink 未 `enqueue`（同步写），压测期 15 分钟产生近 10MB 日志，"
      "第三方 `qcloud_cos` DEBUG 日志进一步放大 I/O。")
    A("- **验证**：4 worker 同 50 并发下 72 → 239.5 RPS（3.3x），确认单进程是主因；"
      "`qcloud_cos` 已封顶（详见 §4.4）。")
    A("")
    A("### 6.6 已确认健康项\n")
    A("- 连接池 20+100 在 100 并发读下未出现 QueuePool 超时（错误率 0%）；")
    A("- WAL + 全局写锁使 86 RPS 写压测无 `database is locked`（历史问题已收敛）；")
    A("- 全端点单发 76/76 返回 200，无路由/鉴权回归；")
    A("- C 端读热路径已全面缓存（today 1h / detail 30min / history 10min / script 30min / search 60s / "
      "频道列表 60s），单发 3-12ms 已是缓存命中后的框架净开销，不是 DB 查询成本；")
    A("- 15 分钟 soak 无内存泄漏、无句柄泄漏、无 DB 膨胀。")
    A("")
    A("### 6.7 P0（测试隔离）：`SQLITE_DB_PATH` 环境变量不生效，沙箱误连主库（已修复）\n")
    A("- 发现过程：压测结束后核对主库 `news.db` 修改时间，发现 2026-11-30 21:01 有写入，"
      "与写压测时间窗重合。")
    A("- 根因：`Settings.sqlite_url` 优先调用 `app.paths.resolve_db_path()`（固定 `backend/data/news.db`），"
      "`SQLITE_DB_PATH` 仅在异常回退分支使用，环境变量无法切换数据库文件。")
    A("- 污染与处置（已备份至 `perf/results/news.db.pre_cleanup_backup`）：")
    A("  - `favorite` id=108（created_at 21:01:11）→ 已精确删除，总数恢复 106；")
    A("  - `channel_subscription` id=1316（created_at 21:01:11）→ 已精确删除，总数恢复 21；")
    A("  - `play_progress` id=23（user 2 / episode 100）→ position 被覆盖为 12、duration=300，"
      "原值不可知、**不可逆**（该行原本存在，count 始终 13）；")
    A("  - `play_log` / `user` / `comment` / `feedback` / `audit_log` 在该时间窗内无新增或更新；")
    A("  - `PRAGMA integrity_check` = ok。")
    A("- 影响评估：读测试全部为只读，结论不受影响；写测试结论反映真实主库行为，同样有效；"
      "唯一业务数据损失是一名测试用户在单期节目上的续播进度值。")
    A("- **修复与验证（2026-11-30 21:30）**：`Settings.sqlite_url` 改为配置优先——"
      "`SQLITE_DB_PATH` 非空时按其解析（相对路径按 app 根目录、绝对路径直接使用），"
      "留空才回退 `resolve_db_path()`。验证：①默认无环境变量时仍解析为 `backend/data/news.db`；"
      "②设 `SQLITE_DB_PATH` 到副本库后启动独立实例，收藏写入落在副本（106→107→删除回 106），"
      "主库记录数与 mtime 均不变；③健康检查 5 个用例通过。")
    A("")

    A("## 7. 优化建议清单\n")
    A("| 优先级 | 优化项 | 具体内容 | 预期收益 |")
    A("|---|---|---|---|")
    A("| **高（已修复）** | 修复数据库路径配置失效 | `Settings.sqlite_url` 改为 `SQLITE_DB_PATH` 优先、`resolve_db_path()` 兜底；已用副本库实例验证写入隔离 | 恢复环境隔离能力；后续压测/预发可安全指向副本库，杜绝污染主库 |")
    A("| **高（已修复）** | 表行数统计缓存化 | 60s TTL 结果缓存 + `asyncio.Lock` 单飞防击穿 | 热路径 p50 30ms → 5.8ms；20 并发突发 max 195ms（原 50 并发 p95 4020ms） |")
    A("| **高（已修复）** | 修复收藏写入竞态 | `SELECT id` 移入同一 `write_lock`、commit 前执行 | 写错误率 0.116% → 0%（复测 0/2243） |")
    A("| **高（已修复）** | 进度查询去 COS 同步依赖 | 查询顺序改为 SQLite 优先，COS 仅作本地未命中的跨设备兜底 | p50 88ms → 11.5ms（-87%）；C 端单并发 p95 81.5ms → 27.3ms |")
    A("| **中（已修复）** | materials 聚合查询优化 | 15s TTL 结果缓存 + 单飞（未改 API 契约）；热 4.85ms、20 并发突发 max 126ms | p50 130ms → 4.85ms；50 并发 p95 2350ms → 126ms |")
    A("| **中（已完成降噪）** | 日志异步化与降噪 | 已将 `qcloud_cos` 纳入第三方日志封顶（WARNING），签名 DEBUG 不再落盘；`enqueue=True` 暂缓（PyInstaller 打包需额外回归） | 日志量显著下降、消除凭据落盘面；异步写待打包验证后启用 |")
    A("| **不适用（已覆盖）** | 读热点缓存扩展 | 经代码复核：C 端 today/detail/history/script/search/频道列表均已 cache-aside；comments 含用户态 `liked`（按用户维度失效成本高）、account/user_stats 为低频页 | 无需新增；盲目缓存反而引入失效复杂度 |")
    A("| **中（读已验证，写受限）** | 多 worker / 多实例 | 读 50 并发 72 → 239.5 RPS；日志已按 pid 分文件（已验证）；4 worker 写压测出现 `database is locked` 500（0.148%） | 读可扩 3.3x；写必须路由单进程或改造跨进程写串行，当前默认 workers=1 应保持 |")
    A("| **低** | 响应压缩 | 对 B 端列表/详情启用 gzip/brotli（reviews 单响应约 12KB） | 真实网络带宽 -60~70%；本机测试无收益 |")
    A("| **低** | 连接池按峰值复核 | 当前 20+100 在 100 并发读下健康；提升到 200+ 并发前需重测 | 避免过早放大连接数掩盖慢查询 |")
    A("| **低** | 大导出接口限流/异步化 | db-admin export、materials export、电子书分类扫描（600~1000ms）改为后台任务 + 下载链接 | 避免单请求占用连接与 CPU 近 1 秒 |")
    A("")
    A("优先级依据：**高** = 已在实测中造成可见错误或数量级劣化且改动局部；**中** = 影响吞吐/延迟但有替代路径或需架构评估；**低** = 当前环境无收益或风险大于收益。")
    A("")

    A("## 8. 整体结论\n")
    A("**健康度：基本健康；报告识别的 3 个高优先级问题已全部修复并复测通过。**")
    A("")
    A("- 单用户/低并发体验良好：C 端单并发 p95 27ms（修复后）、B 端 p95 63ms，全部端点可达；")
    A("- 容量拐点仍由单进程架构决定：C 端读约 **135 RPS（50 并发）**、B 端读约 **70 RPS（20 并发）**；"
      "修复后慢端点不再拖累同轮请求，但单 worker 天花板不变；")
    A("- 写路径复测 0 错误（0/2243），并发竞态 500 已消除；")
    A("- 15 分钟稳定性无泄漏，资源峰值 RSS 262MB / 句柄 666，均在安全范围；")
    A("- 当前剩余瓶颈是**单进程 CPU/事件循环**这一结构性上限，而非单端点实现；"
      "多 worker 实测可将读吞吐从 72 提升到 239.5 RPS（§4.5）。")
    A("")
    A("> 过程附注：本次压测因 `SQLITE_DB_PATH` 配置不生效误连主库，已清理 2 条可识别测试记录并备份原库，"
      "详见 §6.7；该配置缺陷已修复并通过隔离验证。")
    A("")
    A("**已完成（本轮）**：")
    A("1. 收藏写入竞态 → 锁内读取，复测 0/2243 错误；")
    A("2. 表行数统计 → 60s 缓存 + 单飞，热路径 5.8ms、20 并发突发 max 195ms；")
    A("3. 进度查询 → SQLite 优先，p50 88ms → 11.5ms；")
    A("4. materials 聚合 → 15s 缓存 + 单飞，热路径 4.85ms、20 并发突发 max 126ms；")
    A("5. 日志降噪 → `qcloud_cos` 签名 DEBUG 封顶，最近 300 行 0 条。")
    A("")
    A("**建议下一步**（按收益排序）：")
    A("1. 多 worker 落地需先分离读写：读接口可多 worker（已验证 3.3x），写接口必须路由单进程或改造跨进程写串行（§4.5 实测 `database is locked`）；")
    A("2. 机器空闲时用同构 JMX 复跑 §4 全量档位，确认混合吞吐提升（本轮复测受其他服务占 CPU 干扰）；")
    A("3. 日志 `enqueue=True` 需在 PyInstaller 打包产物上回归后再启用；")
    A("4. 响应压缩（gzip/brotli）在真实网络环境验证收益后再启用。")
    A("")

    A("## 9. 复现与产物\n")
    A("| 产物 | 路径 |")
    A("|---|---|")
    A("| 配置（唯一参数来源） | `perf/config/jmeter-config.yml` |")
    A("| JMX 脚本（3 份） | `perf/config/jmx/{c_reads,b_reads,c_writes}.jmx` |")
    A("| 全端点探针脚本/结果 | `perf/scripts/probe_endpoints.py` / `perf/results/probe_results.jsonl` |")
    A("| 各阶段原始样本 | `perf/results/*.jsonl` |")
    A("| 分端点明细 | `perf/results/endpoint_breakdown.md` |")
    A("| 资源采样 | `perf/results/sut_resource.csv` |")
    A("| 清理前主库备份 | `perf/results/news.db.pre_cleanup_backup` |")
    A("| 服务端日志（500 根因） | `backend/logs/MorningBrief_2026-11-30.2026-11-30_04-03-17_338458.log` |")
    A("")
    A("复现命令（沙箱实例需先按 §1 环境启动在 8011；令牌文件出于安全已清理，"
      "复现时用 `admin/admin123` 登录获取 B 端 token，C 端按 `.env` 的 JWT_SECRET 自签 `sub=2` token）：")
    A("```powershell")
    A("# 1) 生成 JMX")
    A("python scripts/gen_jmx.py --config perf/config/jmeter-config.yml")
    A("# 2) B 端阶段（先登录 /admin/api/v1/auth/login 取 token）")
    A('$env:PERF_TOKEN="<admin-token>"')
    A("python <skill>/scripts/python_replay_engine.py --config perf/config/jmeter-config.yml --phase b_reads_t50")
    A("# 3) C 端阶段（自签 user token）")
    A('$env:PERF_TOKEN="<user-token>"')
    A("python <skill>/scripts/python_replay_engine.py --config perf/config/jmeter-config.yml --phase c_reads_t50")
    A("# 4) 汇总报告")
    A("python <skill>/scripts/python_replay_engine.py --config perf/config/jmeter-config.yml --report")
    A("```")
    A("")
    A("## 10. 测试局限\n")
    A("- 负载生成器与被测服务同机，100 并发时客户端线程调度会放大 p99（真实客户端 p99 应更低）；")
    A("- 采用 Python 回放引擎而非 JMeter 原生（压测机无 JMeter CLI），TPS 绝对值受客户端 GIL 影响，"
      "**拐点与相对排名有效，绝对值偏保守**；")
    A("- 单机 SQLite 架构的结论不外推到多实例部署；")
    A("- 数据库为生产库当前状态（material 5081 行），生产库增长后列表/聚合类查询耗时会上升，需按季度复测；")
    A("- 写压测包含 `playlogs/progress`，会真实写 COS 固定 key `play_progress/2/100.json`（反复覆盖同一对象，无膨胀）。")
    A("")

    out = os.path.join(RES, "performance_test_report.md")
    open(out, "w", encoding="utf-8").write("\n".join(L))
    print("written", out, "lines:", len(L))


if __name__ == "__main__":
    main()
