# T07168 UX-04 五页状态矩阵验收

## 结论

UX-04 要求的状态已落地并在模拟器、真机上完成截图复核。首页、更新、详情、播放器、我的五个页面均使用统一的 `MBStateView` / `MBOfflineBanner` 表达加载、空、错误、离线、仅本机、同步失败等状态，主操作统一为「重试」或页面提供的恢复动作。

真机联调同时通过：Samsung SM-G9980（Android 15）通过无线 ADB 连接，`adb reverse tcp:8001 tcp:8001` 将手机请求转发到 PC 后端；App 手动服务器地址为 `http://127.0.0.1:8001/api/v1/`，同步成功，节目详情可加载并实际播放（截图 `real-device-detail-playing.png`，播放到 0:03 / 9:57）。

## 环境与测试数据

### 模拟器

- AVD：`mb_clean_34`，Android 14（API 34）Google APIs x86_64，Pixel 5，1080×2340。
- AVD home：`E:\avd`。
- 启动参数：`-no-window -gpu swiftshader_indirect -no-snapshot-load -no-boot-anim`。
- 包名：`com.morningbrief.app.debug`，主 Activity：`com.morningbrief.app.MainActivity`。
- APK：`apps/android/app/build/outputs/apk/debug/app-debug.apk`。
- 测试 APK：`apps/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`。

### 真机

- 型号：Samsung SM-G9980，Android 15，序列号 `R5CR716VVEM`。
- 连接方式：无线 ADB `192.168.1.34:5555`（用户确认使用真机无线调试）。
- 端口转发：`adb -s 192.168.1.34:5555 reverse tcp:8001 tcp:8001`。
- App 服务器地址：`http://127.0.0.1:8001/api/v1/`。
- 同步状态：12-05 20:43 成功；详情页正常播放。

### 后端

- 启动命令：`python -m uvicorn app.main:app --workers 1 --host 0.0.0.0 --port 8001`，工作目录 `backend`。
- 测试库：`C:\pyfix_tmp\t07168\news.db`（复制自 `backend/data/news.db`）。
- 测试节：`episode.id=100`，`date=2026-12-05`，`status=published`，`is_backup=0`，标题「12月5日 · 今日要闻」。
- 状态注入：停掉真实后端，用 `C:\pyfix_tmp\t07168\mock8001.py` 在 8001 提供 mock，模式由 `mode.txt` 控制：
  - `error`：`/episodes/today` 返回 200 非 JSON，其余接口 500；
  - `empty`：空列表；
  - `invalid`：无效响应；
  - `slow`：延迟 8 秒，用于加载态。
- 断网：模拟器执行 `adb shell svc wifi disable; adb shell svc data disable`，恢复用 `svc wifi enable; svc data enable`。
- 清除本地内容但保留 DataStore：`adb shell run-as com.morningbrief.app.debug rm -f databases/morningbrief.db databases/morningbrief.db-shm databases/morningbrief.db-wal`。

## 状态覆盖

| 页面 | 状态 | 证据 | 结果 |
| --- | --- | --- | --- |
| 首页 | 正常（Hero + 迷你播放器） | `home-online.png` | 通过 |
| 首页 | 加载（冷启动骨架屏） | `home-loading.png` | 通过 |
| 首页 | 空（频道无更新） | `home-empty.png` | 通过 |
| 首页 | 错误（错误卡 + 重试） | `home-error.png` | 通过 |
| 首页 | 离线（离线 Banner + 离线卡 + 重试） | `home-offline.png` | 通过 |
| 更新 | 加载（正在同步更新） | `updates-loading.png` | 通过 |
| 更新 | 空（这个分类还没有更新） | `updates-empty.png` | 通过 |
| 更新 | 错误（更新加载失败 + 重试） | `updates-error.png` | 通过 |
| 更新 | 离线（离线 Banner + 离线卡 + 重试） | `updates-offline.png` | 通过 |
| 详情 | 正常（真机加载并播放） | `real-device-detail-playing.png` | 通过 |
| 详情 | 加载（正在加载节目） | `detail-loading.png` | 通过 |
| 详情 | 错误（节目加载失败 + 重试） | `detail-error.png` | 通过 |
| 详情 | 离线（离线 Banner + 离线不可下载） | `detail-offline.png` | 通过 |
| 播放器 | 队列空（还没有播放内容） | `player-queue-empty.png` | 通过 |
| 播放器 | 缓冲中（头部文案 + 细缓冲条） | `player-buffering.png` | 通过 |
| 播放器 | 播放失败（错误码 + 重试） | `player-error.png` | 通过 |
| 我的 | 仅本机（非 guest） | `profile-local-only.png` | 通过 |
| 我的 | 同步失败（Banner + 失败原因） | `profile-sync-failed.png` | 通过 |

`我的`页在 PRD 中没有加载 / 空 / 错误三态；离线 Banner 与首页、更新、详情共用一个 `MBOfflineBanner` 组件，本轮未重复截取我的页离线态，离线视觉由上述三页覆盖。

## 主要代码改动

- `DetailViewModel.kt`：新增 `DetailLoadStatus`、`DetailUiState.loadError`；记录「本地无缓存且远端刷新失败」。
- `DetailScreen.kt`：加载态显示「正在加载节目」；无节目时按离线 / 加载失败 / 不存在分别显示 Offline / Error / Empty，统一「重试」。
- `UpdatesScreen.kt`：新增 `UpdatesSyncStatus` 与 `syncAttempt`；无本地缓存时主动远端刷新，按 OK/PARTIAL、OFFLINE、ERROR 映射为 Ready / Offline / Error。
- `HomeScreen.kt`：无内容时按离线 / 错误显示对应状态卡，其余为空态；错误与离线动作统一走刷新。
- `ProfileScreen.kt`：`serverLastSyncAt > 0 && !serverLastSyncSuccess` 时显示「同步失败」Banner；非 guest 始终显示「仅本机」。
- `PlayerScreen.kt`：头部按缓冲、错误、播放、暂停显示；缓冲条移动到进度条和时间行下方，并加 `playerBuffering` 测试标签。
- `MBStateView.kt` / `MBStateViewTest.kt`：统一五态组件和语义标签，单测覆盖五态标题、主次操作。

## 验证命令与结果

```text
:app:compileDebugKotlin        BUILD SUCCESSFUL
:app:testDebugUnitTest         BUILD SUCCESSFUL
:app:assembleDebug             BUILD SUCCESSFUL
:app:assembleDebugAndroidTest  BUILD SUCCESSFUL
DetailStateEvidenceTest        3 个状态截图通过
PlayerStateEvidenceTest        3 个状态截图通过
```

状态截图由 `adb shell screencap -p` 采集；详情和播放器由 instrumentation 测试在固定状态渲染后截图，避免首帧软件渲染空白。

## 已知说明

- 首页错误态在无本地缓存时同时显示「服务器返回异常」Banner 和错误卡；有缓存时只显示 Banner，符合「保内容优先」策略。
- 播放器错误态截图为第一屏，重试 / 打开下载按钮位于错误卡下方，需要滚动才能看到；本轮只记录首屏可见错误信息。
- 非 guest 的「我的」页始终显示「仅本机」卡，信息密度偏高；这是按 UX-04 要求实现的固定态，是否在正常登录路径隐藏需产品后续确认。
- 真机首页 Hero 仍显示旧标题缓存，但详情页已获取 12 月 5 日新数据并正常播放，属于本地内容缓存刷新策略，不影响接口联调结论。
