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
## 八、2026-12-18 第四轮：T07184 / T07185 / T08732 模拟器页面与过渡录屏取证

### 1. 本轮环境与数据前置

- 设备：G10 临时 AVD `mb_demo_34`（Android 14 / API 34，`google_apis` x86_64，1080×1920 @ 420dpi，2GB 数据分区，无窗口运行，GPU swiftshader）。被测包为基于 `0a81aa9` 构建的 `app-debug.apk`（27,716,937 B，包名 `com.morningbrief.app.debug`）。
- 后端：隔离影子目录 `D:\Temp\mb_demo_backend`（复制 `backend/app`，独立 `data/news.db`，未触碰仓库 `backend/data`），`uvicorn` 监听 `127.0.0.1:8000`，模拟器通过 `adb reverse tcp:8000 tcp:8000` 访问；另起本机 `127.0.0.1:8001` 的 `204` 桩作为 captive portal 探针，执行 `adb reverse tcp:8001 tcp:8001` + `settings put global captive_portal_*` 后 Wi-Fi 为 `VALIDATED`（此前 `PARTIAL_CONNECTIVITY` 会导致设置页部分入口置灰）。
- 影子数据：Channel 1「晨间资讯」、Episode 1「12月18日 · 晨间资讯」（`duration=20`、`audio_url=http://127.0.0.1:8000/audio/demo.wav`、`cover=/channel-assets/demo_cover.jpg`、status=published）、Script 1（3 段文稿）、Comment 2 条（早起的猫 3 赞 / 晨读听友 5 赞）；音频复用 App 演示资源 `demo_tone.wav`，封面复用 `cover_demo.jpg`。
- 后端日志实测 200 的链路：`GET /api/v1/channels`、`/api/v1/episodes/today`、`/api/v1/episodes/history?page=1&size=50`、`/api/v1/episodes/1`、`/api/v1/episodes/1/script`、`/channel-assets/demo_cover.jpg`、`/audio/demo.wav`、`POST /api/v1/auth/app/register`、`POST /api/v1/playlogs/progress`、`GET /api/v1/comments?episode_id=1&page=1&size=50`。

### 2. 实测主流程（按 UI 实际可见状态）

| # | 操作 | 实际结果 |
|---|---|---|
| 1 | 卸载/重装后冷启动 → 隐私说明页 → 引导轮播第 2 页 → 跳过 → 首页 | 隐私页「同意并继续」可点；引导页「跳过」进入首页；首页在线态显示「12月18日 · 星期五 · 今天 1 条」「今日焦点 · 晨间资讯」「12月18日 · 晨间资讯」「12/18 · 0:20」与「开始听这期」按钮 |
| 2 | 首页点击节目卡片 → 详情页 → 上滑至播放控制区 | 顶栏「返回/详情/分享/更多」均为纯图标；首屏显示「12月18日 · 晨间资讯」「0:20 · 评论 0 · AI 生成」与节目图片；上滑后可见「本期节目」、`1.0×`、`0:00 / 0:20`、中央播放按钮、底部图标化「收藏/下载/更多」 |
| 3 | 点击中央播放 | 变为「正在播放」+「暂停」，进度到 `0:06 / 0:20`，后台 `GET /audio/demo.wav 200`、`POST /api/v1/playlogs/progress 200`，说明音频真实播放链路打通 |
| 4 | 详情页底部「更多」→「查看评论」 | 评论页标题下方显示「2 条 · 每页 5 条 · 服务端」，列表显示「早起的猫」「晨读听友」两条评论及点赞按钮（3 赞 / 5 赞），底部迷你播放器显示「已暂停 · 0:19 / 0:20」；后台 `GET /api/v1/comments?episode_id=1&page=1&size=50 200` |
| 5 | 迷你播放器打开全屏播放器 → 播放/暂停 → 收起 | 进入全屏播放器：顶栏「收起播放器/驾驶模式/打开收听计划，当前队列 1 条」，显示「正在播放/已暂停」、封面、`0:20`、上一集/播放暂停/下一集、`倍速 1.0x/定时/队列 1`、`已是收听计划的最后一期`；收起返回详情/首页，底部迷你播放器保持状态 |
| 6 | 首页 → 我的 → 设置 → 账号卡片（配对码登录）→ 生成配对码 | 配对页显示 6 位码 `282 948`、剩余 `1:56`、`等待小程序确认…`；页面明确注明「生产后端尚未确定（PRD Q-09/O-01）。当前通过本地回环快照验证…真实小程序联调需后端提供配对接口」 |

### 3. T07184 首页→详情过渡（补证）

