# MorningBrief 二期未验证任务复核（2026-12-18）

> 范围：MTask 项目「MorningBrief二期」（`3c5b7f96-7ac3-46ec-b4db-9a5908bde9d3`）当前清单 23 条 = 7 条 `todo` + 16 条 `done + verified=false`。
> 口径：只把本轮真实执行、可复现的证据写进结论；其余条目沿用 2026-12-17 / 12-16 复核结论，不重复造证据、不伪标 `verified`。
> 上轮报告：`docs/reviews/MorningBrief二期-未验证任务复核-20261217.md`。基线：`HEAD 250e19d`。本轮聚焦 `T06375`（应用内更新与崩溃收集）的「崩溃脱敏无敏感样本运行时断言」缺口。

## 一、本轮发现与修复（T06375 / REQ-026 脱敏）

### 1. 发现：脱敏实现与隐私政策口径不一致

- `apps/android/app/src/main/assets/legal/privacy_policy.md` 第三节第 4 条承诺：崩溃日志「对 token、openid、URL、文件名做脱敏」。
- 修复前 `CrashStore.sanitize` 只覆盖：`/data|/storage|/sdcard` 路径、邮箱、`token|authorization|bearer`、32+ 位十六进制、11 位手机号；**URL、openid、文件名未脱敏**。
- 触发场景：`UnknownHostException` / HTTP 异常消息里带完整 URL（含查询参数 token、openid）；`openid=oX…`（28 位非十六进制）既不匹配 32+ hex 也不匹配 token 正则；崩溃栈里的 `xxx.apk / xxx.json / xxx.db / xxx.log` 等文件名会原样落盘。

### 2. 修复（绝对路径 + 改动点）

- `D:\Code\MorningBrief\apps\android\app\src\main\kotlin\com\morningbrief\app\CrashStore.kt`
  - `sanitize` 改为固定顺序的 8 条命名正则：URL → 路径 → 邮箱 → token → openid → 32+ hex → 11 位手机号 → 文件名；先处理包含子结构的长串（URL 可能同时带 token/openid/路径），避免局部替换后残留上下文。
  - 新增 `URL_REGEX`（`https?://…` → `<url>`）、`OPENID_REGEX`（`openid=…` → `openid=<redacted>`）、`FILE_REGEX`（`apk|aab|json|db|log|txt|mp3|m4a|wav|png|jpg|jpeg|webp|xml|jks|properties` → `<file>`）；原路径/邮箱/token/hex/手机号规则保持不变。
- `D:\Code\MorningBrief\apps\android\app\src\main\kotlin\com\morningbrief\app\CrashLogScreen.kt`
  - 页面说明文案同步为「已脱敏 URL、本机路径、文件名、邮箱、Token、openid 与长设备标识。」。

### 3. 新增运行时断言（instrumented test）

- 新文件：`D:\Code\MorningBrief\apps\android\app\src\androidTest\kotlin\com\morningbrief\app\CrashStoreRedactionTest.kt`
  - 敏感样本：`/data/user/0/com.morningbrief.app/cache/updates/MorningBrief-update.apk`、`/storage/emulated/0/Android/data/com.morningbrief.app/files/feed.json`、`/sdcard/Download/morningbrief.log`、`zhangsan@example.com`、JWT 形态 token、`openid=oX9k2Lm4Np6Qr8St0Uv2Wx4Yz6Ab`、64 位证书十六进制、`13800138000`、带 `token=&openid=` 查询参数的 HTTPS URL、`feed_index.json`、`morningbrief.db`。
  - `sanitizeRedactsSensitiveSamplesAtRuntime`：逐项断言脱敏结果不含任何原始敏感值、8 类占位符（`<url> <path> <email> token=<redacted> openid=<redacted> <redacted> <phone> <file>`）全部出现，且异常类名等非敏感结构保留。
  - `recordThrowablePersistsOnlyRedactedStack`：经 `CrashStore.record(Throwable)`（真实 `Log.getStackTraceString` 栈）落盘后，`recent()` 与 `SharedPreferences("crash_store")` 的 JSON 文本均不含敏感样本。
  - `keepsAtMostThreeStacksNewestFirstAndTruncates`：连写 4 条只留最新 3 条（新→旧 `crash-3/2/1`）、每条 ≤ 4000 字符、`clear()` 后为空。
  - 用例在 `@Before/@After` 清空 `crash_store`，不污染设备上的崩溃记录。

## 二、本轮实测证据

