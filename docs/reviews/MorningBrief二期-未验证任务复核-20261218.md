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