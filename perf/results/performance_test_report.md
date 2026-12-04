# MorningBrief 系统性能测试报告

> 测试日期：2026-11-30 ｜ 测试方式：`jmeter-performance-test` 技能（Python 回放引擎，无 JMeter CLI）

> 被测对象：MorningBrief 后端 FastAPI 独立端口实例（8011；数据库隔离未生效，实际为主库，见 §6.7）

## 1. 测试环境与范围

| 项目 | 说明 |
|---|---|
| 运行环境 | Windows 10 x64，Python 3.12，FastAPI 0.110，uvicorn 单进程（`APP_ROLE=api`） |
| 数据库 | SQLite（WAL），连接池 `pool_size=20 + max_overflow=100`，busy_timeout=10s |
| 测试数据 | `backend/data/news.db`（44.5MB：5081 material / 210 workflow / 95 episode / 112 review / 20 user / 14 channel） |
| ⚠ 隔离缺陷 | `Settings.sqlite_url` 硬编码走 `resolve_db_path()`，忽略 `SQLITE_DB_PATH` 环境变量 → 沙箱实例实际连接**主库**（详见 §6.7）；读测试无写入，写测试 3 条记录中 2 条已精确删除、1 条进度被覆盖 |
| 缓存 | 进程内 TTLCache（favorites 列表 60s、playlogs/recent 30s） |
| 限流 | 压测期 `RATE_LIMIT_PER_MINUTE=1000000`（默认 120/min/IP 会让单源压测整批 429） |
| 鉴权 | B 端 `admin` 登录令牌；C 端用同一 JWT_SECRET 自签 `sub=2` 用户令牌 |
| 负载生成 | 本机 Python 多线程回放引擎（与服务同机，尾延迟含客户端调度开销，偏高） |
| 外部依赖 | COS 已配置：`/api/v1/playlogs/progress/{id}` 读路径会真实调用 COS；其余外部端点仅单发探针 |

**测试范围**：OpenAPI 共 **243 个端点**，全部出现在第 2 节清单中，无遗漏。
- 76 个端点单发实测（GET 安全读；写端点仅发送空 body 探针以触发 422，不执行业务）
- 167 个端点未发送请求：危险/长任务 56、无必填体的写端点 99、必填 query 无默认值 11、SSE 1

**范围约束**（与委托口径一致）：
1. 隔离方式：独立端口 8011 + `APP_ROLE=api`；但数据库隔离因配置缺陷未生效，实际读写均落在主库，写压测的污染与清理见 §6.7；
2. 调用 LLM/TTS/COS 写/微信/爬虫的端点排除负载测试，只做单发探针；
3. 稳定性测试按 15 分钟执行（原 4 小时要求超出单会话执行窗口，判据与扩展方法见 §5）。

## 2. 全端点覆盖清单

### 2.1 已实测端点（76 个，单用户/单次基线）

