# 性能回归压测报告

> 生成时间：2026-11-30 21:23:41 ｜ 模式：python_replay

## 1. 总览

| 阶段 | 请求数 | 断言错误数 | 错误率 | 真实缺陷(按规则) | p50 | p90 | p95 | p99 |
|------|------:|----------:|------:|----------------:|----:|----:|----:|----:|
| b_reads_t1 | 1312 | 0 | 0.0% | 0 (0.0%) | 14.08 | 35.54 | 63.18 | 157.02 |
| b_reads_t5 | 1771 | 0 | 0.0% | 0 (0.0%) | 57.77 | 169.54 | 214.63 | 362.35 |
| b_reads_t20 | 3236 | 0 | 0.0% | 0 (0.0%) | 227.34 | 445.27 | 585.29 | 938.49 |
| b_reads_t50 | 2527 | 0 | 0.0% | 0 (0.0%) | 648.75 | 1527.87 | 2026.35 | 3105.0 |
| b_reads_t100 | 2976 | 0 | 0.0% | 0 (0.0%) | 1270.02 | 1897.95 | 2231.54 | 2922.99 |
| c_reads_t1 | 1842 | 0 | 0.0% | 0 (0.0%) | 9.22 | 27.02 | 81.48 | 104.22 |
| c_reads_t5 | 2182 | 0 | 0.0% | 0 (0.0%) | 28.17 | 168.21 | 240.88 | 468.82 |
| c_reads_t20 | 4410 | 0 | 0.0% | 0 (0.0%) | 149.58 | 377.01 | 549.03 | 806.73 |
| c_reads_t50 | 6106 | 0 | 0.0% | 0 (0.0%) | 305.36 | 548.46 | 719.12 | 1036.6 |
| c_reads_t100 | 5057 | 0 | 0.0% | 0 (0.0%) | 781.02 | 1135.93 | 1321.99 | 1722.61 |
| c_writes_t5 | 2580 | 3 | 0.116% | 3 (0.116%) | 43.82 | 112.84 | 130.16 | 174.72 |
| soak_c_t10 | 64389 | 0 | 0.0% | 0 (0.0%) | 94.27 | 324.18 | 440.44 | 729.53 |
| soak_b_t5 | 13693 | 0 | 0.0% | 0 (0.0%) | 68.31 | 230.51 | 331.7 | 651.79 |

## 3. 全端点错误率 / P95

| 端点 | 方法 | path | 请求数 | 错误率 | 缺陷率 | P95(ms) |
|------|------|------|------:|------:|------:|------:|
| b_audit_logs | GET | /admin/api/v1/audit-logs | 1141 | 0.0% | 0.0% | 1265.83 |
| b_auto_review_history | GET | /admin/api/v1/auto-review/history | 1145 | 0.0% | 0.0% | 1312.91 |
| b_book_pool | GET | /admin/api/v1/channels/13/book-pool | 1253 | 0.0% | 0.0% | 1418.52 |
| b_channels | GET | /admin/api/v1/channels | 1264 | 0.0% | 0.0% | 924.7 |
| b_db_tables | GET | /admin/api/v1/db-admin/tables | 1171 | 0.0% | 0.0% | 2935.02 |
| b_feedbacks | GET | /admin/api/v1/feedbacks | 1151 | 0.0% | 0.0% | 1222.47 |
| b_m_dashboard | GET | /admin/api/v1/m/dashboard-summary | 1145 | 0.0% | 0.0% | 1345.52 |
| b_material_aggregate | GET | /admin/api/v1/materials/aggregate | 1286 | 0.0% | 0.0% | 1677.07 |
| b_material_detail | GET | /admin/api/v1/materials/5081 | 1301 | 0.0% | 0.0% | 1241.3 |
| b_materials | GET | /admin/api/v1/materials | 1311 | 0.0% | 0.0% | 1376.1 |
| b_queue_tasks | GET | /admin/api/v1/queue/tasks | 1235 | 0.0% | 0.0% | 1384.29 |
| b_review_detail | GET | /admin/api/v1/reviews/112 | 1318 | 0.0% | 0.0% | 1892.63 |
| b_reviews | GET | /admin/api/v1/reviews | 1321 | 0.0% | 0.0% | 1708.46 |
| b_script_detail | GET | /admin/api/v1/scripts/131 | 1143 | 0.0% | 0.0% | 1118.6 |
| b_stats_channel_health | GET | /admin/api/v1/stats/channel-health | 1180 | 0.0% | 0.0% | 1458.93 |
| b_stats_overview | GET | /admin/api/v1/stats/overview | 1188 | 0.0% | 0.0% | 1094.04 |
| b_stats_trend | GET | /admin/api/v1/stats/trend | 1183 | 0.0% | 0.0% | 1130.63 |
| b_users | GET | /admin/api/v1/users | 1156 | 0.0% | 0.0% | 1154.49 |
| b_workflow_detail | GET | /admin/api/v1/workflows/wf-20261124-0014 | 1196 | 0.0% | 0.0% | 1320.57 |
| b_workflow_today | GET | /admin/api/v1/workflows/today | 1207 | 0.0% | 0.0% | 1179.11 |
| b_workflows | GET | /admin/api/v1/workflows | 1220 | 0.0% | 0.0% | 1687.22 |
| c_account_data |  |  | 5165 | 0.0% | 0.0% | 1304.68 |
| c_channels |  |  | 5302 | 0.0% | 0.0% | 537.85 |
| c_comments |  |  | 5136 | 0.0% | 0.0% | 755.03 |
| c_course_progress |  |  | 5215 | 0.0% | 0.0% | 866.3 |
| c_episode_detail |  |  | 5288 | 0.0% | 0.0% | 565.36 |
| c_episode_script |  |  | 5282 | 0.0% | 0.0% | 583.51 |
| c_episodes_history |  |  | 5278 | 0.0% | 0.0% | 599.5 |
| c_episodes_today |  |  | 5294 | 0.0% | 0.0% | 724.2 |
| c_favorite_check |  |  | 5269 | 0.0% | 0.0% | 773.52 |
| c_favorites |  |  | 5273 | 0.0% | 0.0% | 605.89 |
| c_health |  |  | 5312 | 0.0% | 0.0% | 698.04 |
| c_playlogs_recent |  |  | 5255 | 0.0% | 0.0% | 614.74 |
| c_progress |  |  | 5251 | 0.0% | 0.0% | 970.05 |
| c_sub_templates |  |  | 5234 | 0.0% | 0.0% | 599.48 |
| c_subscriptions |  |  | 5243 | 0.0% | 0.0% | 808.81 |
| c_user_stats |  |  | 5189 | 0.0% | 0.0% | 915.8 |
| w_client_report |  |  | 428 | 0.0% | 0.0% | 17.92 |
| w_fav_add |  |  | 431 | 0.696% | 0.696% | 114.21 |
| w_fav_del |  |  | 430 | 0.0% | 0.0% | 71.47 |
| w_progress |  |  | 432 | 0.0% | 0.0% | 168.94 |
| w_sub_add |  |  | 430 | 0.0% | 0.0% | 86.77 |
| w_sub_del |  |  | 429 | 0.0% | 0.0% | 70.01 |