- 实拍截图：`step03-home.png`、`step04-detail.png`、`step05-detail-scroll.png`、`step06-detail-playing.png`（1080×1920，均保存在本机 `docs/verification/T07184-T07185-T08732/`）。
- 过渡录屏：`T07184-home-to-detail-transition.mp4`（1080×1920 H.264，609,037 B，容器时长 4.94s，共 27 帧；设备端 `screenrecord --verbose --time-limit 10`，无窗口模拟器仅在画面变化时落帧，故 muxed 时长短于墙钟 10s）。
- 关键帧证据：`T07184-transition-keyframes.png`（提交入库 `docs/design/evidence/T07184/`）；关键帧显示首页 → 详情加载占位「正」形变/放大 → 详情正文与播放控制区加载完成 → 返回首页的完整过程，确认共享过渡在详情数据异步加载前后均有渲染。
- 仍阻断（不变）：低端真机连续 10 次进出无掉帧（此前 debug 基线 21.02% janky）无法在无窗口模拟器复现或替代；本轮 27 帧/10s 的录屏只证明过渡路径与视觉状态，不构成帧率性能结论。
- 判定：**T07184 保持 `done + verified=false`**。

### 4. T07185 迷你播放器→全屏播放器过渡（补证）

- 过渡录屏：`T07185-miniplayer-to-fullplayer-transition.mp4`（1080×1920 H.264，505,653 B，容器时长 12.1s，共 29 帧；上滑/点击迷你播放器进入全屏、收起返回、再次进入再收起）。
- 关键帧证据：`T07185-transition-keyframes.png`（提交入库 `docs/design/evidence/T07185/`）；关键帧显示首页迷你播放器（`已暂停 · 0:19 / 0:20`）→ 全屏播放器（`收起播放器/已暂停/0:20/0:20/倍速 1.0x/定时/队列 1`）与返回首页的最终状态。
- 局限：无窗口模拟器的 SurfaceFlinger 在播放器页面切换的 300ms `slideInVertically` 窗口内未交付中间位移帧，MP4 只包含切换前/后的关键状态帧；因此录屏可证明路由与全屏态，不可作为低端机过渡帧率/掉帧验收。
- 仍阻断（不变）：低端真机上的全屏过渡帧率与掉帧率；`PlayerScreen` 全屏页截图已补齐（见下）。
- 判定：**T07185 保持 `done + verified=false`**。

### 5. T08732 图标化视觉验收与按压动效（补证）

- 新增 1080×1920 截图（已选入 `docs/design/evidence/T08732/`）：
  - `1080x1920-full-player-playing-light.png`：全屏播放器播放态（收起/驾驶模式/队列纯图标，中央暂停，进度 `0:03 / 0:20`，底部 `倍速 1.0x/定时/队列 1`）。
  - `1080x1920-comments-light.png`：评论页服务端态（`2 条 · 每页 5 条 · 服务端`），顶栏仅返回图标，底部迷你播放器纯图标按钮。
  - `1080x1920-pairing-code-light.png`：配对码页（`282 948`、`剩余 1:56`、`等待小程序确认…`，返回箭头图标）。
  - `1080x1920-settings-light.png`、`1080x1920-home-mini-player-light.png`、`T08732-pages-overview.png`（四页联合对照）。
- 按压动效录屏：`T08732-button-press-animation.mp4`（1080×1920 H.264，445,384 B，容器时长 7.26s，共 39 帧）；使用设备端 `screenrecord` + `input motionevent DOWN/UP` 对「我的」页设置齿轮与设置页顶部「更多设置操作」图标各按住 550ms 后释放，设备端 `verbose` 日志记录 `recorded 39 frames in 12 seconds`，覆盖按下态、释放回弹与后续页面切换。`T08732-press-keyframes.png` 已入库 `docs/design/evidence/T08732/`。
- 代码核对：`MBIconAction.kt` 仍为全应用统一图标动作按钮：按下 `tween(90ms)` 到 `scale 0.90`，松手 `spring(DampingRatioMediumBouncy, StiffnessMediumLow)` 回弹；所有按钮挂 `contentDescription`。本轮实测的详情顶栏/底栏、播放器、评论页、配对页、设置页均只显示线性图标且读屏描述可见。
- 局限：无窗口模拟器录屏按画面变化落帧（39 帧/11s），无法量化 90ms 按压曲线在 120Hz 屏幕上的逐帧缩放幅度，也不能替代低端真机帧率验收。
- 额外发现（本轮未改代码，建议后续单独立项）：详情页副标题显示「评论 0」，而评论页实际返回 2 条；经查 `EpisodeDto` 未定义/映射 `comment_count`（后端 Episode 接口亦未返回），详情页 `episode.commentCount` 恒为本地默认 0。此为存量数据一致性缺口，与本轮录屏数据无关。
- 判定：**T08732 保持 `done + verified=false`**（本轮补齐页面截图与按压录屏，低端真机帧率仍待验证）。

### 6. 本轮新增/更新证据