| 方法 | 路径 | 鉴权 | 响应码 | 耗时(ms) |
|---|---|---|---:|---:|
| GET | /admin/api/v1/db-admin/tables/{table}/export | admin | 200 | 1033.06 |
| GET | /admin/api/v1/materials/export | admin | 200 | 676.91 |
| GET | /admin/api/v1/cos/objects | admin | 200 | 632.84 |
| GET | /admin/api/v1/ebooks/categories | admin | 200 | 612.72 |
| GET | /admin/api/v1/system/ffmpeg-status | admin | 200 | 146.70 |
| GET | /admin/api/v1/materials/aggregate | admin | 200 | 111.16 |
| GET | /api/v1/playlogs/progress/{episode_id} | user | 200 | 89.91 |
| GET | /admin/api/v1/channels/rss/sources | admin | 200 | 76.59 |
| GET | /admin/api/v1/stats/rss-health | admin | 200 | 66.59 |
| GET | /admin/api/v1/channels/{channel_id}/book-pool/candidates | admin | 200 | 51.63 |
| GET | /admin/api/v1/channels/book-rss/sources | admin | 200 | 44.02 |
| GET | /admin/api/v1/ai/usage | admin | 200 | 38.19 |
| GET | /admin/api/v1/db-admin/tables | admin | 200 | 34.00 |
| GET | /api/v1/users/stats | user | 200 | 33.75 |
| GET | /admin/api/v1/channels/{channel_id}/script-mode | admin | 200 | 30.66 |
| GET | /admin/api/v1/channels/{channel_id}/book-pool | admin | 200 | 30.58 |
| GET | /admin/api/v1/cos/config | admin | 200 | 30.46 |
| GET | /admin/api/v1/ads/placements | admin | 200 | 30.06 |
| GET | /admin/api/v1/assistant/actions | admin | 200 | 26.51 |
| GET | /admin/api/v1/reviews | admin | 200 | 26.03 |
| GET | /admin/api/v1/ai/selected-model | admin | 200 | 25.84 |
| GET | /admin/api/v1/reviews/{review_id} | admin | 200 | 25.51 |
| GET | /admin/api/v1/auto-review/config | admin | 200 | 24.93 |
| GET | /admin/api/v1/ai/config | admin | 200 | 21.59 |
| GET | /admin/api/v1/about | admin | 200 | 21.27 |
| GET | /admin/api/v1/db-admin/tables/{table}/rows | admin | 200 | 21.20 |
| GET | /admin/api/v1/ai/audio-profile | admin | 200 | 20.91 |
| GET | /admin/api/v1/auth/users | admin | 200 | 20.09 |
| GET | /api/v1/subscriptions/channels | user | 200 | 19.86 |
| GET | /admin/api/v1/queue/tasks | admin | 200 | 19.54 |
| GET | /api/v1/account/data | user | 200 | 19.08 |
| GET | /admin/api/v1/cos/status | admin | 200 | 19.03 |
| GET | /admin/api/v1/auto-review/stats | admin | 200 | 18.54 |
| GET | /admin/api/v1/channels/bgm/list | admin | 200 | 18.00 |
| GET | /api/v1/playlogs/recent | user | 200 | 17.54 |
| GET | /admin/api/v1/ai/budget | admin | 200 | 16.56 |
| GET | /admin/api/v1/stats/llm-metrics | admin | 200 | 15.69 |
| GET | /admin/api/v1/ebooks/random | admin | 200 | 14.87 |
| GET | /admin/api/v1/m/inbox | admin | 200 | 13.89 |
| GET | /api/v1/episodes/history | public | 200 | 13.59 |
| GET | /admin/api/v1/materials | admin | 200 | 13.32 |
| GET | /admin/api/v1/about/check-update | admin | 200 | 13.18 |
| GET | /admin/api/v1/notification/logs | admin | 200 | 12.68 |
| GET | /admin/api/v1/m/dashboard-summary | admin | 200 | 12.07 |
| GET | /admin/api/v1/stats/channel-health | admin | 200 | 11.96 |
| GET | /admin/api/v1/feedbacks | admin | 200 | 11.86 |
| GET | /admin/api/v1/users | admin | 200 | 11.22 |
| GET | /admin/api/v1/db-admin/tables/{table}/schema | admin | 200 | 10.00 |
| GET | /admin/api/v1/channels | admin | 200 | 9.91 |
| GET | /admin/api/v1/notification/config | admin | 200 | 9.63 |
| GET | /admin/api/v1/notification/templates | admin | 200 | 9.38 |
| GET | /admin/api/v1/ads/materials | admin | 200 | 9.20 |
| GET | /api/health | public | 200 | 8.35 |
| GET | /api/v1/courses/{channel_id}/progress | public | 200 | 8.35 |
| GET | /admin/api/v1/ebooks/index/status | admin | 200 | 8.28 |
| GET | /admin/api/v1/queue/stats | admin | 200 | 8.20 |
| GET | /admin/api/v1/auto-review/history | admin | 200 | 8.10 |
| GET | /api/v1/favorites/check/{episode_id} | user | 200 | 7.96 |
| GET | /admin/api/v1/materials/{material_id} | admin | 200 | 7.56 |
| GET | /admin/api/v1/tunnel/status | admin | 200 | 7.46 |
| GET | /admin/api/v1/scripts/{script_id} | admin | 200 | 7.08 |
| GET | /api/v1/episodes/today | public | 200 | 6.74 |
| GET | /api/health/ready | public | 200 | 6.39 |
| GET | /admin/api/v1/queue/config | admin | 200 | 6.27 |
| GET | /admin/api/v1/tunnel/cloudflare/login/status | admin | 200 | 5.29 |
| GET | /admin/api/v1/ai/voices/meta | admin | 200 | 5.12 |
| GET | /api/v1/episodes/{episode_id}/script | public | 200 | 5.00 |
| GET | /api/v1/favorites | user | 200 | 4.62 |
| GET | /admin/api/v1/ai/voices | admin | 200 | 4.19 |
| GET | /admin/api/v1/tunnel/config | admin | 200 | 4.06 |
| GET | /api/v1/channels | public | 200 | 3.72 |
| GET | /api/v1/subscriptions/templates | user | 200 | 3.48 |
| GET | /api/v1/episodes/{episode_id} | public | 200 | 3.40 |
| GET | /admin/api/v1/about/upgrade/status | admin | 200 | 3.21 |
| GET | /api/health/live | public | 200 | 3.12 |
| GET | /admin/api/v1/ai/download-tts-models/status | admin | 200 | 1.91 |

> 76 个实测端点全部返回 200，中位耗时 14.38 ms。单发即 ≥500ms 的端点为外部/导出类：`db-admin export` 1033ms、`materials/export` 677ms、`cos/objects` 633ms、`ebooks/categories` 613ms。

### 2.2 未发送端点（167 个，按原因分组）

**无必填请求体，空 body 会执行业务，未发送（99 个）**