| # | 动作 | 结果 |
|---|---|---|
| 1 | `gradlew :app:compileDebugAndroidTestKotlin --offline`（JDK17 `zulu17.52.17-ca-jdk17.0.12-win_x64`，`ANDROID_HOME=F:\Program Files\Android\sdk`） | 编译通过（退出码 0） |
| 2 | AVD `mb_clean_34`（Android 14 / SDK 34，无窗口 `-no-window -no-audio -no-snapshot-save -no-boot-anim -gpu swiftshader_indirect`）运行 `gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.morningbrief.app.CrashStoreRedactionTest --offline` | `BUILD SUCCESSFUL in 2m 45s`；结果 XML：`tests=3 failures=0 errors=0 time=3.379`；三条用例全部 PASS：`sanitizeRedactsSensitiveSamplesAtRuntime` (0.049s)、`recordThrowablePersistsOnlyRedactedStack` (0.032s)、`keepsAtMostThreeStacksNewestFirstAndTruncates` (0.303s) |
| 3 | `gradlew :app:testDebugUnitTest --offline` | 退出码 0；5 个测试类共 14 条单测，`failures=0` |
| 4 | 模拟器收尾 | `adb emu kill` → `OK: killing emulator, bye bye`；`adb devices` 已无残留设备 |

测试结果落盘位置：`apps/android/app/build/outputs/androidTest-results/connected/debug/TEST-mb_clean_34(AVD) - 14-_app-….xml`（构建产物目录，按 `.gitignore` 不入库）。

## 三、T06375 状态判定

- 本轮闭环：REQ-026 的「脱敏处理」缺口——脱敏口径对齐隐私政策（URL/openid/文件名补齐），并取得含敏感样本的运行时断言 PASS（`sanitize`、`record(Throwable)` 落盘、3 份上限/截断/清除三组断言）。
- 仍阻断（沿用 12-16 报告）：`FeedbackScreen` 的反馈附件上传（REQ-026 P1）未实现；生产 OTA 清单仍指向 `261214001` 之前版本（COS 写权限 403，无法切换）。
- 结论：**T06375 保持 `done + verified=false`**；本轮把新增证据追加回写 `handle_result`。

## 四、其余 22 条任务

本轮无新增证据，全部沿用 2026-12-16 报告第二节缺口表与 2026-12-17 报告结论，不改变状态。

## 五、Git 与忽略规则

- 本轮变更：`CrashStore.kt`、`CrashLogScreen.kt`（脱敏实现与文案）、`CrashStoreRedactionTest.kt`（新增）、本报文。
- `.gitignore` 复核：`apps/android/app/build/`（含 androidTest 结果 XML 与 debug APK）继续被忽略；本轮无新的临时文件落在仓库内；`%TEMP%`（`C:\pyfix_tmp`）下的 gradle 日志、列表 JSON 在收尾时删除。
- 工作区另有非本轮改动（`backend/app/routers/api/comments.py`、`backend/tests/write_lock_callers.json`、`backend/data/channel_assets/channel_1_icon.png` 及两份 `MorningBrief-SonarQube-*20261217.md`），不属于本轮范围，未纳入本次提交。

## 六、2026-12-18 第二轮：T06375 / REQ-026 P1 反馈附件上传落地

### 1. 实现范围（后端 + Android + 管理端）

- **后端**
  - 新增 `backend/app/services/feedback_attachment_service.py`：附件校验/落盘/读取统一服务。
    - 白名单 `image/png`、`image/jpeg`、`image/webp`、`text/plain`；最多 3 个；单文件 ≤2MB；合计 ≤4MB；文本日志 ≤256KB。
    - base64 严格解码（`validate=True`）；图片按文件头魔数嗅探且必须与声明 MIME 一致；文本必须无 NUL 且为 UTF-8。
    - 文件名清洗：去路径前缀、替换危险字符、截断 80 字符、空名回退 `attachment-N`、Windows 保留设备名加 `_` 前缀。
    - 文件落盘 `data/feedback_attachments/<feedback_id>/<index>_<safe_name>`；`feedback.attachments` 存元数据 JSON；`parse_attachments` 对损坏 JSON/非法条目容错不 500；`attachment_path` 防路径穿越。
  - `backend/app/models/feedback.py`：`Feedback` 新增 `attachments` TEXT 可空列。
  - `backend/app/main.py`：新增 `_migrate_feedback_attachments_column()`（`PRAGMA table_info(feedback)` 缺列时 `ALTER TABLE`，幂等）并在 lifespan 启动期调用，兼容老库升级。
  - `backend/app/paths.py`：新增 `resolve_feedback_attachment_dir()`（`data/feedback_attachments`）。
  - `backend/app/routers/api/feedbacks.py`：`POST /api/v1/feedbacks` 请求体新增 `attachments[]`（`name/mime/content_base64`）；先校验解码，再落盘并写库；任何异常清理该 feedback 附件目录；响应返回 `attachments` 公开元数据（不含 `stored_name`）；无附件时 `attachments` 列保持 NULL。
  - `backend/app/routers/admin/feedbacks.py`：列表 `_to_dict` 返回 `attachments` 元数据；新增 `GET /admin/api/v1/feedbacks/{feedback_id}/attachments/{index}`（`require_admin` 鉴权，`FileResponse` 返回真实字节，404 统一 `error(code=404)`）。