- 入库（`docs/design/evidence/`）：`T07184/T07184-transition-keyframes.png`、`T07185/T07185-transition-keyframes.png`；`T08732/1080x1920-comments-light.png`、`1080x1920-full-player-playing-light.png`、`1080x1920-pairing-code-light.png`、`1080x1920-settings-light.png`、`1080x1920-home-mini-player-light.png`、`T08732-pages-overview.png`、`T08732-press-keyframes.png`。
- 本机证据（`docs/verification/T07184-T07185-T08732/`，按 `.gitignore` 第 358 行不入库）：3 个原始 MP4、6 张流程截图及 contact sheet/keyframes 中间图；证据目录保留供后续复核。
- 本轮未改业务源码；测试结束后将清理临时 AVD、影子后端、204 桩及其临时文件。

## 九、2026-12-18 T09079：详情页评论数恒 0 修复

### 1. 根因
- 后端 `ContentService._episode_to_dict` / `_episode_list_item` 未返回 `comment_count`，`/api/v1/episodes/{id}`、`/today`、`/history`、`/search` 均缺少该字段。
- Android `EpisodeDto` 没有 `comment_count` 字段，`RemoteContentSource.toEpisode` 未映射，`Episode.commentCount` 始终使用默认 0。
- 详情页副标题与评论 Tab 直接读取 `episode.commentCount`，因此评论页显示 2 条时详情仍显示「评论 0」。

### 2. 修复
- 后端 `backend/app/services/content_service.py`：新增 `_attach_comment_counts`（按 episode_id 批量 `COUNT` 避免 N+1）；详情/今日/历史/搜索序列化统一附带 `comment_count`；详情/列表/搜索缓存命中时对返回副本重新统计实时评论数，避免缓存导致计数过期。
- Android `apps/android/core/network/src/main/kotlin/com/morningbrief/core/network/ContentDtos.kt`：`EpisodeDto` 增加 `@SerialName("comment_count") val commentCount: Int = 0`。
- Android `apps/android/core/data/src/main/kotlin/com/morningbrief/core/data/RemoteContentSource.kt`：`toEpisode` 映射 `commentCount`。
- 新增回归测试：`backend/tests/test_t09079_episode_comment_count.py`（含评论新增/删除后命中缓存仍实时更新、今日/历史列表一致）；`RemoteContentSourceTest` 增加 DTO → 领域模型评论数映射断言。

### 3. 验证结果
- 后端：`pytest tests/test_t09079_episode_comment_count.py tests/test_content_service.py tests/test_play_count_e2e.py -q` → `15 passed`。
- Android：`:core:data:testDebugUnitTest --tests com.morningbrief.core.data.RemoteContentSourceTest`（`app-debug.apk` 编译成功）。
- 模拟器（Android 14 AVD，1080×1920）：首页在线态 → 详情页副标题显示「0:20 · 评论 2 · AI 生成」→「更多 → 查看评论」评论页显示「2 条 · 每页 5 条 · 服务端」，两条评论均与种子数据一致；截图入库 `docs/design/evidence/T09079/1080x1920-detail-comment-count-2.png`、`1080x1920-comments-2.png`。
- 结论：**T09079 `done + verified=true`**（后端接口、Android 单测、模拟器 UI 实测均通过，评论数与评论列表一致）。

## 十、2026-12-18 T06373：课程与有声书功能（订阅同步、学完判定、批量下载暂停续传）

### 1. 复核旧结论与本轮发现
- 旧结论（20261208）：完成定义为「章节列表、完成度计算、整课批量下载、订阅状态、学完判定；章节状态与后端一致且批量下载可暂停继续」；旧缺口为「章节状态/完成度与后端一致无后端；批量下载暂停中间态未捕获（640KB 秒级完成）」。
- 源码核对发现两处真实缺口：
  1. 后端已有 `GET /api/v1/courses/{channel_id}/progress` 与 `POST/DELETE /api/v1/subscriptions/channels/{channel_id}`，但 Android `ContentRepository.setChannelSubscribed` 此前只写本地 Room，频道订阅状态不会同步到后端。
  2. `MediaPlaybackController` 依赖 `Player.STATE_ENDED` 写入完播进度；队列存在下一集时 ExoPlayer 会自动切集且不回调 `STATE_ENDED`，导致上一集只留下最后一次 5s 周期落盘的半程进度（实测 15/20s、`completed=0`），课程完成度少算一章。