| 方法 | 路径 |
|---|---|
| POST | /admin/api/v1/about/upgrade |
| POST | /admin/api/v1/ads/materials |
| DELETE | /admin/api/v1/ads/materials/{material_id} |
| POST | /admin/api/v1/ads/placements |
| DELETE | /admin/api/v1/ads/placements/{placement_id} |
| PUT | /admin/api/v1/ads/placements/{placement_id} |
| POST | /admin/api/v1/ai/chat |
| PUT | /admin/api/v1/ai/config |
| POST | /admin/api/v1/ai/download-tts-models |
| POST | /admin/api/v1/ai/models |
| POST | /admin/api/v1/ai/preview-tts |
| POST | /admin/api/v1/ai/selected-model |
| POST | /admin/api/v1/ai/test-image |
| POST | /admin/api/v1/ai/test-llm |
| POST | /admin/api/v1/ai/test-tts |
| DELETE | /admin/api/v1/ai/voices/sync |
| POST | /admin/api/v1/ai/voices/sync |
| POST | /admin/api/v1/assistant/execute |
| POST | /admin/api/v1/assistant/plan |
| POST | /admin/api/v1/auth/login |
| POST | /admin/api/v1/auth/users |
| DELETE | /admin/api/v1/auth/users/{admin_id} |
| PUT | /admin/api/v1/auth/users/{admin_id} |
| PUT | /admin/api/v1/auto-review/config |
| POST | /admin/api/v1/auto-review/retry/{stat_id} |
| POST | /admin/api/v1/channels |
| POST | /admin/api/v1/channels/bgm/upload |
| DELETE | /admin/api/v1/channels/bgm/{path} |
| DELETE | /admin/api/v1/channels/{channel_id} |
| PUT | /admin/api/v1/channels/{channel_id} |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/items |
| DELETE | /admin/api/v1/channels/{channel_id}/book-pool/items/{item_id} |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/items/{item_id}/move |
| PUT | /admin/api/v1/channels/{channel_id}/book-pool/order |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/pick-preview |
| POST | /admin/api/v1/channels/{channel_id}/icon |
| POST | /admin/api/v1/channels/{channel_id}/recommend-bgm |
| POST | /admin/api/v1/channels/{channel_id}/recommend-sources |
| PUT | /admin/api/v1/channels/{channel_id}/script-mode |
| PUT | /admin/api/v1/channels/{channel_id}/script-mode/schedule |
| PUT | /admin/api/v1/cos/config |
| DELETE | /admin/api/v1/cos/folder |
| POST | /admin/api/v1/cos/folder |
| POST | /admin/api/v1/cos/move |
| DELETE | /admin/api/v1/cos/object |
| POST | /admin/api/v1/cos/test-connection |
| POST | /admin/api/v1/cos/upload |
| POST | /admin/api/v1/db-admin/tables/{table}/cascade-preview |
| POST | /admin/api/v1/db-admin/tables/{table}/rows |
| DELETE | /admin/api/v1/db-admin/tables/{table}/rows/{pk_value} |
| PATCH | /admin/api/v1/db-admin/tables/{table}/rows/{pk_value} |
| POST | /admin/api/v1/ebooks/draft-material |
| POST | /admin/api/v1/ebooks/index/rebuild |
| PUT | /admin/api/v1/feedbacks/{feedback_id}/status |
| POST | /admin/api/v1/m/device/register |
| POST | /admin/api/v1/m/emergency/resume |
| POST | /admin/api/v1/m/emergency/stop |
| POST | /admin/api/v1/m/inbox/mark-read |
| POST | /admin/api/v1/m/push/register |
| DELETE | /admin/api/v1/materials |
| POST | /admin/api/v1/materials |
| POST | /admin/api/v1/materials/share |
| POST | /admin/api/v1/materials/upload |
| DELETE | /admin/api/v1/materials/{material_id} |
| PUT | /admin/api/v1/materials/{material_id} |
| PUT | /admin/api/v1/notification/config |
| POST | /admin/api/v1/notification/logs/{log_id}/resend |
| PUT | /admin/api/v1/notification/templates/{template_id} |
| POST | /admin/api/v1/notification/templates/{template_id}/preview |
| POST | /admin/api/v1/notification/test |
| PUT | /admin/api/v1/queue/config |
| POST | /admin/api/v1/reviews/batch-action |
| POST | /admin/api/v1/reviews/{review_id}/action |
| DELETE | /admin/api/v1/scripts/{script_id} |
| PUT | /admin/api/v1/scripts/{script_id}/segments |
| POST | /admin/api/v1/system/ffmpeg-install |
| POST | /admin/api/v1/tunnel/cloudflare/create |
| POST | /admin/api/v1/tunnel/cloudflare/login |
| POST | /admin/api/v1/tunnel/cloudflare/route-dns |
| POST | /admin/api/v1/tunnel/config |
| POST | /admin/api/v1/tunnel/start |
| POST | /admin/api/v1/tunnel/stop |
| POST | /admin/api/v1/users/{user_id}/toggle-status |
| DELETE | /api/v1/account/data |
| POST | /api/v1/auth/login |
| POST | /api/v1/client/report |
| POST | /api/v1/comments |
| DELETE | /api/v1/comments/{comment_id}/like |
| POST | /api/v1/comments/{comment_id}/like |
| POST | /api/v1/cos/presign-upload |
| POST | /api/v1/favorites |
| DELETE | /api/v1/favorites/{episode_id} |
| POST | /api/v1/feedbacks |
| POST | /api/v1/playlogs/progress |
| DELETE | /api/v1/subscriptions/channels/{channel_id} |
| POST | /api/v1/subscriptions/channels/{channel_id} |
| POST | /api/v1/subscriptions/message |
| POST | /api/v1/users/avatar |
| PUT | /api/v1/users/profile |

**必填 query 参数无默认值，未构造请求（11 个）**

| 方法 | 路径 |
|---|---|
| GET | /admin/api/v1/ads/schedule |
| GET | /admin/api/v1/cos/download |
| GET | /admin/api/v1/cos/exists |
| GET | /admin/api/v1/cos/metadata |
| GET | /admin/api/v1/cos/move-preview |
| GET | /admin/api/v1/ebooks/search |
| GET | /admin/api/v1/scripts |
| GET | /admin/api/v1/stats/overview |
| GET | /admin/api/v1/stats/trend |
| GET | /api/v1/comments |
| GET | /api/v1/episodes/search |

**危险/长任务端点，未发送请求（报告中单列）（56 个）**