- **Android**
  - `core/network/.../CommentApi.kt`：新增 `FeedbackAttachmentRequest(name/mime/content_base64)`，`FeedbackCreateRequest` 新增 `attachments` 默认空列表。
  - `core/data/.../AppDataContainer.kt`：`submitFeedback` 支持可选 `attachments` 参数并写入请求。
  - `app/.../FeedbackScreen.kt`：
    - 「添加截图」：`ActivityResultContracts.GetContent("image/*")`，按字节上限 2MB 流式读取，客户端同样按魔数识别 PNG/JPEG/WebP，显示缩略图预览、文件名与大小，可移除；数量 ≤3、合计 ≤4MB 前置校验。
    - 「附加最近崩溃日志」：取 `CrashStore.recent().firstOrNull()`（已脱敏、最多 3 份中的最新一份）作为 `crash-log.txt`（`text/plain`），显示首行摘要预览。
    - 提交前若带附件弹 `AlertDialog` 展示附件清单并请用户确认（对应 NFR-SEC-04「上传前用户确认」/「上传前预览」）。
    - 失败时本机记录仅保存文字、明确提示附件未保存；提交中禁用重复提交；底部边界文案更新。
    - 新增 testTag：`feedback-add-image`、`feedback-add-log`、`feedback-attachment-list`、`feedback-attachment-remove-<index>`、`feedback-confirm-upload`。
  - 新增单测 `apps/android/app/src/test/kotlin/com/morningbrief/app/FeedbackAttachmentHelperTest.kt`（魔数识别、文件名清洗/截断 4 条）。
- **管理端（admin-web）**
  - `src/api/feedbacks.js`：新增 `downloadFeedbackAttachment(id, index, filename)`（axios blob + Cookie 鉴权，识别 JSON 错误信封）。
  - `src/views/mobile/ManageFeedback.vue`：反馈卡片展示附件按钮（文件名 + 大小），点击下载。

### 2. 本轮实测证据

| # | 动作 | 结果 |
|---|---|---|
| 1 | N204 `python -m pytest tests/test_feedback_attachments.py tests/test_t03329_inbox_events.py -q` | **33 passed**（新增 `test_feedback_attachments.py` 19 条全 PASS：解码/白名单/魔数/超限/数量/文本二进制/文件名清洗/落盘往返/脏 JSON/API 提交+落库+落盘+管理端列表+鉴权下载+404/无附件 NULL/非法附件不落库不写库/超数量 400/老库迁移幂等） |
| 2 | `gradlew.bat :app:compileDebugKotlin :app:compileDebugUnitTestKotlin :app:testDebugUnitTest --offline`（JDK17 `D:\Tools\Android\jdk17`，`ANDROID_HOME=D:\Tools\Android\sdk`） | `BUILD SUCCESSFUL in 3m 38s`；单测 6 个测试类共 **18 tests, 0 failures, 0 errors**，其中 `FeedbackAttachmentHelperTest` 4/4 PASS |
| 3 | `gradlew.bat :app:compileDebugAndroidTestKotlin --offline` | `BUILD SUCCESSFUL in 34s` |
| 4 | `npx eslint src/api/feedbacks.js src/views/mobile/ManageFeedback.vue` + `npm run build` | lint 退出码 0；`vite build` 成功（`BUILD_EXIT=0`） |
| 5 | 真实后端数据目录防污染检查 | `backend/data/feedback_attachments` 不存在；测试全部走 `tmp_path`，未写真实库/数据目录 |