### 2. 代码修复
- 订阅写穿后端：
  - `apps/android/core/network/.../UserDataApi.kt`：新增 `POST/DELETE subscriptions/channels/{channelId}`。
  - `apps/android/core/data/.../RemoteUserData.kt`：接口与 Retrofit 实现新增 `subscribeChannel/unsubscribeChannel`，统一 `ensureRegistered()` 与 `requireSuccess()`。
  - `apps/android/core/data/.../UserDataSync.kt`：新增 `onChannelSubscribedChanged`，成功写后端；失败落 `sync_ops`（`subscribe:<id>` + `ADD/REMOVE`），`flushPending/replay` 补传。
  - `apps/android/core/data/.../ContentRepository.kt`：`setChannelSubscribed` 本地落库后调用同步器。
  - `apps/android/core/data/src/test/.../UserDataSyncTest.kt`：覆盖失败保留最新意图与补传、非数字频道 ID 忽略。
- 学完判定：
  - `apps/android/core/player/.../MediaPlaybackController.kt`：`onMediaItemTransition` 在 `MEDIA_ITEM_TRANSITION_REASON_AUTO` 切走前，对上一集调用 `persistCompleted` 按 `completed=true`、`position=duration` 落库并触发远端上报，再切换索引。
- 后端契约回归：新增 `backend/tests/test_t06373_course_sync_backend.py`，覆盖订阅幂等、我的订阅列表、课程进度聚合（完播 + 半程 → total 2/learned 1/percent 50/last_chapter_id=102）、非课程频道 404、取消订阅幂等。

### 3. 验证结果
- 后端：`pytest tests/test_t06373_course_sync_backend.py -q` → `1 passed`。
- Android：`:core:player:testDebugUnitTest :core:data:testDebugUnitTest --offline` → `BUILD SUCCESSFUL`；`:app:assembleDebug --offline` → `BUILD SUCCESSFUL`（27,716,937 B）。
- 模拟器端到端（Android 14 API34 AVD 1080×1920 @420dpi，影子后端 `127.0.0.1:8000`，慢速 Range 下载源 `127.0.0.1:8002`）：
  - 订阅开关：打开 → 后端 `channel_subscription` 新增 `(user_id=1, channel_id=1)` 且 `GET /api/v1/subscriptions/channels` 返回「晨间课程」；关闭 → 行删除；再打开 → 行恢复；后端日志 `POST/DELETE /api/v1/subscriptions/channels/1 200`。
  - 学完判定：播放第 1 章 20s 至结束 → 本地 Room `play_progress`：`episodeId=1 positionMs=20003 durationMs=20000 completed=1`；后端 `play_progress`：`episode_id=1 position=20 duration=20 completed=1`；`GET /api/v1/courses/1/progress` 返回 `{"total":2,"learned":1,"percent":50,"last_chapter_id":1,"last_position":20}`；课程页显示「完成度 50% · 1/2 章」「✓ 已学完」，与后端一致。
  - 批量下载暂停/续传：点击「整课批量下载」后第 1 章完成为「已下载 · 离线可听 625KB」，第 2 章下载中点击「暂停全部」捕获「已暂停 256KB」与「完成度 50% · 1/2 章 · 已下载 1 章」中间态；再次点击批量下载走 `Range: bytes=270336-` 返回 `206`（日志 `range=bytes=270336- start=270336 code=206`），等待服务端 `DONE` 后页面显示「已下载 2 章」「已下载 · 离线可听 3MB」；本地 `downloads` 两条记录均 `COMPLETED`（640044 B / 3145728 B）。
- 证据入库（`docs/design/evidence/T06373/`）：
  - `1080x1920-course-subscribed.png`（订阅开启）
  - `1080x1920-course-progress-50.png`（第 1 章完播后 50% / 1/2 章）
  - `1080x1920-course-batch-paused.png`（第 2 章已暂停 256KB、已下载 1 章）
  - `1080x1920-course-progress-50-downloaded.png`（50% / 1/2 章 / 已下载 2 章）
  - `download-range-resume.txt`（暂停后 Range 206 与 DONE 服务端日志节选）
- 结论：**T06373 `done + verified=true`**（章节列表、完成度计算、整课批量下载、订阅状态、学完判定均已完成；章节状态与后端进度接口一致，批量下载暂停后可 Range 续传并完成）。

## 十一、2026-12-18 T06370：配对码登录与多端同步

### 1. 复核旧结论与实现缺口
- 旧结论（20261208）：缺真实后端与真实小程序，仅本地回环模拟确认，真实轮询、双端 1 分钟一致未验证。
- 源码核对确认旧原型为：`PairingStore.createSession()` 本地随机 6 位码、`simulatePeerConfirm()` 本地回环快照，无真实后端接口、无真实轮询/取 token/上传本地数据。
- 本轮按 PRD 6.4.4 与 REQ-016/017、AC-04/AC-09 补齐完整链路：