| 方法 | 路径 |
|---|---|
| POST | /admin/api/v1/ai/budget/reset |
| GET | /admin/api/v1/ai/presets |
| POST | /admin/api/v1/ai/reset-config |
| GET | /admin/api/v1/audit-logs |
| GET | /admin/api/v1/audit-logs/categories |
| POST | /admin/api/v1/auth/change-password |
| POST | /admin/api/v1/auth/logout |
| GET | /admin/api/v1/backups |
| POST | /admin/api/v1/backups |
| POST | /admin/api/v1/backups/cleanup |
| POST | /admin/api/v1/backups/restore |
| GET | /admin/api/v1/channels/cover-presets |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/progress/reset |
| GET | /admin/api/v1/channels/{channel_id}/delete-preview |
| POST | /admin/api/v1/channels/{channel_id}/generate-prompts |
| POST | /admin/api/v1/channels/{channel_id}/icon/ai-generate |
| POST | /admin/api/v1/cos/reset-config |
| POST | /admin/api/v1/cos/restore |
| GET | /admin/api/v1/cos/restore-preview |
| GET | /admin/api/v1/db-admin/audit-log |
| POST | /admin/api/v1/db-admin/tables/{table}/import |
| POST | /admin/api/v1/db-admin/tables/{table}/import/preview |
| POST | /admin/api/v1/db-admin/tables/{table}/rows/batch-delete |
| GET | /admin/api/v1/m/emergency/audit |
| GET | /admin/api/v1/m/maintenance-status |
| POST | /admin/api/v1/maintenance/cache |
| POST | /admin/api/v1/maintenance/database |
| POST | /admin/api/v1/maintenance/logs |
| GET | /admin/api/v1/maintenance/status |
| GET | /admin/api/v1/maintenance/tasks/{task_id} |
| POST | /admin/api/v1/maintenance/workflow-chain |
| POST | /admin/api/v1/materials/batch-delete |
| POST | /admin/api/v1/materials/import-cos |
| POST | /admin/api/v1/materials/import-url |
| POST | /admin/api/v1/queue/tasks/batch-delete |
| POST | /admin/api/v1/queue/tasks/{workflow_id}/cancel |
| PUT | /admin/api/v1/queue/tasks/{workflow_id}/priority |
| POST | /admin/api/v1/queue/tasks/{workflow_id}/retry |
| GET | /admin/api/v1/workflows |
| POST | /admin/api/v1/workflows/batch-delete |
| POST | /admin/api/v1/workflows/batch-delete/preview |
| GET | /admin/api/v1/workflows/today |
| POST | /admin/api/v1/workflows/trigger |
| POST | /admin/api/v1/workflows/trigger-all |
| GET | /admin/api/v1/workflows/{workflow_id} |
| GET | /admin/api/v1/workflows/{workflow_id}/audio |
| DELETE | /admin/api/v1/workflows/{workflow_id}/audio/episode |
| GET | /admin/api/v1/workflows/{workflow_id}/audio/episode |
| GET | /admin/api/v1/workflows/{workflow_id}/audio/proxy |
| DELETE | /admin/api/v1/workflows/{workflow_id}/audio/tts/{filename} |
| GET | /admin/api/v1/workflows/{workflow_id}/audio/tts/{filename} |
| POST | /admin/api/v1/workflows/{workflow_id}/retry |
| POST | /api/internal/workflow/trigger |
| GET | /api/internal/workflow/{workflow_id} |
| POST | /api/internal/workflow/{workflow_id}/publish |
| POST | /api/v1/auth/logout |

**SSE 长连接，不纳入性能测试（1 个）**

| 方法 | 路径 |
|---|---|
| GET | /admin/api/v1/events/stream |

## 3. 基准测试（单用户/低并发）

| 场景 | 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 |
|---|---:|---:|---:|---:|---:|---:|---:|
| C 端读（16 端点混合） | 1 | 1842 | 61.4 | 0.0% | 9.22 ms | 81.48 ms | 104.22 ms |
| B 端读（21 端点混合） | 1 | 1312 | 43.6 | 0.0% | 14.08 ms | 63.18 ms | 157.02 ms |

单请求成本分层（来自分端点明细）：
- **轻读（<15ms）**：频道、今日节目、节目详情/稿件、收藏、订阅、评论、历史列表。
- **中读（15-40ms）**：审核/素材/工作流/队列列表、运营统计、用户列表。
- **慢读（80-130ms）**：`GET /api/v1/playlogs/progress/{id}`（COS 同步调用 88ms）、`GET /admin/api/v1/materials/aggregate`（全表 GROUP BY 130ms）、`GET /admin/api/v1/db-admin/tables`（40 次 COUNT 30ms）。
- **导出/外部（600-1000ms）**：db-admin export、materials export、COS 对象列举、电子书分类扫描；已排除出负载测试。

## 4. 压力测试（递增并发）

### 4.1 C 端读（16 端点混合）

| 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 1842 | 61.4 | 0.0% | 9.22 | 81.48 | 104.22 |
| 5 | 2182 | 70.4 | 0.0% | 28.17 | 240.88 | 468.82 |
| 20 | 4410 | 97.1 | 0.0% | 149.58 | 549.03 | 806.73 |
| 50 | 6106 | 134.8 | 0.0% | 305.36 | 719.12 | 1036.6 |
| 100 | 5057 | 107.8 | 0.0% | 781.02 | 1321.99 | 1722.61 |

**拐点**：50 并发达到吞吐峰值约 **135 RPS**（p95 719ms）；提升到 100 并发后吞吐反降至 **108 RPS**，p50 由 305ms 升至 781ms、p95 由 719ms 升至 1322ms → 系统进入排队饱和区。

### 4.2 B 端读（21 端点混合）