环境说明：N204 的 `ANDROID_HOME` 无 `emulator` 目录、无 AVD，故本轮未在模拟器上实跑 `FeedbackScreen` 的图片选择/确认弹窗交互；后端测试因 N204 本机真实 SQLite 缺 `jwt_blacklist` 表，新增测试用 `monkeypatch` 绕过鉴权黑名单查询（不依赖开发库 schema）。另外 N204 的 `tests/test_t02910_write_lock_event_loop.py::test_every_call_site_is_registered` 在基线 `16d205f` 即因 `backend/app/routers/api/comments.py::delete_comment` 未登记而失败，属存量问题，与本轮改动无关；本轮 `api/feedbacks.py` 沿用原有已登记调用点未新增 write_lock 清单项。Python 3.14 下 `requirements.txt` 的 `sqlalchemy==2.0.25` 无法导入，测试环境临时升级到 `sqlalchemy 2.1.10` 运行（未改依赖清单）。

### 3. T06375 状态判定（第二轮收口）

- 本轮闭环：反馈附件上传（REQ-026 P1）已从接口、存储、迁移、Android 端上传前预览/确认到管理端下载全链路落地，并取得后端 19 条自动化测试 + Android 单测/编译 + admin-web lint/build 证据。
- 仍阻断（沿用 12-16 报告）：生产 OTA 清单 `https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/android/latest.json` 仍指向 `261211001`，候选 `261214001` 因 COS 写权限 403 无法切换；公网隐私页更新等外部事项归属 T06385。
- 结论：**T06375 仍保持 `done + verified=false`**，本轮证据追加回写 `handle_result`。

### 4. 本轮变更文件

- 后端：`backend/app/services/feedback_attachment_service.py`（新增）、`backend/app/models/feedback.py`、`backend/app/paths.py`、`backend/app/main.py`、`backend/app/routers/api/feedbacks.py`、`backend/app/routers/admin/feedbacks.py`、`backend/tests/test_feedback_attachments.py`（新增）。
- Android：`apps/android/core/network/src/main/kotlin/com/morningbrief/core/network/CommentApi.kt`、`apps/android/core/data/src/main/kotlin/com/morningbrief/core/data/AppDataContainer.kt`、`apps/android/app/src/main/kotlin/com/morningbrief/app/FeedbackScreen.kt`、`apps/android/app/src/test/kotlin/com/morningbrief/app/FeedbackAttachmentHelperTest.kt`（新增）。
- 管理端：`apps/admin-web/src/api/feedbacks.js`、`apps/admin-web/src/views/mobile/ManageFeedback.vue`。
- 文档：本复核报告追加第六节。

## 七、2026-12-18 第三轮：T06375 反馈附件模拟器端到端实测与 UI 缺陷修复

### 1. 实测环境

- 设备：G10 临时 AVD `mb_fb_34`（Android 14 / API 34，`google_apis` x86_64，1080×1920 @ 420dpi，2GB 数据分区，无窗口运行）。G10 原 `E:` 盘剩余空间仅 0.82GB，`emulator` 因磁盘空间检查拒绝启动 `mb_clean_34`，故在 `D:\Temp\avd` 新建临时 AVD，测试后已整体删除。
- 被测包：基于 `4769499f` 在本轮修复后构建的 debug APK（`com.morningbrief.app.debug`），`gradlew :app:assembleDebug :app:testDebugUnitTest --offline` → `BUILD SUCCESSFUL in 8m 37s`，退出码 0。
- 后端：隔离影子目录 `%TEMP%\mb_feedback_backend`（仅复制 `backend/app` 与 seed 脚本，使用独立 `data/news.db`，未连接真实 `backend/data`），`uvicorn` 监听 `127.0.0.1:8000`，模拟器经 `adb reverse tcp:8000 tcp:8000` 访问；测试结束已停止并删除。
- 网络前置：临时 AVD 初始为 `PARTIAL_CONNECTIVITY` 导致设置页「意见反馈」置灰；`adb root` 后执行 `cmd wifi connect-network AndroidWifi open`，并将 captive portal 探针指向本机 `204` 桩（`adb reverse tcp:8001` + `settings put global captive_portal_mode 0`），Wi-Fi 变为 `VALIDATED` 后反馈入口恢复可用。

### 2. 端到端主流程（实测 PASS）