### 2. 代码修复
- 后端（`backend/app/`）：
  - 新增 `models/app_pairing.py`：`AppPairTicket`、`AppDevice`、`AppFavoriteTombstone`，并在 `models/__init__.py` 导出；`main.py` 注册新路由。
  - 新增 `routers/api/app_pairing.py`：
    - `POST /api/v1/auth/app/pair/create`：生成 6 位码 + 一次性 poll_token（120s 有效），只存 SHA-256 摘要；支持 device_id；同 device_id 10 分钟最多 5 次。
    - `POST /api/v1/auth/app/pair/confirm`：已登录用户输入配对码确认绑定；过期 41001、已使用 41002、不存在 4404、输错 3 次/2 分钟窗口返回 42901；成功写 `app_devices`。
    - `POST /api/v1/auth/app/pair/poll`：校验 pair_id+poll_token，返回 pending/confirmed/expired/used；confirmed 时原子消费并下发 user access_token + app_refresh token + 用户信息，二次轮询返回 used。
    - `GET /api/v1/auth/app/sync/snapshot`：返回收藏（含 30 天内墓碑 deleted_at）与播放进度（ms/updated_at）。
  - `routers/api/favorites.py`：添加收藏清除旧墓碑；取消收藏保留墓碑行供另一端删除同步。
  - `services/account_service.py`：账号自助删除时清理收藏墓碑、配对票据与绑定设备。
- Android（`apps/android/`）：
  - `core/network/.../PairingApi.kt`：配对 create/confirm/poll/snapshot Retrofit DTO 与接口。
  - `core/data/.../PairingModels.kt`：`PairSessionInfo`、`PairingPollResult`。
  - `core/data/.../AppDataContainer.kt`：`createPairingSession`、`pollPairingSession`（confirmed 时写入加密 TokenStore）、`fetchPairingSnapshot`。
  - `core/data/.../ContentRepository.kt`：修复 `mergeRemote` 本地收藏比较改用含墓碑的 `allFavoriteRows()`；新增 `syncBootstrap(snapshot)`：先远端合并到本地，再上传本地更新时间更晚/远端不存在的收藏和进度（含删除墓碑），最后重放离线队列 `flushPending()`。
  - `core/database/.../Daos.kt`、`LocalContentRepository.kt`：新增 `FavoriteDao.allRows()` / `allFavoriteRows()`。
  - `core/data/.../UserDataSync.kt`：新增 `reportProgressNow()` 绕过节流，保证绑定/进度修改后及时同步。
  - `app/.../PairingSync.kt`：重写为真实链路，移除本地随机码与模拟确认；真实 create、每 ≤1s poll、确认后拉快照并 bootstrap 合并；`PairingWaitResult` sealed 状态。
  - `app/.../PairingScreen.kt`、`MainScaffold.kt`：真实生成/轮询/同步完成卡（合并与上传条数、绑定账号昵称）；testTag `pairing-generate/code/countdown/waiting/synced/error`。
- 小程序（`apps/miniprogram/`）：
  - `services/api.js`：新增导出 `confirmAppPair(pairCode)` → `POST /auth/app/pair/confirm`（`_netRetry:false`）。
  - 新增 `pages/device-bind/{device-bind.js,json,wxml,wxss}`：6 位数字输入、校验、提交成功/失败提示；`pages/profile/profile.wxml` 增加「绑定安卓 App」入口，`profile.js` routeMap 增加 `deviceBind`，`app.json` 注册页面。

### 3. 验证结果
- 后端：`pytest tests/test_t06370_pairing_sync_backend.py -q` → **5 passed**（创建→pending→确认→confirmed 下发 token/设备记录/一次性消费/重复确认 41002、无效 poll_token 4404、过期 41001/expired、错码 3 次锁定 42901、快照含收藏墓碑与进度、收藏删除写墓碑/重新收藏清墓碑）。
- Android：`:core:data:testDebugUnitTest --offline` 通过（`PairingSyncBootstrapTest` 3 用例：冲突取最新+墓碑上传、远端较新覆盖本地旧墓碑、离线失败入队后重放；`UserDataSyncTest` 新增 `reportProgressNow` 绕过节流用例）；`:app:assembleDebug --offline` 构建成功。
- 小程序：`node tests/device-bind.test.js` → **5 passed**。
- 模拟器端到端（Android 14 API34 AVD 1080×2400，真实 FastAPI 后端 127.0.0.1:8000 临时 SQLite 库，adb reverse）：
  - 远端→本地：种子收藏 901 + 墓碑 902 + 进度 901 30s；App 生成配对码 `581 674`（剩余 1:55），用账号 A token 调 confirm 返回 bound=true；后端票据 `confirmed_at=16:03:31.030` → `consumed_at=16:03:32.061`（约 1.03s 完成下发），App 页面显示「同步完成 · 听友小舟」「收藏合并 2 条，进度合并 1 条」；拉取 Room 库核对：favorites 901 有效、902 带 `deletedAt` 墓碑，play_progress 901=30000ms/60000ms，均 `dirty=0`，`sync_ops` 空；后端 `app_devices` 新增绑定设备，`app_pair_tickets` 仅存 `pair_code_hash/poll_token_hash` 且 `status=used`。
  - 本地→远端：清 App 数据后打开节目 901 断开 adb reverse 点击收藏（UI「已收藏」，Room 901 `dirty=1`）；恢复 reverse 后生成配对码 `949 074`，用账号 B token 确认；后端 `confirmed_at=16:13:24.134` → `consumed_at=16:13:25.109`（约 0.97s），16:13:25.477 写入 `favorite(wx_t06370b, 901)`（确认后 1.34s，满足绑定后 3 秒内首同步）；App 显示「同步完成 · 听友小舟二号」「收藏合并 0 条（本地上传 1 条）」；后端新增 user_id=3 设备记录、第三张票据 `status=used`。