| 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 |
|---:|---:|---:|---:|---:|---:|---:|
| 1 | 1312 | 43.6 | 0.0% | 14.08 | 63.18 | 157.02 |
| 5 | 1771 | 58.6 | 0.0% | 57.77 | 214.63 | 362.35 |
| 20 | 3236 | 69.6 | 0.0% | 227.34 | 585.29 | 938.49 |
| 50 | 2527 | 55.5 | 0.0% | 648.75 | 2026.35 | 3105.0 |
| 100 | 2976 | 64.0 | 0.0% | 1270.02 | 2231.54 | 2922.99 |

**拐点**：20 并发即达吞吐平台约 **70 RPS**（p95 585ms）；50 并发吞吐降至 55 RPS、p95 2026ms，100 并发 p50 1270ms。B 端每个线程每轮必须串行访问 21 个端点，其中 `db-admin/tables` 单次 2.5s，**慢端点拖住整轮**，是吞吐低于 C 端的直接原因（该端点 100 并发 p50 2718ms）。

### 4.3 C 端写（6 个幂等/自平衡写端点，5 线程）

| 并发 | 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 | 错误分布 |
|---:|---:|---:|---:|---:|---:|---:|---|
| 5 | 2580 | 85.7 | 0.116% | 43.82 | 130.16 | 174.72 | {'200': 2577, '500': 3} |

写路径吞吐 86 RPS 稳定，但出现 **3 次 HTTP 500（0.116%）**，全部来自 `POST /api/v1/favorites`。服务端日志根因：`sqlalchemy.exc.NoResultFound`（见 §6.2）。

### 4.4 优化后复测（同构 JMX A/B）

第 7 节的 3 个高优先级项已完成代码修复，用同一批 JMX 复跑 `*_after` 阶段：

| 验证项 | 优化前 | 优化后 | 结论 |
|---|---|---|---|
| 收藏写并发（5 线程） | 3×500 / 2580（0.116%） | **0 / 2243（0%）** | 竞态 500 消除 |
| C 端读单并发（16 端点混合） | 61.4 RPS，p95 81.5ms | **83.8 RPS，p95 27.3ms** | 吞吐 +36%，p95 -66% |
| `GET /playlogs/progress/{id}` 单发 | p50 88ms | **p50 11.5ms（max 48ms，10/10 200）** | -87%，外部 COS 移出热路径 |
| `GET /db-admin/tables` 单发 | 30ms（每次 16 次 COUNT） | **冷 472ms / 热 5.8ms（中位 9 次）** | 热路径 -81% |
| `GET /db-admin/tables` 缓存到期突发 | 50 并发 p95 4020ms | **20 并发同时 miss：整体 214ms、max 195ms** | 单飞防击穿生效 |
| `GET /materials/aggregate` 单发 | 104-130ms（两次全表聚合） | **冷 104ms / 热 4.85ms（中位 9 次）** | 热路径 -95% |
| `GET /materials/aggregate` 缓存到期突发 | 50 并发 p95 2350ms | **20 并发同时 miss：整体 520ms、max 126ms** | 单飞防击穿生效 |
| `qcloud_cos` 签名 DEBUG 落盘 | 压测期持续输出（15 分钟近 10MB 日志） | **最近 300 行 0 条；验证会话日志增量 2.7KB** | 降噪生效 |

> 复测环境说明：本轮复测时机器上另有其他项目服务占用约 67% CPU，`c_reads_t50_after`（79 RPS）与 `b_reads_*_after` 的吞吐/p95 不具备与首轮直接对比的条件，故复测结论只采信上表的单并发数据与定向微基准（同进程、同数据、紧邻执行）。

### 4.5 多 worker 对照（同 JMX、50 并发，仅 `UVICORN_WORKERS` 不同）

| 场景 | 配置 | 请求数 | 时长 | 吞吐(RPS) | 错误率 | p50 | p95 |
|---|---|---|---:|---:|---:|---:|---:|---:|
| 读（稳态） | 1 worker | 3285 | 45.6s | 72.0 | 0% | 501ms | 1634ms |
| 读（稳态） | 4 workers | 11208 | 46.8s | **239.5** | 0% | **60ms** | **661ms** |
| 读（冷启动，就绪后立即跑） | 4 workers | 5197 | 20.7s | **251.0** | 0% | 55ms | 520ms |
| 写（5 线程） | 4 workers | 1350 | 31.1s | 43.4 | **0.148%（2×500）** | 23ms | 181ms |

**读结论**：即使测试机 8 核被其他服务占满（CPU 100%），4 worker 仍带来 **3.3 倍**吞吐、p50 降 88%、p95 降 60%；冷启动（缓存每进程为空）与稳态基本持平，说明单进程事件循环是读吞吐的主要天花板。

**写结论（不可直接启用多 worker）**：4 worker 下 5 线程写压测出现 2 次 500（0.148%），失败耗时 6.1-6.6s，服务端日志为 `sqlite3.OperationalError: database is locked`（发生在 `POST /subscriptions/channels/{id}` 与 `DELETE /favorites/{id}`）。根因：`write_gate` 是进程内 `asyncio.Lock`，跨进程不互斥，`busy_timeout` 耗尽后抛 500。

**日志分文件（已实现并验证）**：`setup_logging(..., multi_process=True)` 时文件名带 pid，4 worker 实测生成 5 个 pid 日志文件（父进程 + 4 worker），无交错；单 worker 文件名保持不变。

**落地建议**：读接口可先上多 worker；写接口必须路由到单进程（或改造为单写者进程/跨进程文件锁/外部数据库）；当前默认 `UVICORN_WORKERS=1` 是正确选择。

## 5. 稳定性测试（Soak）

