# 全端点单发基准探针汇总

- 端点总数：243
- 已实测：76；未发送：167
- 响应码分布：{"200": 76}
- 实测耗时中位：14.38 ms
- 最慢端点 TOP15：

| 方法 | 路径 | 码 | 耗时(ms) |
|---|---|---|---:|
| GET | /admin/api/v1/db-admin/tables/{table}/export | 200 | 1033.06 |
| GET | /admin/api/v1/materials/export | 200 | 676.91 |
| GET | /admin/api/v1/cos/objects | 200 | 632.84 |
| GET | /admin/api/v1/ebooks/categories | 200 | 612.72 |

## 未发送端点清单

| 方法 | 路径 | 原因 |
|---|---|---|
| POST | /admin/api/v1/about/upgrade | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ads/materials | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /admin/api/v1/ads/materials/{material_id} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ads/placements | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /admin/api/v1/ads/placements/{placement_id} | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/ads/placements/{placement_id} | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/ads/schedule | 必填 query 参数无默认值，未构造请求 |
| POST | /admin/api/v1/ai/budget/reset | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/ai/chat | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/ai/config | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ai/download-tts-models | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ai/models | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/ai/presets | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/ai/preview-tts | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ai/reset-config | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/ai/selected-model | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ai/test-image | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ai/test-llm | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ai/test-tts | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /admin/api/v1/ai/voices/sync | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ai/voices/sync | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/assistant/execute | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/assistant/plan | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/audit-logs | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/audit-logs/categories | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/auth/change-password | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/auth/login | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/auth/logout | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/auth/users | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /admin/api/v1/auth/users/{admin_id} | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/auth/users/{admin_id} | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/auto-review/config | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/auto-review/retry/{stat_id} | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/backups | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/backups | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/backups/cleanup | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/backups/restore | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/channels | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/channels/bgm/upload | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /admin/api/v1/channels/bgm/{path} | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/channels/cover-presets | 危险/长任务端点，未发送请求（报告中单列） |
| DELETE | /admin/api/v1/channels/{channel_id} | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/channels/{channel_id} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/items | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /admin/api/v1/channels/{channel_id}/book-pool/items/{item_id} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/items/{item_id}/move | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/channels/{channel_id}/book-pool/order | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/pick-preview | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/channels/{channel_id}/book-pool/progress/reset | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/channels/{channel_id}/delete-preview | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/channels/{channel_id}/generate-prompts | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/channels/{channel_id}/icon | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/channels/{channel_id}/icon/ai-generate | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/channels/{channel_id}/recommend-bgm | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/channels/{channel_id}/recommend-sources | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/channels/{channel_id}/script-mode | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/channels/{channel_id}/script-mode/schedule | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/cos/config | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/cos/download | 必填 query 参数无默认值，未构造请求 |
| GET | /admin/api/v1/cos/exists | 必填 query 参数无默认值，未构造请求 |
| DELETE | /admin/api/v1/cos/folder | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/cos/folder | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/cos/metadata | 必填 query 参数无默认值，未构造请求 |
| POST | /admin/api/v1/cos/move | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/cos/move-preview | 必填 query 参数无默认值，未构造请求 |
| DELETE | /admin/api/v1/cos/object | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/cos/reset-config | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/cos/restore | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/cos/restore-preview | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/cos/test-connection | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/cos/upload | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/db-admin/audit-log | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/db-admin/tables/{table}/cascade-preview | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/db-admin/tables/{table}/import | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/db-admin/tables/{table}/import/preview | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/db-admin/tables/{table}/rows | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/db-admin/tables/{table}/rows/batch-delete | 危险/长任务端点，未发送请求（报告中单列） |
| DELETE | /admin/api/v1/db-admin/tables/{table}/rows/{pk_value} | 无必填请求体，空 body 会执行业务，未发送 |
| PATCH | /admin/api/v1/db-admin/tables/{table}/rows/{pk_value} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ebooks/draft-material | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/ebooks/index/rebuild | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/ebooks/search | 必填 query 参数无默认值，未构造请求 |
| GET | /admin/api/v1/events/stream | SSE 长连接，不纳入性能测试 |
| PUT | /admin/api/v1/feedbacks/{feedback_id}/status | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/m/device/register | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/m/emergency/audit | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/m/emergency/resume | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/m/emergency/stop | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/m/inbox/mark-read | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/m/maintenance-status | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/m/push/register | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/maintenance/cache | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/maintenance/database | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/maintenance/logs | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/maintenance/status | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/maintenance/tasks/{task_id} | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/maintenance/workflow-chain | 危险/长任务端点，未发送请求（报告中单列） |
| DELETE | /admin/api/v1/materials | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/materials | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/materials/batch-delete | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/materials/import-cos | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/materials/import-url | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/materials/share | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/materials/upload | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /admin/api/v1/materials/{material_id} | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/materials/{material_id} | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/notification/config | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/notification/logs/{log_id}/resend | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/notification/templates/{template_id} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/notification/templates/{template_id}/preview | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/notification/test | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/queue/config | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/queue/tasks/batch-delete | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/queue/tasks/{workflow_id}/cancel | 危险/长任务端点，未发送请求（报告中单列） |
| PUT | /admin/api/v1/queue/tasks/{workflow_id}/priority | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/queue/tasks/{workflow_id}/retry | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/reviews/batch-action | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/reviews/{review_id}/action | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/scripts | 必填 query 参数无默认值，未构造请求 |
| DELETE | /admin/api/v1/scripts/{script_id} | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /admin/api/v1/scripts/{script_id}/segments | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/stats/overview | 必填 query 参数无默认值，未构造请求 |
| GET | /admin/api/v1/stats/trend | 必填 query 参数无默认值，未构造请求 |
| POST | /admin/api/v1/system/ffmpeg-install | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/tunnel/cloudflare/create | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/tunnel/cloudflare/login | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/tunnel/cloudflare/route-dns | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/tunnel/config | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/tunnel/start | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/tunnel/stop | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /admin/api/v1/users/{user_id}/toggle-status | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /admin/api/v1/workflows | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/workflows/batch-delete | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/workflows/batch-delete/preview | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/workflows/today | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/workflows/trigger | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/workflows/trigger-all | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/workflows/{workflow_id} | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/workflows/{workflow_id}/audio | 危险/长任务端点，未发送请求（报告中单列） |
| DELETE | /admin/api/v1/workflows/{workflow_id}/audio/episode | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/workflows/{workflow_id}/audio/episode | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/workflows/{workflow_id}/audio/proxy | 危险/长任务端点，未发送请求（报告中单列） |
| DELETE | /admin/api/v1/workflows/{workflow_id}/audio/tts/{filename} | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /admin/api/v1/workflows/{workflow_id}/audio/tts/{filename} | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /admin/api/v1/workflows/{workflow_id}/retry | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /api/internal/workflow/trigger | 危险/长任务端点，未发送请求（报告中单列） |
| GET | /api/internal/workflow/{workflow_id} | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /api/internal/workflow/{workflow_id}/publish | 危险/长任务端点，未发送请求（报告中单列） |
| DELETE | /api/v1/account/data | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/auth/login | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/auth/logout | 危险/长任务端点，未发送请求（报告中单列） |
| POST | /api/v1/client/report | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /api/v1/comments | 必填 query 参数无默认值，未构造请求 |
| POST | /api/v1/comments | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /api/v1/comments/{comment_id}/like | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/comments/{comment_id}/like | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/cos/presign-upload | 无必填请求体，空 body 会执行业务，未发送 |
| GET | /api/v1/episodes/search | 必填 query 参数无默认值，未构造请求 |
| POST | /api/v1/favorites | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /api/v1/favorites/{episode_id} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/feedbacks | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/playlogs/progress | 无必填请求体，空 body 会执行业务，未发送 |
| DELETE | /api/v1/subscriptions/channels/{channel_id} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/subscriptions/channels/{channel_id} | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/subscriptions/message | 无必填请求体，空 body 会执行业务，未发送 |
| POST | /api/v1/users/avatar | 无必填请求体，空 body 会执行业务，未发送 |
| PUT | /api/v1/users/profile | 无必填请求体，空 body 会执行业务，未发送 |