- 证据入库（`docs/design/evidence/T06370/`）：`1080x2400-pair-waiting.png`、`1080x2400-pair-synced.png`、`1080x2400-pair-local-upload.png`、`e2e-verification.txt`。
- 说明：真机微信开发者工具运行环境不可用，小程序交互/接口由 Node 测试覆盖，确认接口由真实后端端到端验证；双端 1 分钟一致由 confirm 后 1s 内首同步与 `reportProgressNow` 节流绕过单测覆盖。
- 结论：**T06370 `done + verified=true`**（配对码真实生成/确认/轮询/Token 下发、收藏与进度双向合并、冲突取最新、离线补传与墓碑机制均已实现并通过后端契约、Android 单测/构建与模拟器真实后端实测）。

## 十二、2026-12-18 T06381：全量 AC 验收收口（AC-04 补齐 8/8）

### 1. 复核旧结论
- 20261213 复核结论：8 项 AC 中 7 项已通过（AC-01/03/05/06/10 及 2 项关联需求验收项），唯一缺口为 AC-04「Given 小程序输入配对码 When App 轮询确认 Then 3 秒内完成同步，收藏进度合并」，缺真实小程序/后端链路证据。
- 该缺口已由 T06370（`done + verified=true`，commit `e7531fd30b1e6ac6c9016cce016f28ddd0d79bef`）的真实实现与端到端实测补齐，无需在 T06381 重复改业务代码。

### 2. AC-04 证据映射（来自 T06370 已验证结论）
- 真实后端：FastAPI `127.0.0.1:8000` + 独立临时 SQLite；真实 Android 14 API34 AVD；`adb reverse tcp:8000`；debug APK。
- 小程序配对确认：新增 `pages/device-bind` 页面与 `confirmAppPair(pairCode)` → `POST /api/v1/auth/app/pair/confirm`，Node 测试 `5 passed`；端到端确认使用真实用户 token 调同一真实接口返回 `bound=true`。
- 3 秒内同步：配对码 `581 674` 确认后，后端票据 `confirmed_at=16:03:31.030` → `consumed_at=16:03:32.061`（约 1.03s 完成 token 下发并在 App 每秒轮询中取回），页面显示「同步完成 · 听友小舟」「收藏合并 2 条（本地上传 0 条），进度合并 1 条（本地上传 0 条）」。
- 收藏进度合并：拉取 App Room 库核对 `favorites` 901 有效、902 带 `deletedAt` 墓碑、`play_progress` 901=30000ms/60000ms 且 `dirty=0`；第二组实测本地上传收藏 1 条：确认 `16:13:24.134` → 消费 `16:13:25.109`（0.97s）→ 写后端 `favorite(wx_t06370b, 901)` `16:13:25.477`（确认后 1.34s），页面显示「本地上传 1 条」。
- 自动化覆盖：后端 `pytest tests/test_t06370_pairing_sync_backend.py -q` → 5 passed；Android `PairingSyncBootstrapTest` 3 用例 + `UserDataSyncTest` 通过，`:app:assembleDebug` 成功；证据 `docs/design/evidence/T06370/`（3 张截图 + `e2e-verification.txt`）。
- 局限沿用 T06370 记录：本机无微信开发者工具，未做小程序界面实机操作；页面逻辑与接口由 Node 测试覆盖、确认接口经真实后端端到端验证。

### 3. T06381 状态判定
- 当前矩阵：8 项 AC 全部通过（原 7 项沿用 20261213 证据 + AC-04 由 T06370 补齐），满足完成定义「所有 P0/P1 AC 通过」。
- 结论：**T06381 `done + verified=true`**；本轮仅回写复核报告，无业务代码改动。

## 十三、2026-12-18 T06377：播放增强功能（真实 PCM 音量增强 + 跳过静音量化）

