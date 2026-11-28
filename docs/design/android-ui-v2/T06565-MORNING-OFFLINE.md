# T06565 晨间离线包（R2）

- MTask：`T06565` · `[PRD] 实现晨间离线包`
- 需求：AC-20 / REQ-016；需求矩阵 AC-49 / REQ-130
- PRD：`docs/prd/android-ui-v2/MorningBrief-Android-UI-V2-Final-PRD.md` 第 9.8 节
- 结论：设置、选单、门禁、调度、下载、清理、UI 已串通；模拟器真实执行 Worker 并落盘 6 条；报告末尾列出未覆盖项。

## 实现

**设置与数据**

- `SettingsDataStore` / `SettingsRepository` 新增 `morningOfflineEnabled`、`morningOfflineKeepDays`、`morningOfflineLastRunAt`、`morningOfflineLastSuccess`、`morningOfflineLastResult`、`morningOfflineEpisodeIds`。
- 默认关闭，保留天数默认 7；可选 3 / 7 / 14 天，统一由 `MORNING_OFFLINE_KEEP_DAY_OPTIONS` 约束。
- `recordMorningOfflineRun(...)` 统一记录时间、成功/失败、中文原因与本次纳入的节目 ID。

**选单**

- `MorningOfflineSelection.kt` 的今日速览与首页保持同一口径：只取今天、排除 Hero、按日期与更新时间倒序、同频道只留一条、最多 3 条。
- 继续收听优先沿用播放队列顺序，再按最近播放时间补齐；必须有真实进度且未听完，最多 3 条；与今日速览去重。
- 两类都要求存在可播放源；没有可下载内容时记录“今日暂无可下载的速览或续听内容”并成功结束。
- `retainMorningOfflineEpisodeIds(...)` 负责保留天数计算，无法解析日期的历史记录保守保留，避免误删。

**门禁与调度**

- `MorningOfflineGate.kt` 复核开关、网络、充电、`filesDir.usableSpace > 500MB`，失败时返回可直接展示的中文原因：
  - 离线包未启用：不重试，直接成功；
  - 网络不可用 / 未充电 / 空间不足：记录最近原因并 `Result.retry()`。
- `MorningOfflineSchedule.kt` 计算下一次本地 06:30 的初始延迟；已过 06:30 则顺延到次日。
- `MorningOfflineScheduler` 使用 `PeriodicWorkRequestBuilder<MorningOfflineWorker>(24, HOURS)`，唯一任务名 `morning-brief-morning-offline`，`KEEP` 策略，约束 `UNMETERED + REQUIRES_CHARGING`，指数退避 15 分钟。
- `MorningBriefApplication.onCreate` 按当前设置恢复或取消调度；设置页开关变更立即同步 WorkManager。

**下载与清理**

- `DownloadManager.downloadBatch(ids)` 串行复用既有单条下载的仅 Wi-Fi、配额、剩余空间校验，避免并发超卖，也不改变下载服务原有语义。
- Worker 先按保留天数删除过期离线包，再串行补齐未完成项；部分失败保留已成功内容，记录“已准备 X 条，Y 条失败：原因”并继续退避重试。
- 全部成功记录“已准备 N 条离线内容”，并把今日速览与续听 ID 一并写入设置。

**设置页**

- 原“晨间离线包（待接入）”占位替换为真实开关，副标题为“每日 06:30 · Wi-Fi + 充电 · 可用空间 >500MB”。
- 开启后显示保留天数 3 / 7 / 14 分段选择器，以及“最近一次”时间、结果与成功/失败状态；存储配额仍复用下载管理入口。

## 验证

| 项目 | 结果 | 证据 |
| --- | --- | --- |
| `:core:data:testDebugUnitTest` | `BUILD SUCCESSFUL in 20s`，11/11，0 失败 | 3 个 suite：Gate 4、Schedule 3、Selection 4 |
| `:app:assembleDebug` + `:app:assembleDebugAndroidTest` | `BUILD SUCCESSFUL in 3m 8s` | 最终 APK 含 WorkManager 与 Worker |
| `MorningOfflineWorkerTest` | 实机 `OK (1 test)` | 真实 Worker 下载 6 条并写入设置 |
| `MorningOfflineSettingsTest` | 实机 `OK (1 test)` | 开关、7→14 天、失败原因“存储空间不足…”与“失败”状态均可见 |
| 设备文件 | 6 个 `.bin`，均 640044 字节 | `evidence/t06565-db.txt` |
| SQLite | 6 条 `downloads=COMPLETED`、`error=NULL`；3 条 `positionMs=6000 / 20000 / completed=0` | DB + WAL 复制后查询，`evidence/t06565-db.txt` |
| 设置页 | 开关开启、保留 7 天、最近一次“成功 · 已准备 6 条”、存储 4MB / 2.0GB | `evidence/t06565-morning-offline.png` |
| JobScheduler | 唯一 Job，`CHARGING + TIMING_DELAY + CONNECTIVITY`，`Backoff 15m`，采集时 `Minimum latency +16h14m34s608ms`，指向次日设备本地 06:30 | `evidence/t06565-jobscheduler.txt` |

单测命令：

```powershell
cd D:\code\otherProjects\MorningBrief\apps\android
.\gradlew.bat --offline :core:data:testDebugUnitTest --tests 'com.morningbrief.core.data.MorningOffline*'
```

仪器测试命令：

```powershell
adb shell am instrument -w -e class com.morningbrief.app.MorningOfflineSettingsTest com.morningbrief.app.debug.test/androidx.test.runner.AndroidJUnitRunner
adb shell am instrument -w -e class com.morningbrief.app.MorningOfflineWorkerTest com.morningbrief.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

## 未覆盖与边界

1. **06:30 不是精确闹钟。** WorkManager 周期任务只保证“初始延迟指向次日 06:30 + 24h 周期”，Doze、电池优化、后台限制都可能让实际执行晚于 06:30。本次没有在模拟器等待 16 小时到点执行，只用 JobScheduler 注册与 Worker 实跑分别取证；若验收要求分钟级准时，应改用 `AlarmManager.setExactAndAllowWhileIdle` 并处理精确闹钟权限。
2. **存储不足未在真机压到 <500MB。** 500MB 门禁与中文原因由 `MorningOfflineGateTest` 覆盖，失败状态的设置页展示由 `MorningOfflineSettingsTest` 通过 Compose 断言覆盖；没有真实写满模拟器磁盘。
3. **模拟器网络被标记 `PARTIAL_CONNECTIVITY`。** Wi-Fi `AndroidWifi` 已连接且 IP 为 10.0.2.16，但系统未给 `VALIDATED`，采集时 JobScheduler 的 `CONNECTIVITY` 仍为 unsatisfied；生产环境已验证 Wi-Fi 不受此影响。本次 Worker 由 `TestListenableWorkerBuilder` 直接执行，下载仍走真实 Wi-Fi、真实配额与真实文件落盘。
4. **保留天数清理由单测覆盖。** `retentionDropsOnlyEpisodesOlderThanKeepDays` 验证边界日与未知 ID；没有在真机把日期回拨 3 天做端到端清理。
5. **时区。** 模拟器设备时区为 GMT；06:30 是设备本地时间。HKT 使用者的 06:30 需要设备时区正确，代码按 `ZonedDateTime.now()` 计算，不硬编码时区。