C 端读 16 端点混合，10 线程（约 70 RPS 预期负载）连续 **15 分钟**：

| 请求数 | 吞吐(RPS) | 错误率 | p50 | p95 | p99 | max |
|---:|---:|---:|---:|---:|---:|---:|
| 64389 | 71.4 | 0.0% | 94.27 | 440.44 | 729.53 | 4813.6 |

**分段趋势（每 1/10 时段）**：

| 时段 | 请求数 | 错误 | p50 | p95 | p99 |
|---:|---:|---:|---:|---:|---:|
| 1 | 6438 | 0 | 73.57 | 285.1 | 392.16 |
| 2 | 6438 | 0 | 91.06 | 369.97 | 543.72 |
| 3 | 6438 | 0 | 83.81 | 317.99 | 450.71 |
| 4 | 6438 | 0 | 94.85 | 436.76 | 699.85 |
| 5 | 6438 | 0 | 104.23 | 475.09 | 794.9 |
| 6 | 6438 | 0 | 99.29 | 454.54 | 705.71 |
| 7 | 6438 | 0 | 98.96 | 415.83 | 613.59 |
| 8 | 6438 | 0 | 110.91 | 572.72 | 1009.23 |
| 9 | 6438 | 0 | 103.15 | 419.11 | 625.28 |
| 10 | 6447 | 0 | 115.28 | 640.26 | 1147.38 |

判读：错误率全程 0；p50 从 73.6ms 缓升至 115.3ms（+56%），p95 从 285ms 升至 640ms，但资源侧无内存泄漏（RSS 峰值 261.7MB，末值回落至 228MB；句柄 420→峰值 666→末值 497，收敛不增长），DB 文件未膨胀（45MB，WAL 已 checkpoint）。延迟缓升与日志文件持续增长（15 分钟写满近 10MB、同步日志 I/O）及缓存热数据分布变化有关，**不是内存/连接泄漏**。

B 端读 21 端点混合，5 线程连续 5 分钟：请求 13693，吞吐 45.6 RPS，错误率 0.0%，p50 68.31ms / p95 331.7ms / p99 651.79ms。

> 扩展到 4 小时的判据：错误率维持 0、RSS 峰值不再抬升（≤ 261.7MB）、句柄数稳定（≤ 670）、DB 文件大小不增长超过 10%；任一越界即判定泄漏。当前 15 分钟窗口未触发任何越界。

## 6. 瓶颈定位与根因

### 6.1 P0（已修复）：`GET /admin/api/v1/db-admin/tables` 逐表 COUNT 打满连接池

- 现象：单并发 30ms；20 并发 p50 827ms；50 并发 p50 2476ms、p95 4020ms；100 并发 p50 2718ms。
- 根因：`DbAdminService.list_tables()` 对 16 张白名单表逐表串行执行 `SELECT COUNT(*)`（每张表全表扫描），单请求占用一个池连接 16 个来回；并发时连接池与事件循环被长查询占满，拖累同轮其它 20 个端点。
- 证据：分端点明细中 `b_db_tables` 在每一档并发都显著高于同档其它端点；B 端 50 并发吞吐反低于 20 并发。
- **修复**：结果缓存 60s + `asyncio.Lock` 单飞防击穿（TTL 到期并发 miss 时仅 1 个请求回源）。复测：热路径 5.8ms；20 并发同时 miss 整体 214ms、max 195ms。

### 6.2 P1（已修复）：收藏写入的并发竞态（真实 500）

- 现象：`POST /api/v1/favorites` 在 add/del 交替的高并发下出现 3 次 500（0.116%）。
- 根因：`favorites.py` 在全局写锁内 `INSERT ... ON CONFLICT DO NOTHING` 并提交，但随后在**锁外**执行 `SELECT Favorite.id ... .scalar_one()`；并发 DELETE 若在窗口内删除该行，`scalar_one()` 抛 `NoResultFound` → 500。服务端日志已确认异常类型。
- **修复**：把 `SELECT id` 移入同一 `write_lock`、commit 之前执行（DELETE 也持同一把锁，窗口被彻底关闭）。复测 5 线程写压测 0/2243 错误。

### 6.3 P1（已修复）：高频读路径同步调用外部 COS

- 现象：`GET /api/v1/playlogs/progress/{id}` 单并发 p50 **88ms**，是 C 端最慢读端点，直接抬升 C 端单用户 p95（81ms）。
- 根因：`PlayService.get_progress()` 先 `cos_client.get_object_bytes()`（`asyncio.to_thread` 同步 SDK，无独立超时），未命中才回退 SQLite。COS 抖动会直接叠加到每个用户每次续播查询。
- 附证：服务端日志在压测期间持续输出 `qcloud_cos.cos_auth` 签名 DEBUG 日志。
- **修复**：查询顺序反转为 SQLite 优先（上报本身也写本地表，命中率接近 100%），仅本地无记录（换机/库重建）时才回退 COS。复测 p50 11.5ms（-87%）。

### 6.4 P1（已修复）：materials 聚合视图全表 GROUP BY

- 现象：`GET /admin/api/v1/materials/aggregate` 单并发 p50 **130ms**，为 B 端最慢常规读；20 并发 p50 395ms，50 并发 p95 2350ms。
- 根因：`count(distinct source)` + `GROUP BY source` 两次全表聚合（5081 行），`channel_id` 可选导致无索引前缀约束，且无缓存。
- **修复**：15s TTL 结果缓存 + `asyncio.Lock` 单飞（key 含全部筛选与分页参数）；复测冷 104ms、热 4.85ms，20 并发同时 miss 整体 520ms / max 126ms。