### 1. 复核旧结论与真实缺陷
- 旧结论（20261213）：暂停回退、3.0× 倍速、开关持久化已实测；缺口为「跳过静音 / 音量增强的实际听感增益无法用 20 秒合成音频与 adb 量化」。
- 源码复核发现真实实现缺陷：`MediaPlaybackController.applyEnhancements` 此前写 `player.volume = 1.25f`，而 Media3 `Player.volume` 公开契约仅 0..1，>1 会受 AudioTrack 限制，实际不能产生 PCM 增益；代码还用 `@SuppressLint("Range")` 掩盖该越界赋值。

### 2. 代码修复
- 新增 `apps/android/core/player/src/main/kotlin/com/morningbrief/core/player/VolumeBoostAudioProcessor.kt`：继承 Media3 `BaseAudioProcessor`，在解码后 PCM 管线对 PCM_16BIT / PCM_FLOAT 采样乘线性增益；`BOOST_GAIN = 1.25f`（+25% 幅度），PCM16 逐采样四舍五入并钳位到 Short 范围、Float 钳位 [-1,1] 防削波；保留非整帧尾部字节；不支持 encoding 返回 `AudioFormat.NOT_SET` 停用处理器；增益支持播放中热更新（`@Volatile`），范围清洗 1.0–2.0，NaN 回退 1.0。
- 新增 `apps/android/core/player/src/main/kotlin/com/morningbrief/core/player/VolumeBoostRenderersFactory.kt`：继承 `DefaultRenderersFactory`，override `buildAudioRenderers`，以 `DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(volumeBoostAudioProcessor)).build()` 构造带处理器的 AudioSink 后交给 `super`，把增益处理器挂入默认解码后 PCM 管线。
- 修改 `apps/android/core/player/src/main/kotlin/com/morningbrief/core/player/MediaPlaybackController.kt`：移除 `@SuppressLint("Range")`；`ExoPlayer.Builder(context, VolumeBoostRenderersFactory(context, volumeBoostProcessor))`；`applyEnhancements` 改为 `volumeBoostProcessor.updateGain(if (settings.volumeBoost) 1.25f else 1f)`、`player.volume = 1f`、`player.setSkipSilenceEnabled(settings.skipSilence)`。
- 新增 `apps/android/core/player/src/test/kotlin/com/morningbrief/core/player/VolumeBoostAudioProcessorTest.kt`：8 个用例覆盖 unity 透传、+25% PCM16 与削波钳位、RMS 精确提升 1.25 倍、运行中热更新增益、Float PCM 增益与钳位、非法 encoding 停用、格式保持、增益范围清洗。

### 3. 验证结果
- 自动化：`:core:player:testDebugUnitTest --offline` → **BUILD SUCCESSFUL**，共 20 个测试 0 失败（`VolumeBoostAudioProcessorTest` 8/8、`ListeningPlanTest` 6/6、`PlaybackErrorClassifierTest` 3/3、`PlaybackPersistenceTest` 3/3）；`:app:assembleDebug --offline` → **BUILD SUCCESSFUL**，APK 27,132,257 B（2026-12-18 16:50:11）。
- 真机（Samsung SM-G9980 `R5CR716VVEM`，Android 15，debug 包 `com.morningbrief.app.debug` versionCode 261214999）：
  - 设置页开启「跳过静音」「音量增强」两开关均 checked=true（截图 `1440x3200-settings-both-on.png`）；force-stop 冷启动后仍保持；再关闭「跳过静音」保持「音量增强」开启，force-stop 冷启动后 `skipSilence=false`、`volumeBoost=true` 原样保留（截图 `1440x3200-settings-after-restart-skip-off-volume-on.png`），证明两开关独立且重启保留。
  - 注入 7 秒本地 WAV（1.5s 静音 + 2s 440Hz 幅度 8000 + 1.5s 静音 + 2s 440Hz）进入详情页实际播放，AudioSink 由 `VolumeBoostRenderersFactory` 构造并挂载 `VolumeBoostAudioProcessor`：
    - 双开关开启：`dumpsys media_session` PLAYING → STOPPED（position=7006，buffered=7000），logcat 无 FATAL EXCEPTION / ExoPlaybackException / PlaybackException / IllegalStateException。
    - 跳过静音开启（音量增强开）：PLAYING → STOPPED 耗时 **4780ms**（3s 静音被跳过，仅播约 4s 有声段）。
    - 跳过静音关闭（音量增强开）：同样 7s 音频 PLAYING → STOPPED 耗时 **6940ms**（完整 7s 量级，较开启时长约 +2.16s / +45%），证明「跳过静音」独立生效。
    - 播放中详情页显示「正在播放 0:01 / 0:07 暂停」（截图 `1440x3200-detail-playing.png`）。
  - 音量增强的实际增益由 `VolumeBoostAudioProcessorTest` 对 PCM 采样/ RMS 量化验证（RMS 输出/输入 = 1.25 ±0.001，极端值削波钳位），真机验证处理器挂载后播放链路端到端无异常；暂停回退 / 3.0× 倍速 / 持久化沿用 20261213 实测，本轮改动不影响相关逻辑。