| # | 操作 | 实际结果 |
|---|---|---|
| 1 | 冷启动 → 同意隐私说明 → 跳过引导 → 我的 → 设置 → 意见反馈 | 进入「意见反馈」页；页面提示「未添加附件；可附加本机最近 1 份已脱敏崩溃日志。」 |
| 2 | 预置脱敏崩溃日志样例后点击「附加最近崩溃日志」 | 列表出现 `crash-log.txt`，`142 B · java.lang.RuntimeException: 反馈附件验证样例`；点移除后回到空态，可再次附加 |
| 3 | 点击「添加截图」→ 系统选择器 More options → Browse… → Downloads → `feedback-shot.png`（原图 `docs/design/evidence/T08732/1080x1920-detail-light.png`，709,592 B） | 列表出现缩略图与 `feedback-shot.png` / `693.0 KB`；共 2 个附件 |
| 4 | 输入 `feedback_e2e_test_20261218` → 点提交 | 弹出「确认上传附件」对话框，列明 `crash-log.txt（142 B）`、`feedback-shot.png（693.0 KB）` 与脱敏声明（NFR-SEC-04） |
| 5 | 点「确认上传」 | 页面提示 `已提交反馈 be68621b382b4970addf6fac822ca3fc（含 2 个附件）`；历史反馈新增 `内容错误 · 已提交`；后端日志 `POST /api/v1/feedbacks 200` |
| 6 | 核对隔离库与落盘文件 | `feedback` 行：`category=内容错误`、`content=feedback_e2e_test_20261218`、`attachments` 含 2 条元数据；磁盘 `0_crash-log.txt` 142 B（sha256 `de229d39e5d4076b5628f03b15320e2c896fc5d5cecbccd840b83c2f7e83e941`）、`1_feedback-shot.png` 709,592 B（sha256 `da2a8e95f03119c137be2130062f6e1774a4c3f94993c2caf48c20a7c880470e`），与原图 SHA-256 完全一致；崩溃日志正文为脱敏后的 `<url> token=<redacted> openid=<redacted>` |

### 3. 实测发现并修复的 2 处 UI 缺陷

1. **反馈分类标签竖排断字**：1080×1920 @420dpi（约 411dp 宽）下 `Row` 内 4 个 `FilterChip` 宽度不足，最后一个「其他」被压成「其 / 他」两行。
   - 修复：`FeedbackScreen.kt` 分类容器改为 `FlowRow`（`horizontalArrangement.spacedBy(sm)`、`verticalArrangement.spacedBy(xs)`），`FilterChip` 标签 `Text(item, maxLines = 1)`；窄屏时整枚标签换到下一行。
2. **字数提示与校验不一致**：输入框占位符写「至少 5 个字」，实际提交校验与服务端 `MIN_CONTENT_LENGTH` 均为 10。
   - 修复：占位符改为「请描述问题或建议（至少 10 个字）」。

### 4. 修复后回归与失败路径（实测 PASS）

- 重新构建并覆盖安装后，反馈页「其他」已整枚换行显示（单行文本，bounds 高 52px），占位符显示「至少 10 个字」；截图 `fb-05-after-ui-fix.png`。
- 修复后再次提交 `feedback_e2e_after_fix_20261218` + `crash-log.txt`：确认后提示 `已提交反馈 4f4272314a2648309e5f3a2b31461dd6（含 1 个附件）`，后端 `POST /api/v1/feedbacks 200`，落盘 `0_crash-log.txt` 142 B。
- 失败路径：停止影子后端后提交 `offline_failure_case_20261218` + `crash-log.txt` 并确认：页面提示 `已保存到本机（附件未保存），服务端提交失败：unexpected end of stream on http://127.0.0.1:8000/...`，历史反馈新增 `FB-922794 · 内容错误 · 待上传`；核对服务端 `feedback` 仍为 2 条、附件目录仍为 2 个，无孤儿文件。

证据截图（`docs/verification/T06375/feedback-e2e/`，按 `.gitignore` 不入库）：`fb-01-log-attached.png`、`fb-02-image-log-attached.png`、`fb-03-confirm-dialog.png`、`fb-04-submitted.png`、`fb-05-after-ui-fix.png`、`fb-06-after-fix-submitted.png`、`fb-07-offline-failure.png`。

### 5. T06375 状态判定与提交

- 本轮闭环：反馈附件上传在真实 Android 14 系统上的选择、预览、移除、确认弹窗、上传落库落盘、失败兜底全链路实测通过；并修复实测发现的分类标签断字与字数提示不一致。
- 仍阻断（不变）：生产 OTA 清单仍指向 `261211001`（候选 `261214001`，COS 写权限 403 无法切换，属外部权限事项）。
- 结论：**T06375 保持 `done + verified=false`**；本轮改动与证据追加回写 `handle_result`。
- 本轮变更文件：`apps/android/app/src/main/kotlin/com/morningbrief/app/FeedbackScreen.kt`、本报文；`docs/verification/T06375/feedback-e2e/*.png` 为被忽略的本机证据。