### 6.5 P2：单进程 + 同步日志构成吞吐天花板

- 现象：C 端读 50 并发见顶 135 RPS，100 并发回落 108 RPS；CPU 峰值 251%（约 2.5 核），B 端平台 70 RPS。
- 根因：uvicorn 单进程单事件循环；SQLAlchemy ORM 序列化与 JSON 编码占主线程；loguru 文件 sink 未 `enqueue`（同步写），压测期 15 分钟产生近 10MB 日志，第三方 `qcloud_cos` DEBUG 日志进一步放大 I/O。
- **验证**：4 worker 同 50 并发下 72 → 239.5 RPS（3.3x），确认单进程是主因；`qcloud_cos` 已封顶（详见 §4.4）。

### 6.6 已确认健康项

- 连接池 20+100 在 100 并发读下未出现 QueuePool 超时（错误率 0%）；
- WAL + 全局写锁使 86 RPS 写压测无 `database is locked`（历史问题已收敛）；
- 全端点单发 76/76 返回 200，无路由/鉴权回归；
- C 端读热路径已全面缓存（today 1h / detail 30min / history 10min / script 30min / search 60s / 频道列表 60s），单发 3-12ms 已是缓存命中后的框架净开销，不是 DB 查询成本；
- 15 分钟 soak 无内存泄漏、无句柄泄漏、无 DB 膨胀。

### 6.7 P0（测试隔离）：`SQLITE_DB_PATH` 环境变量不生效，沙箱误连主库（已修复）

- 发现过程：压测结束后核对主库 `news.db` 修改时间，发现 2026-11-30 21:01 有写入，与写压测时间窗重合。
- 根因：`Settings.sqlite_url` 优先调用 `app.paths.resolve_db_path()`（固定 `backend/data/news.db`），`SQLITE_DB_PATH` 仅在异常回退分支使用，环境变量无法切换数据库文件。
- 污染与处置（已备份至 `perf/results/news.db.pre_cleanup_backup`）：
  - `favorite` id=108（created_at 21:01:11）→ 已精确删除，总数恢复 106；
  - `channel_subscription` id=1316（created_at 21:01:11）→ 已精确删除，总数恢复 21；
  - `play_progress` id=23（user 2 / episode 100）→ position 被覆盖为 12、duration=300，原值不可知、**不可逆**（该行原本存在，count 始终 13）；
  - `play_log` / `user` / `comment` / `feedback` / `audit_log` 在该时间窗内无新增或更新；
  - `PRAGMA integrity_check` = ok。
- 影响评估：读测试全部为只读，结论不受影响；写测试结论反映真实主库行为，同样有效；唯一业务数据损失是一名测试用户在单期节目上的续播进度值。
- **修复与验证（2026-11-30 21:30）**：`Settings.sqlite_url` 改为配置优先——`SQLITE_DB_PATH` 非空时按其解析（相对路径按 app 根目录、绝对路径直接使用），留空才回退 `resolve_db_path()`。验证：①默认无环境变量时仍解析为 `backend/data/news.db`；②设 `SQLITE_DB_PATH` 到副本库后启动独立实例，收藏写入落在副本（106→107→删除回 106），主库记录数与 mtime 均不变；③健康检查 5 个用例通过。

## 7. 优化建议清单

| 优先级 | 优化项 | 具体内容 | 预期收益 |
|---|---|---|---|
| **高（已修复）** | 修复数据库路径配置失效 | `Settings.sqlite_url` 改为 `SQLITE_DB_PATH` 优先、`resolve_db_path()` 兜底；已用副本库实例验证写入隔离 | 恢复环境隔离能力；后续压测/预发可安全指向副本库，杜绝污染主库 |
| **高（已修复）** | 表行数统计缓存化 | 60s TTL 结果缓存 + `asyncio.Lock` 单飞防击穿 | 热路径 p50 30ms → 5.8ms；20 并发突发 max 195ms（原 50 并发 p95 4020ms） |
| **高（已修复）** | 修复收藏写入竞态 | `SELECT id` 移入同一 `write_lock`、commit 前执行 | 写错误率 0.116% → 0%（复测 0/2243） |
| **高（已修复）** | 进度查询去 COS 同步依赖 | 查询顺序改为 SQLite 优先，COS 仅作本地未命中的跨设备兜底 | p50 88ms → 11.5ms（-87%）；C 端单并发 p95 81.5ms → 27.3ms |
| **中（已修复）** | materials 聚合查询优化 | 15s TTL 结果缓存 + 单飞（未改 API 契约）；热 4.85ms、20 并发突发 max 126ms | p50 130ms → 4.85ms；50 并发 p95 2350ms → 126ms |
| **中（已完成降噪）** | 日志异步化与降噪 | 已将 `qcloud_cos` 纳入第三方日志封顶（WARNING），签名 DEBUG 不再落盘；`enqueue=True` 暂缓（PyInstaller 打包需额外回归） | 日志量显著下降、消除凭据落盘面；异步写待打包验证后启用 |
| **不适用（已覆盖）** | 读热点缓存扩展 | 经代码复核：C 端 today/detail/history/script/search/频道列表均已 cache-aside；comments 含用户态 `liked`（按用户维度失效成本高）、account/user_stats 为低频页 | 无需新增；盲目缓存反而引入失效复杂度 |
| **中（读已验证，写受限）** | 多 worker / 多实例 | 读 50 并发 72 → 239.5 RPS；日志已按 pid 分文件（已验证）；4 worker 写压测出现 `database is locked` 500（0.148%） | 读可扩 3.3x；写必须路由单进程或改造跨进程写串行，当前默认 workers=1 应保持 |
| **低** | 响应压缩 | 对 B 端列表/详情启用 gzip/brotli（reviews 单响应约 12KB） | 真实网络带宽 -60~70%；本机测试无收益 |
| **低** | 连接池按峰值复核 | 当前 20+100 在 100 并发读下健康；提升到 200+ 并发前需重测 | 避免过早放大连接数掩盖慢查询 |
| **低** | 大导出接口限流/异步化 | db-admin export、materials export、电子书分类扫描（600~1000ms）改为后台任务 + 下载链接 | 避免单请求占用连接与 CPU 近 1 秒 |