- 证据入库（`docs/design/evidence/T06377/`）：`1440x3200-settings-both-on.png`、`1440x3200-settings-after-restart-skip-off-volume-on.png`、`1440x3200-detail-playing.png`、`verification.txt`。
- 结论：**T06377 `done + verified=true`**（真实 PCM 音量增强实现 + 跳过静音耗时量化 + 两开关独立生效且冷启动保留均通过自动化与真机验证）。

## 十四、2026-12-18 T06568：NFR-01 冷启动/缓存首帧/掉帧与 NFR-02 无障碍（阶段性）

### 1. 代码优化（基线 `3e21a13b`）
- `MorningBriefComponents.kt`：`MBUpdateCard` 由 Material3 `Card` 改为 `Box(clip + background + clickable)`；`MBProgressRing` 合并为单个 `Spacer + drawWithCache/onDrawBehind`，缓存 `Stroke/arcSize/topLeft/dotRadius`；`MBCoverArtwork` 条件创建失败状态并按 `corner` remember 圆角；`MBCoverPlaceholder` 去掉每行 `clip` graphicsLayer，改用 `drawWithCache` 内 `drawRoundRect(brush, cornerRadius)` 绘制圆角渐变，并 remember label/文本样式/画刷。
- `UpdatesScreen.kt`：`UpdatesUiState` 增加 `channelsById`；新增 `UpdateRowUi` 预计算 meta/baseStatus/baseProgress/channelLabel/channelIconUrl；`historyEpisodes/visibleEpisodes` 显式 key remember；`LazyColumn` 使用 `pagedRows` + `contentType = "update-row"`；`formatUpdateDate` 接收 today/yesterday 并复用 `updateMonthDayFormatter`；删除未使用的 `channelIconUrl` helper。
- `FrameStatsMonitor.kt`：帧回调采样由 `ArrayList<Long>` 改为预分配 `LongArray(FRAME_BATCH) + sampleCount`；主线程只 `copyOf` + 清零，毫秒换算/排序/埋点留在 IO 协程。

### 2. 验证结果
- N204（与提交一致源码）：`:core:designsystem:testDebugUnitTest :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin --offline` → **BUILD SUCCESSFUL**（59s）；`:app:testDebugUnitTest :app:assembleRelease --offline -PversionPatch=20261218-001` → **BUILD SUCCESSFUL**（1m7s），签名包 `%TEMP%\mb_t06568-release.apk`，v2/v3 校验通过，versionName `1.0.0-20261218-001` / versionCode `261218001`，SHA-256 `F1616D7E69C23A176055C8236D342E54E7A966F237DBAFF793F42B3D56DA38B5`。
- G10 重放同一批源码改动：单测与 androidTest 编译 **BUILD SUCCESSFUL**（23m56s，冷缓存），release 构建完成并 v2/v3 签名通过；AVD `mb_clean_34`（Android 14/API 34，1080×2340，440dpi，无头软件 GPU）安装 release 后冷启动/引导/首页/更新页均正常；`AccessibilityT06568Test` **OK (9 tests)**（54.574s），`AcceptanceT06567Test#updatesCategoryFiltersCardsAndKeepsSelectedTab` **OK (1 test)**（14.269s）。
- N204 真机 Samsung SM-G9980 `R5CR716VVEM`（Android 15，120Hz，1440×3200，density override 640）中间对比：改前基线 2.14%/1.37%/1.41%；build4（placeholder 去 clip + drawRoundRect，on-device 循环）顶部 5-cycle 滑动 478/3（0.63%）、463/5（1.08%）、474/4（0.84%），合计 **12/1415 = 0.85%**；build2 混合场景 1263/20（1.58%，含 updates5 1.62%、profile3 0.28%、homepull 0）；禁用 overscroll（build3）与去 `MBUpdateCard` clip（build5）均无收益并回滚。测试期间设备 Thermalservice **Status 3（SEVERE）**、AP 温升最高 54.4°C 且被其他前台 App 使用，数据存在波动；种子库为临时注入 60 期节目，非真实后端缓存。

### 3. 当前结论与阻塞
- 代码优化、JVM 单测、androidTest 编译、release 构建签名与 NFR-02 仪器测试均通过；**T06568 暂不标记 `verified=true`，保持 `running`**：build7 在 N204 真机上的最终冷启动/缓存首帧/更新页掉帧复测尚未完成（N204 一度离线且 `adb devices` 无 Samsung 设备，重启 adb server 后仍为空），需真机恢复连接后补测并更新证据 `docs/design/evidence/T06568/verification.txt`。