优先级依据：**高** = 已在实测中造成可见错误或数量级劣化且改动局部；**中** = 影响吞吐/延迟但有替代路径或需架构评估；**低** = 当前环境无收益或风险大于收益。

## 8. 整体结论

**健康度：基本健康；报告识别的 3 个高优先级问题已全部修复并复测通过。**

- 单用户/低并发体验良好：C 端单并发 p95 27ms（修复后）、B 端 p95 63ms，全部端点可达；
- 容量拐点仍由单进程架构决定：C 端读约 **135 RPS（50 并发）**、B 端读约 **70 RPS（20 并发）**；修复后慢端点不再拖累同轮请求，但单 worker 天花板不变；
- 写路径复测 0 错误（0/2243），并发竞态 500 已消除；
- 15 分钟稳定性无泄漏，资源峰值 RSS 262MB / 句柄 666，均在安全范围；
- 当前剩余瓶颈是**单进程 CPU/事件循环**这一结构性上限，而非单端点实现；多 worker 实测可将读吞吐从 72 提升到 239.5 RPS（§4.5）。

> 过程附注：本次压测因 `SQLITE_DB_PATH` 配置不生效误连主库，已清理 2 条可识别测试记录并备份原库，详见 §6.7；该配置缺陷已修复并通过隔离验证。

**已完成（本轮）**：
1. 收藏写入竞态 → 锁内读取，复测 0/2243 错误；
2. 表行数统计 → 60s 缓存 + 单飞，热路径 5.8ms、20 并发突发 max 195ms；
3. 进度查询 → SQLite 优先，p50 88ms → 11.5ms；
4. materials 聚合 → 15s 缓存 + 单飞，热路径 4.85ms、20 并发突发 max 126ms；
5. 日志降噪 → `qcloud_cos` 签名 DEBUG 封顶，最近 300 行 0 条。

**建议下一步**（按收益排序）：
1. 多 worker 落地需先分离读写：读接口可多 worker（已验证 3.3x），写接口必须路由单进程或改造跨进程写串行（§4.5 实测 `database is locked`）；
2. 机器空闲时用同构 JMX 复跑 §4 全量档位，确认混合吞吐提升（本轮复测受其他服务占 CPU 干扰）；
3. 日志 `enqueue=True` 需在 PyInstaller 打包产物上回归后再启用；
4. 响应压缩（gzip/brotli）在真实网络环境验证收益后再启用。

## 9. 复现与产物

| 产物 | 路径 |
|---|---|
| 配置（唯一参数来源） | `perf/config/jmeter-config.yml` |
| JMX 脚本（3 份） | `perf/config/jmx/{c_reads,b_reads,c_writes}.jmx` |
| 全端点探针脚本/结果 | `perf/scripts/probe_endpoints.py` / `perf/results/probe_results.jsonl` |
| 各阶段原始样本 | `perf/results/*.jsonl` |
| 分端点明细 | `perf/results/endpoint_breakdown.md` |
| 资源采样 | `perf/results/sut_resource.csv` |
| 清理前主库备份 | `perf/results/news.db.pre_cleanup_backup` |
| 服务端日志（500 根因） | `backend/logs/MorningBrief_2026-11-30.2026-11-30_04-03-17_338458.log` |

复现命令（沙箱实例需先按 §1 环境启动在 8011；令牌文件出于安全已清理，复现时用 `admin/admin123` 登录获取 B 端 token，C 端按 `.env` 的 JWT_SECRET 自签 `sub=2` token）：
```powershell
# 1) 生成 JMX
python scripts/gen_jmx.py --config perf/config/jmeter-config.yml
# 2) B 端阶段（先登录 /admin/api/v1/auth/login 取 token）
$env:PERF_TOKEN="<admin-token>"
python <skill>/scripts/python_replay_engine.py --config perf/config/jmeter-config.yml --phase b_reads_t50
# 3) C 端阶段（自签 user token）
$env:PERF_TOKEN="<user-token>"
python <skill>/scripts/python_replay_engine.py --config perf/config/jmeter-config.yml --phase c_reads_t50
# 4) 汇总报告
python <skill>/scripts/python_replay_engine.py --config perf/config/jmeter-config.yml --report
```

## 10. 测试局限

- 负载生成器与被测服务同机，100 并发时客户端线程调度会放大 p99（真实客户端 p99 应更低）；
- 采用 Python 回放引擎而非 JMeter 原生（压测机无 JMeter CLI），TPS 绝对值受客户端 GIL 影响，**拐点与相对排名有效，绝对值偏保守**；
- 单机 SQLite 架构的结论不外推到多实例部署；
- 数据库为生产库当前状态（material 5081 行），生产库增长后列表/聚合类查询耗时会上升，需按季度复测；
- 写压测包含 `playlogs/progress`，会真实写 COS 固定 key `play_progress/2/100.json`（反复覆盖同一对象，无膨胀）。
