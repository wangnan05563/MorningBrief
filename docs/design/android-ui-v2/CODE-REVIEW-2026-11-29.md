# MorningBrief Android UI V2 会话代码走查

- 审查时间：2026-11-29
- 审查范围：本会话中完成并提交的 `T06557-T06573` Android 改动，重点覆盖 `T06562-T06572`
  - 首页今日速览 / 一键晨听 / 筛选：`16aa0a8`、`eb9277f`、`205a0c6`
  - 文稿跟随 / 逐句 seek：`c055f05`
  - 晨间离线包：`3616b37`
  - NFR-01/02 与设计系统：`a238794`
  - 下载状态语义：`11f9c3b`
  - 隐私政策与协议排版：`4216894`
  - 我的页与路由：T06557-T06561（本报告按当前源码复核，未逐条引用提交号）
- 方法：以当前工作树源码为主，对照各任务报告、PRD、现有测试与提交 diff 做静态走查；本报告不修改产品代码。
- 说明：`T06573` 为追溯性文档改动，无生产代码逻辑，未发现代码缺陷；`T06566/T06569/T06570` 主要是测试与证据，不单独列为生产问题。

## 0. 结论摘要

整体改动方向正确：数据层、播放器、首页、详情、设置、法律页的分层没有被破坏；`T06567` 已修复 `T06562` 留下的旧 Hero / 空态问题；`T06572` 的解析模型和仪器测试也可维护。现有报告中的单测、仪器测试和回归结果全部通过。

但本次走查发现 **3 类不能按“UI 已闭环”直接收口的问题**：

1. **隐私页“删除本地数据”不是闭环操作**：删除后可能被播放器和晨间离线 Worker 立刻写回；配对数据实际没删；服务端删除接口没有调用；页面文案却宣称会同步清理。
2. **晨间离线批量下载绕过了 `DownloadManager.jobs` 的并发控制**：用户在下载页取消/删除/重试时，Worker 的下载可能继续写文件并在删除后重新出现。
3. **NFR-01 的“48dp 触控已补齐”只覆盖了首页**：我的页 Tab、设置页主题/保留天数选择器、更新页搜索与 Tab、详情页倍速与进度条仍是小热区；胶囊导航的可视高度也从 PRD 的 32dp 变成 48dp。

此外还有晨听候选不跟随筛选、跨午夜日期不刷新、网络可用性判断不校验 `VALIDATED`、文稿时间轴首句前置高亮等边界问题。**当前不建议以“UI V2 全部完成”作为发布结论；至少应先处理 P0/P1，再重跑全量回归。** 发布级阻塞单 `T06382/T06383/T06385` 仍为 todo，这一点没有变化。

## 1. 高优先级问题

### H1. “删除本地数据”没有形成事务，数据会被回写，配对数据还删错了 key

**涉及代码**

- `apps/android/app/src/main/kotlin/com/morningbrief/app/LegalScreen.kt:275-285`
- `apps/android/core/player/src/main/kotlin/com/morningbrief/core/player/MediaPlaybackController.kt:346-358`、`:422-438`
- `apps/android/app/src/main/kotlin/com/morningbrief/app/PairingSync.kt:20`
- `apps/android/app/src/main/kotlin/com/morningbrief/app/MorningOfflineWorker.kt:68-146`
- `apps/android/core/datastore/src/main/kotlin/com/morningbrief/core/datastore/SettingsDataStore.kt:55-80`

**具体问题**

1. `LegalScreen` 只做了三件事：删除下载记录/文件、`database.clearAllTables()`、清三个 SharedPreferences。
2. 配对数据实际存放在 `getSharedPreferences("pairing", ...)`（`PairingSync.kt:20`），但删除代码清的是 `"pairing_local"`（`LegalScreen.kt:283`）。**配对码、对端快照、收藏/进度合并数据不会被删除**，但页面和隐私政策都宣称“配对信息已清除”。
3. 删除没有清 DataStore 中的 `deviceId`、`userJson`、`preferredChannelIds`、`morningOfflineEnabled`、`morningOfflineEpisodeIds` 等。至少 `deviceId/userJson` 属于用户/设备标识，不能留在“已删除”状态。
4. 删除没有先停止播放器。`MediaPlaybackController` 播放中每 5 秒调用 `persist()`，会向 `play_progress` 和队列表写入当前节目和队列；`clearAllTables()` 之后，下一轮 tick 又会把数据写回来。用户删除后仍能看到迷你播放器/进度，甚至重启后队列恢复。
5. 删除没有取消 `MorningOfflineScheduler` 的唯一周期任务，也没有取消正在运行的 `downloadBatch`。`morningOfflineEnabled` 仍为 true；次日 06:30（或当前正在运行的 Worker）会重新下载并写下载记录、`morningOfflineEpisodeIds`，删除结果被覆盖。
6. `LegalScreen` 使用 `rememberCoroutineScope()` 启动删除。用户点“确认删除”后立刻返回，页面销毁会取消协程，可能只删除了部分下载文件，`clearAllTables()` 没有执行，且没有错误提示。这不是一个可重入、可恢复的删除流程。
7. 页面文案写“已绑定账号的服务器数据通过服务端删除接口同步清理”，但整个删除块没有调用任何 `DELETE /api/v1/account/data` 或等价接口；当前也没有账号服务实现。**如果当前产品仍是本地 demo，这段文案属于超范围承诺；如果已有账号能力，则是明确的隐私功能缺失。**
8. 删除完成后提示“返回首页后会重新初始化 demo 内容”，但 `MorningBriefApp` 只在 `LaunchedEffect(settings?.introSeen)` 首次进入时调用 `DemoContent.seedIfEmpty`；删除后 `introSeen` 仍是 true，不会重新触发。实际需要重启进程才会重建，提示与实际行为不一致。

**触发场景**

- 正在播放节目时进入“我的 → 隐私 → 删除我的数据”并确认。
- 晨间离线 Worker 正在下载，或次日 06:30 仍保持 `morningOfflineEnabled=true`。
- 用户点确认后迅速返回首页或旋转屏幕。
- 已绑定账号用户期望删除服务端收藏/进度。

**影响**

隐私承诺失效，且用户会看到“删了又回来”的数据；这是数据完整性和合规问题，不是普通 UI 缺陷。

**修复建议**

1. 把删除抽成应用级 `DataDeletionUseCase`，用 `Application` 的 `appScope` 执行，不要用页面 `rememberCoroutineScope`。
2. 顺序改为：取消晨间 WorkManager → 取消并等待所有下载任务 → 停止/清空播放器队列 → 清 DataStore 个人字段 → 清 Room → 清正确的 SharedPreferences → 可选重建 demo。
3. `MediaPlaybackController` 增加 `clearQueue()`（或复用 `removeQueueItem` 把所有队列项逐条移除，最后 `player.stop()/clearMediaItems()`），确保 ticker 不再 `persist()`。
4. `DownloadManager` 增加 `deleteAllAndJoin()`：`jobs.values.forEach { it.cancelAndJoin() }`，再删文件/记录。
5. 清 `getSharedPreferences("pairing")`，不是 `"pairing_local"`；至少清 `deviceId`、`userJson`、`preferredChannelIds`、`morningOfflineEnabled`、`morningOfflineEpisodeIds`。是否保留主题/引导状态需产品明确。
6. 服务端删除接口未接入前，删除页面只能宣称“本机删除”；已绑定账号需要先调用接口，失败时明确提示“本地已删，服务端未完成”，不能静默成功。
7. 删除进行中禁用返回/按钮并显示进度；进程被杀后要有“上次删除未完成”的恢复或幂等重试机制。

参考结构（示意）：

```kotlin
// 应用级，不在页面 scope 内
suspend fun deleteAllLocalData(context: Context) = withContext(NonCancellable) {
    MorningOfflineScheduler.cancel(context)
    app.player.clearQueue()                    // 停止 ticker，不再 persist
    downloadManager.deleteAllAndJoin()         // cancelAndJoin 后再删文件
    settingsRepository.clearPersonalState()    // deviceId/userJson/preferred/morning...
    withContext(Dispatchers.IO) {
        database.clearAllTables()
        listOf("feedback_local", "local_comments", "pairing").forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
```

> 注意：`clearQueue()` 应在主线程操作 ExoPlayer；文件/数据库清理放 IO。不要用 `Dispatchers.IO` 直接调用 `player.removeQueueItem`。

### H2. `downloadBatch` 没有注册到 `jobs`，取消/删除/重试会和 Worker 下载并发

**涉及代码**

- `apps/android/core/data/src/main/kotlin/com/morningbrief/core/data/DownloadManager.kt:54-69`
- 同文件 `:71-89`（`pause()` / `delete()`）
- 同文件 `:122-150`（配额与预检）
- `apps/android/app/src/main/kotlin/com/morningbrief/app/MorningOfflineWorker.kt:123-146`

**具体问题**

`downloadBatch()` 直接在 `withContext(Dispatchers.IO)` 里串行调用 `download(id)`，没有把任务放进 `jobs` 映射：

- 用户在下载管理页点“取消下载/删除文件”时，`delete()` 里 `jobs.remove(id)` 为 null，无法取消正在运行的批量下载；文件被删后 Worker 仍可能继续写 `.part` 并最终保存 `COMPLETED` 记录。
- 用户点“重试下载”时，`enqueue()` 看到 `jobs[id]` 为空，会启动第二个 `download(id)`，与 Worker 同时写同一个 `.part`/目标文件。
- `pause()` 同样找不到任务，无法暂停晨间批量下载。
- `downloadBatch()` 的串行只发生在 Worker 内部，不能防止与 UI 的 `enqueue`/`delete` 并发；注释所说的“避免并发下载同时读取配额造成超卖”并不成立。

**触发场景**

- 06:30 Worker 正在下载 6 条离线内容，用户打开“下载管理”删除其中一条，或点重试。
- 数据删除时逐条 `downloadManager.delete()`，同时 Worker 还在批量下载。
- 快速连点重试/下载同一节目。

**影响**

文件损坏、下载记录“删除后复活”、配额超卖、Worker 误判成功/失败；与 H1 叠加会破坏“删除数据”的最终状态。

**修复建议**

为每个 `episodeId` 增加统一的 per-episode `Mutex`，并让 `downloadBatch/enqueue/delete/pause` 都走同一把锁；或者让 `downloadBatch` 为每条下载注册一个 child `Job`：

```kotlin
private val locks = ConcurrentHashMap<String, Mutex>()
private suspend fun withEpisodeLock(id: String, block: suspend () -> Unit) =
    locks.getOrPut(id) { Mutex() }.withLock { block() }

suspend fun downloadBatch(ids: List<String>): List<DownloadedEpisode> =
    withContext(Dispatchers.IO) {
        ids.distinct().mapNotNull { id ->
            withEpisodeLock(id) {
                val job = launch { download(id) }   // child job，可被 delete 取消
                jobs[id] = job
                try {
                    job.join()
                    repository.downloadRecord(id)?.toDownloadedEpisode()
                } finally {
                    jobs.remove(id, job)
                }
            }
        }
    }
```

`delete()` 必须 `cancelAndJoin()` 后再删文件；`download()` 在写 `COMPLETED` 前再执行一次 `currentCoroutineContext().ensureActive()`，防止取消后仍落完成记录。

### H3. NFR-01 的“48dp 触控已补齐”只覆盖首页，多个自定义控件仍不达标

**涉及代码**

| 位置 | 当前 | 问题 |
| --- | --- | --- |
| `ProfileScreen.kt:213-224` | Profile Tab `.height(40.dp)` | 点击区 40dp，低于 48 |
| `ProfileScreen.kt:302-314` | `ProfilePanelNote` 13sp 文本 + 上下 14dp | 实际约 46dp，未显式 48 |
| `SettingsScreen.kt:503-509` | 主题模式选择器 `clickable` + 8dp 上下内边距 | 实际约 25dp |
| `SettingsScreen.kt:556-562` | 晨间离线保留天数选择器 | 实际约 25dp，且没有 `selectable` 选中语义 |
| `UpdatesScreen.kt:403-407` | 搜索按钮 `.size(40.dp)` | 40dp |
| `UpdatesScreen.kt:582-590` | “频道更新 / 收听记录”Tab | 约 40dp |
| `UpdatesScreen.kt:622-626` | 分类 Tab | 约 31dp |
| `DetailScreen.kt:552-557` | 倍速胶囊 `.heightIn(min = 32.dp)` | 32dp |
| `DetailScreen.kt:576-579` | Slider `.height(28.dp)` | 28dp |
| `core/designsystem/MorningBriefComponents.kt:79-85` | 胶囊导航视觉高度 48dp | 违反 PRD 6.2 的 32dp 可视 + 48dp 热区 |

`AccessibilityT06568Test` 的 `homePrimaryClickTargetsMeet48Dp()` 只遍历 `HomeScreen` 的可点击节点；我的页、设置、更新、详情、法律页均未纳入。因此 T06568 的“全量补齐 48dp”结论目前证据不足。

**触发场景**

- TalkBack/大字体用户操作我的页 Tab、设置主题、晨间保留天数、更新页筛选、详情页倍速/进度条。
- 触屏用户在小热区反复点不中。

**影响**

NFR-01 验收不成立；对比度/字体做得再好，关键控件仍不可可靠操作。

**修复建议**

- 统一用“外层 48dp 可点击容器 + 内层 32/40dp 可视背景”，不要把可视高度直接设成 48dp。
- 对分段选择器优先复用 `MBChip`（已具备 48dp 热区）；保留数字选择器应使用 `selectable(role = Role.Tab)`，暴露选中态。
- `Slider`、倍速胶囊、搜索按钮显式 `heightIn(min = 48.dp)`，或依赖 Material 的 `minimumInteractiveComponentSize()`。
- 把 `AccessibilityT06568Test` 扩展到 Profile / Settings / Updates / Detail / Legal 的可点击节点；对“可视尺寸”和“热区尺寸”分别断言。
- 胶囊导航恢复 `Surface` 32dp 可视高度；通过外层 `Box(height = 48.dp)` 扩大热区，内部图标按钮使用 28–30dp 可视尺寸。

### H4. 胶囊导航把“热区 48dp”做成了“可视高度 48dp”，与 PRD 明确冲突

PRD 6.2 写的是“胶囊高度 32dp，内部按钮 28–30dp；实际热区通过父容器扩展到 48dp”（`MorningBrief-Android-UI-V2-PRD-v2.0-20261127.md:530`）。当前 `MBCapsuleNav` 的 `Surface` 直接使用 `capsuleTouch=48dp` 作为高度（`MorningBriefComponents.kt:79-85`），导致所有页面头部胶囊视觉高度从 32 变成 48，且 `MBIconButton` 固定 48dp，内部也没有 28–30dp 的可视按钮。结果是：

- 头部总高度由约 56dp 变为约 64dp，所有页面首屏内容下移；
- 视觉稿的胶囊比例被破坏；
- 48dp 要求靠“放大可视控件”达成，而不是“保持视觉尺寸、扩大热区”，不符合 PRD。

修复方向：`Surface` 恢复 `capsuleHeight=32dp`；外层的可点击区域用 48dp `Box` 包裹，点击/无障碍语义放在外层；内部图标保持 28–30dp 可视，热区由外层提供。若 Composable 约束导致 48dp 子项撑高父容器，应使用自定义布局/负偏移绘制，而不是改设计 token。

## 2. 中优先级问题

### M1. 晨听候选不跟随首页筛选，和 `todayCount/todayHasContent` 语义不一致

**涉及代码**

- `HomeViewModel.kt:108`：`filteredEpisodes` 用于 Hero、速览、频道区块、今日计数。
- `HomeViewModel.kt:117-125`：`morningCandidates` 却使用 `allEpisodes/allChannels`。
- `HomeViewModel.kt:146-147`：`todayHasContent/todayCount` 使用 `todayEpisodes`（已筛选）。
- `HomeScreen.kt:376-380`：卡片副标题直接显示 `count`。
- `MainScaffold.kt:204-209`：点击后把候选全部入队。

**触发场景**

首页切到“科技”或“我的偏爱”，当天只有 1 条科技节目；但一键晨听候选仍可能包含新闻、听书、英语，副标题显示“今日未听 4 条”，点击后播放跨频道内容。若用户切到“偏爱”且偏爱频道只有 1 个，候选仍按全部频道排序。

**影响**

筛选器语义被破坏，用户看到首页只显示科技，但一键晨听却播其他频道；这是可见的功能不一致，不是单纯产品口味。

**修复建议**

二选一，必须明确：

- 晨听是首页筛选的一部分：`buildMorningQueue(episodes = filteredEpisodes, channels = filteredChannels, ...)`，并补“科技筛选下候选只含科技”的测试。
- 晨听是全局晨间队列：卡片标题/副标题明确写“全部频道”，且不要受 `todayHasContent`（已筛选）控制，避免出现“筛选无今日内容但卡片仍显示全局候选”的组合。

另建议把空态文案改成：

```kotlin
count == 0 -> "今日暂无可加入的在线节目"
```

因为当前文案“今日节目已全部在队列或听过了”没有覆盖“全部已下载完成”和“无 playable source”的情况；而按 PRD 晨听确实排除已下载完成，用户全部下载后看到这句话是事实错误。

### M2. 网络可用性只查 INTERNET，不查 VALIDATED；非 Wi-Fi 被误标成“蜂窝”

**涉及代码**

- `NetworkState.kt:27-33`：`available = caps.hasCapability(INTERNET)`。
- `MorningOfflineWorker.kt:149-153`：同样只看 `INTERNET`。
- `DownloadManager.kt:298-301`：同样只看 `INTERNET`。
- `HomeScreen.kt:376-380` / `MainScaffold.kt` Toast：只用 `isWifi` 判断，非 Wi-Fi 就显示“蜂窝网络”。

**触发场景**

- 连接需要网页认证的酒店/公司 Wi-Fi（有 INTERNET 但未 VALIDATED）：首页认为在线，一键晨听可点，实际请求失败。
- 以太网、VPN、蓝牙网络：`isWifi=false`，界面却提示“蜂窝网络 · 仅加入队列”，并禁用自动播放。
- 下载过程中从 Wi-Fi 切到蜂窝：`DownloadManager` 只在 `download()` 开始时检查一次 `isUnmeteredNetwork()`，之后 `downloadHttp` 循环不再检查，可能继续消耗流量。

**影响**

离线提示不可信；晨听自动播放策略误判；仅 Wi-Fi 下载承诺在切网后失效，产生用户流量费用。

**修复建议**

```kotlin
available = caps.hasCapability(NET_CAPABILITY_INTERNET) &&
    caps.hasCapability(NET_CAPABILITY_VALIDATED)
```

同时把网络状态从单一 `isWifi` 扩展为 `isMetered/transport`，文案至少区分“非 Wi-Fi 网络”，不要一律称“蜂窝”。`DownloadManager.downloadHttp` 每处理一个 buffer 检查：

```kotlin
if (wifiOnlyDownload && !isUnmeteredNetwork()) {
    throw WifiPolicyException()
}
```

并映射为 `ERR_WIFI_REQUIRED`，保留 `.part` 供下次续传；在 `NetworkCallback.onCapabilitiesChanged` 中也刷新状态，而不是只依赖 2 秒轮询。

### M3. 文稿时间轴在首句开始前就高亮第一句

**涉及代码**

- `ScriptTimeline.kt:9-13`
- `ScriptTimelineTest.kt:20-27` 仅覆盖首句 `startMs=0`

**具体问题**

`if (positionMs <= cues.first().startMs) return 0` 把“早于第一句”也映射到索引 0。若节目有 6 秒片头/音乐，第一句实际从 6 秒开始，则 0–6 秒期间第一句会被标成“正在播放”。Demo 数据第一句从 0 开始，测试因此没有暴露。

另外 `cues.indexOfLast` 依赖 cue 已排序，但 `ContentRepository.decodeScriptCues` 反序列化后没有排序/校验；乱序数据会高亮错误句子。`ScriptCue.endMs` 也没有参与判断，句间长空白/结尾后仍会保持上一句。

**修复建议**

```kotlin
fun activeScriptCueIndex(cues: List<ScriptCue>, positionMs: Long): Int? {
    val ordered = cues.sortedBy { it.startMs }   // 最好在 decode 时排序，避免每帧排序
    if (ordered.isEmpty() || positionMs < ordered.first().startMs) return null
    return ordered.indexOfLast { it.startMs <= positionMs }.takeIf { it >= 0 }
}
```

如果产品要求“时间轴缺口保持上一句”，这可以保留；但“第一句之前”和“最后一句 `endMs` 之后”应明确返回 null 或保持末句，需要测试固定。补充用例：首句从 6s 开始、0s 时应为 null；乱序 cue；句间 gap。

### M4. 首页日期是 `LocalDate.now()` 静态取值，跨午夜不刷新

**涉及代码**

- `HomeViewModel.kt:109`：`today = LocalDate.now().toString()`。
- `HomeScreen.kt:538`：`HomeGreeting` 也直接使用 `LocalDate.now()`。
- `MorningQueue` 依赖传入的 `today`。

**触发场景**

用户 23:59 停留在首页（屏幕常亮/车载），00:00 后 `combine` 没有任何上游发射，`uiState` 仍是前一天的 `todayEpisodes/todayCount/todayHasContent`；页面继续显示昨天 Hero/速览，或错误进入昨日空态。测试在午夜附近也会因系统时钟产生非确定性。

**修复建议**

注入 `Clock` 或 `DateProvider`，并用一个只在新日期发射的 flow：

```kotlin
private val todayFlow = flow {
    while (currentCoroutineContext().isActive) {
        emit(LocalDate.now(clock))
        delay(Duration.between(LocalTime.now(clock), LocalTime.MIDNIGHT).toMillis() + 1_000)
    }
}.distinctUntilChanged()
```

`buildState` 接收 `today`；`HomeGreeting` 也不要自己调 `LocalDate.now()`，由 `HomeUiState` 提供 `todayLabel`。测试注入固定 `Clock`，覆盖跨午夜。

### M5. 我的页仍是硬编码演示数据，并出现与真实数据直接矛盾的状态

**涉及代码**

- `ProfileScreen.kt:269`：“尚未订阅听书类频道”。
- `ProfileScreen.kt:289`：“今日 4 条新声音已就绪”。
- `ProfileScreen.kt:563`：“已同步 11月27日 08:01”。
- `ProfileScreen.kt:580-586`：1450 分钟、42 频道、18 收藏、7 连续晨听。
- `DemoContent.kt:33-37`：`ch-books` 的 `subscribed=true`。

**触发场景**

- 默认 demo 数据下，`ch-books` 已订阅，但我的页显示“尚未订阅听书类频道”，与首页/频道页直接矛盾。
- 当前日期已到 11/29，页面仍显示“已同步 11月27日 08:01”，用户会理解为同步失败/数据过期。
- 用户实际收藏/进度变化后，Hero 统计不变化。

**影响**

页面看起来像实时状态但实际是静态样例；用户无法信任“已同步/未订阅”等状态。T06557 报告已说明统计是本地示例数据，但 `ProfilePanelNote` 的“未订阅”和同步时间没有持续标注，建议至少消除直接矛盾。

**修复建议**

为 `ProfileScreen` 传入 `AppSettings`、`channels`、`favorites`、`progress`，或抽 `ProfileViewModel`：

```kotlin
val hasAudiobook = channels.any { it.type == ChannelType.AUDIOBOOK && it.subscribed }
val syncLabel = settings.lastSyncAt
    .takeIf { it > 0L }
    ?.let { "已同步 " + formatSyncTime(it) }
    ?: "尚未同步"
```

统计若继续使用 demo，统一显示“示例数据”，并删除“已同步 11月27日”这类带绝对时间的伪实时文案；不要只给 Hero 加一个“示例数据”却让其他面板看起来是真实数据。

### M6. 法律页标题层级倒置，30dp 编号列在 200% 字体下会挤压

**涉及代码**

- `LegalScreen.kt:121-125`：文档 H1 使用 `titleMedium`（16sp）。
- `LegalScreen.kt:374` 左右：章节标题使用 `titleLarge`（20sp）。
- `LegalScreen.kt:341-343`：编号列 30dp。
- `LegalScreen.kt:350`：段落拼接 `append(' ')`。

**具体问题**

- 文档标题 16sp 小于章节标题 20sp，视觉上 H1 比 H2 小；`T06572` 报告称“层级清晰”，但代码与截图证据不一致。
- 编号列固定 30dp；正常字体下 `10.` 可以放下，200% 字体下两位数编号/intrinsic 宽度会超出，出现换行或与正文错位。
- `append(' ')` 在中文硬换行时会在句中插入空格；当前两份资产大多是单行段落，所以未暴露，但解析器不具备通用性。
- 列表续行（缩进换行）没有合并进前一个 Ordered/Bullet，而是变成独立 Paragraph；报告里的“列表续行与正文左缘对齐”并未在解析模型中实现。

**修复建议**

- 文档标题改为 `headlineSmall`（或至少 `titleLarge`），章节标题保持 `titleLarge`，保证 H1 > H2。
- 编号列改 `widthIn(min = 30.dp)`，允许两位数/大字体自然扩展；或使用 `SubcomposeLayout` 保证编号与正文基线。
- 段落合并按语言处理：CJK 相邻行不插空格，西文按 Markdown soft break 规则插空格；或直接保留换行并让 Text 自动换行。
- 解析时为每个列表项维护“续行 buffer”，在下一个编号/空行/标题前追加到同一 block。
- 增加 200% 字体下的 Legal 仪器测试，至少覆盖“10.”编号、长段落、章节标题尺寸关系。

### M7. 下载存储统计只算 COMPLETED，下载列表还会随进度更新反复重排

**涉及代码**

- `LibraryScreen.kt:83`：`completedBytes` 只统计 `COMPLETED`。
- `SettingsScreen.kt:90-92`：同样只统计完成记录。
- `LibraryScreen.kt:75-78`：按 `downloads()`（DAO `ORDER BY updatedAt DESC`）映射列表。
- `DownloadManager.kt:258-260`：每约 256KB 更新 `updatedAt`。

**具体问题**

- 正在下载/暂停的 `.part` 占用实际磁盘，但存储卡显示“已用”只含完成文件；用户看到 0MB 却磁盘在减少。
- `downloads()` 以 `updatedAt` 倒序；下载进度每 256KB 更新 `updatedAt`，该行会不断跳到列表顶部。多个下载同时进行时列表会抖动，用户点“删除/重试”容易点错。
- `download()` 计算配额时也只算 COMPLETED（`completedDownloadBytes()`），不把正在下载/暂停的 part 计入；两个并发任务可以同时通过配额检查，造成超卖。`downloadBatch` 的串行只解决了 Worker 内部，不解决 UI `enqueue` 并发（见 H2）。

**修复建议**

- 存储卡使用实际占用：`downloads.filter { it.state != "FAILED" }.sumOf { it.bytes }`，或在下载记录中冗余 `partBytes`；剩余空间按实际文件计算。
- 列表顺序增加稳定的 `createdAt`（或 `firstQueuedAt`），UI 按 `createdAt DESC` 排序；进度更新不改变顺序。
- 配额计算改为 `completed + inProgressBytes`，并与下载任务共用 per-episode 锁；或者维护配额预留（reservation），完成/失败后释放。
- 若产品坚持“配额只算已完成”，需要把“已用”文案改成“已完成音频”，不要把实际磁盘占用写成“已用”。

### M8. 晨间离线 Worker 对永久失败也 `Result.retry()`，会反复跑整个任务

**涉及代码**

- `MorningOfflineWorker.kt:128-146`

**具体问题**

`failed` 的判定是“状态不是 COMPLETED”，包括 `ERR_QUOTA`（配额已满）、`ERR_SPACE`（空间不足，Gate 只检查初始 500MB）、`ERR_HTTP_404`（内容下架）等永久错误。当前只要有一个失败就 `Result.retry()`：

- WorkManager 会按 15 分钟指数退避重跑，可能在当天上午反复下载，违背“每日 06:30”的设计；
- `ERR_QUOTA` 不会被用户调高配额自动解决，Worker 会持续消耗电量/网络；
- `downloadBatch` 没有前台服务，长下载接近 WorkManager 10 分钟执行上限时可能被系统停止，下一轮又从失败开始。

**修复建议**

- 把失败分成“可重试（网络/超时/临时 IO）”和“不可重试（配额/空间/404/无来源）”。
- 对永久失败返回 `Result.success()`，把失败原因写入 `morningOfflineLastResult`，等待下一次周期或用户手动触发；不要用 `Result.retry()` 处理结构性失败。
- 仅在 Gate 的网络/充电/空间条件失败时 `Result.retry()`；如果保留重试，限制重试次数并记录 `runAttemptCount`。
- 长批量下载考虑 `setForeground` 或每轮只处理 1–2 条，避免 10 分钟限制；至少在 Worker 中响应 `isStopped`。

### M9. 我的页 Hero 固定 252dp，200% 字体下统计区会被裁切/遮挡

**涉及代码**

- `ProfileScreen.kt:464-470`：`.height(252.dp)`。
- `ProfileScreen.kt:580-586`：四个统计项。
- `ProfileScreen.kt:631-644`：统计值 17sp、标签 8sp。
- `ProfileScreen.kt:590-615`：底部天际线 42dp 覆盖在内容上。

**具体问题**

252dp 固定高度 + 8sp 标签 + 42dp 天际线，在 200% 字体下没有自适应空间；统计区底部会被 252dp 边界裁切，或被天际线覆盖。`AccessibilityT06568Test` 的 200% 用例只覆盖首页 Hero，没有覆盖我的页 Hero；T06568 的“200% 关键页不截断”证据不足。

**修复建议**

- 把 `.height(252.dp)` 改为 `heightIn(min = 252.dp)`，让内容随字体增长；内容 Column 底部预留天际线高度，或让天际线只在字体缩放 ≤1.3 时显示。
- 8sp 标签至少提升到 `labelSmall`（约 11–12sp），200% 下也更容易读。
- 增加 Profile 页 200% 字体的 screenshot/布局断言，检查统计值可见、无重叠。

### M10. 首页“今日速览”/精选/继续收听没有互斥，可能重复展示同一节目

**涉及代码**

- `HomeScreen.kt:148-152`：`storyItems` 只排除 `hero`。
- `HomeViewModel.kt:112-116`：`briefs` 排除了 hero，但没有从 sections 排除。
- `HomeScreen.kt:299`：continue 卡片独立展示。

**具体问题**

`storyItems` 来自 `state.sections`，而 `state.briefs` 本身也是同一批 `filteredEpisodes`；因此同一个非 Hero 今日节目可以同时出现在“今日速览”“精选列表”和“继续收听”中。Demo 首页 4 条今日节目时，滚动到下方很容易看到重复卡片。除非产品明确要求“速览是精选的重复摘要”，否则这是信息冗余。

**修复建议**

在 HomeScreen 计算：

```kotlin
val excludedIds = buildSet {
    state.hero?.id?.let(::add)
    state.briefs.forEach { add(it.id) }
    continueEpisode?.id?.let(::add)
}
val storyItems = state.sections
    .flatMap { it.episodes }
    .distinctBy { it.id }
    .filterNot { it.id in excludedIds }
    .take(4)
```

并加一个“首页列表内 episode id 不重复”的测试。

## 3. 低优先级与规范性问题

1. **`HomeViewModel.filteredEpisodes` 每个 episode 都重新构造 channel id set**：`allEpisodes.filter { it.channelId in filteredChannels.map(...).toSet() }`，应把 `channelIds` 提出 lambda；数据量大时是 O(n*m) 分配。
2. **`HomeViewModel.sourceContext` 订阅完整 `downloads()`**：每次下载字节进度都会触发 `buildState`，首页排序/分组全部重算。建议 `.map { rows -> rows.filter { COMPLETED }.map { id }.toSet() }.distinctUntilChanged()`，并在 `LibraryScreen`/`UpdatesScreen` 中同样做派生去重。
3. **`LibraryScreen` 每行 `episodes.firstOrNull`、`downloads.firstOrNull`**：O(n*m)，可先 `associateBy`。
4. **`UpdatesScreen.resetFilters()` 只重置 category/sort，不重置 `view`**：在“收听记录”页点“全部更新”仍停留在历史视图，语义不完整；建议同时 `view = UpdateView.Feed`。
5. **`MorningOfflineSelection.retainMorningOfflineEpisodeIds` 对找不到 episode 的 ID 一律保留**：孤立 ID 与孤儿文件永远不会被清理；建议用 `createdAt/updatedAt` 加宽限，或显式记录 orphan 并在 N 天后删除。
6. **`MorningOfflineSelection` 与首页 filter 不一致**：注释写“TodayBriefsMatchHome”，但 Home Hero 已按 filter 收敛，Worker 仍用全量；若产品认为离线包是全局的，改注释/文案，不要声称与首页完全一致。
7. **`LegalScreen` 段落 `append(' ')`**：当前两份资产基本单行，暂无可见问题；但通用 Markdown 硬换行会破坏中文排版，建议按 CJK 不插空格。
8. **`MBCapsuleNav` 使用 `MBIconButton(size=48)`，PRD 要求内部 28–30**：与 H4 同源，修复时一并处理；同时检查 200% 字体下标题 `maxLines=1` 是否被 trailing 按钮挤成省略号。
9. **`MBSettingRow` 账户卡离线时仍可点击但 `onClick` 为空操作**：`SettingsScreen.kt:168` 只判断 `if (!offline)`；离线点击无反馈，建议禁用并暴露 disabled 语义或提示。
10. **测试基础设施**：
    - `LegalScreenUiTest.capture()` 写 MediaStore 前没有清理旧行；报告已记录“同名插入 `files._data UNIQUE`”，测试本身应负责清理。
    - `MorningOfflineWorkerTest` 修改 `morningOfflineEnabled`、删除全部下载记录，未在 `@After` 恢复，可能污染后续测试。
    - `LibraryDownloadsUiTest` 只断言存储卡文本包含 `1.0GB`，没有断言实际 usedBytes/进度/排序；测试不足以覆盖 M7。
    - `AccessibilityT06568Test` 只测首页，不能支撑 NFR-01 全量结论。

## 4. 测试与回归评估

已有证据显示：

- `T06572`：单测 46/46，Legal 仪器 1/1；
- `T06567`：`OK (33 tests)`；
- `T06569`：定向 7/7、动态色 5/5、全量 37/37；
- `T06568`：全量 37/37；
- `T06571`：单测 46/46、仪器 1/1；
- `T06563/T06565/T06566`：各自有仪器/Worker 证据。

这些测试能证明“主路径可运行”，但不能证明以下关键路径：

1. 删除本地数据后播放器/Worker/下载任务是否还会写回；
2. 晨间批量下载与 UI 取消/重试的并发；
3. 我的页/设置/更新/详情/法律页的 48dp 触控与 200% 字体；
4. 首页筛选态下晨听候选是否收敛；
5. 首句非 0 起点、空档、乱序 cue 的时间轴高亮；
6. 跨午夜日期刷新。

建议新增一组回归测试后再关闭本批：

- **DataDeletionTest**：播放中 + 启动 Worker + 删除 → 断言 `play_progress`、队列、下载表、pairing prefs、DataStore deviceId 为空；等待 10 秒再断言仍为空；WorkManager 查询无唯一任务。
- **DownloadConcurrencyTest**：`downloadBatch` 运行中调用 `delete`/`enqueue`，断言只有一个写入者、删除后记录不复活、`jobs` 最终为空。
- **48dp 全页扫描**：用 `hasClickAction()` 遍历 Profile/Settings/Updates/Detail/Legal，断言节点高度 ≥48dp；单独断言胶囊可视高度 32dp。
- **HomeFilterMorningTest**：科技筛选下 `morningCandidates` 只含科技；切换偏爱后只含偏爱频道。
- **ScriptLeadingGapTest**：首句 `startMs=6_000`，position=0 → null；position=6_000 → 0。
- **MidnightHomeTest**：注入可拨动的 `Clock`，跨 00:00 后 todayCount/hero/briefs 更新。
- **Legal200Test**：200% 字体下文档标题 > 章节标题、两位数编号不换行、长列表可滚动。

## 5. 优先级改进清单

### 高（建议发布前完成）

1. 重写“删除我的数据”为应用级事务：停播放器、取消 Worker、cancelAndJoin 下载、清正确 DataStore/pairing、Room、再重建 demo；服务端接口未接入就改文案。
2. 给 `downloadBatch` 加 per-episode 锁/Job 注册，`delete/pause/enqueue` 统一走锁并用 `cancelAndJoin`；验证删除后不复活。
3. 全页补齐 48dp 热区，修复胶囊导航 32dp 可视 + 48dp 热区；扩展 NFR 测试到 Profile/Settings/Updates/Detail/Legal。
4. 明确晨听是否跟随筛选；在当前 `todayHasContent` 已按筛选的前提下，建议候选也用 `filteredEpisodes/filteredChannels`，并修正空态文案。

### 中（建议本迭代修复）

5. `NetworkStatus` 加 `VALIDATED`，区分非 Wi-Fi；`DownloadManager.downloadHttp` 每 buffer 复查仅 Wi-Fi/不计费网络。
6. `ScriptTimeline` 首句前返回 null、cue 排序、明确 `endMs` 语义；补前置空档测试。
7. 注入 `Clock/DateProvider`，首页跨午夜刷新；去掉 UI 直接 `LocalDate.now()`。
8. 我的页真实数据或统一示例标注：修“未订阅听书”与 `ch-books` 矛盾、静态同步时间、200% Hero 裁切。
9. 法律页 H1 字号大于章节标题；编号列 `widthIn(min=30)`；补 200% 法律页测试。
10. 下载存储统计纳入进行中字节；列表按稳定 `createdAt` 排序；配额纳入进行中/预留，避免并发超卖。
11. 晨间 Worker 永久失败不 `retry`；长任务考虑前台服务/分批；Gate 与 `VALIDATED` 对齐。
12. 首页速览/精选/继续收听去重。

### 低（可排后续）

13. `filteredEpisodes` 提前计算 channel set；`sourceContext`/`downloads` 派生 `distinctUntilChanged`；Library 用 `associateBy`。
14. `UpdatesScreen.resetFilters()` 同时回到 Feed；清理 `UpdatesScreenState` 的全局可变状态或明确测试重置。
15. `retainMorningOfflineEpisodeIds` 处理 orphan/过期；`MorningOfflineSelection` 注释与首页 filter 对齐。
16. `LegalScreen` 中文段落拼接、列表续行解析；`MBSettingRow` 离线账户卡禁用反馈。
17. 测试清理：Legal/Library 截图 MediaStore 旧行、Worker 测试恢复 settings、补充存储/排序断言。

## 6. 整体评价

- **代码结构**：整体仍保持 feature/core 分层；`HomeUiState`、`MorningQueue`、`ScriptTimeline` 等纯函数易测；`T06567` 对 Hero/空态的修复是正确的。
- **功能完整度**：视觉与 AC 主路径覆盖较好，报告/截图/测试证据齐全；但“隐私删除”和“下载并发”是数据一致性缺陷，不能按 UI 验收口径关闭。
- **规范与可读性**：命名总体清晰；主要问题是自定义控件绕过设计系统（48dp/selected 语义）、法律解析器缺少通用 Markdown 边界、首页日期/筛选作用域不统一。
- **发布结论**：**不建议将本批直接标记为可发布。** 先完成高优先级 1–4 项，再重跑单测 + 全量仪器 + 真机/性能/稳定性。`T06382` 已补 Samsung 真机启动基线，但 AC-11 起播/功耗/中端机覆盖仍未闭环；`T06383/T06385` 仍为 todo。中优先级 5–12 建议同迭代收敛，避免把数据/无障碍债务带到发布后。

---

审查依据：当前 `D:\code\otherProjects\MorningBrief\apps\android` 源码、`docs/design/android-ui-v2` 下保留的验收与追溯文档及 `evidence/`、`docs/product/android-ui-v2/MorningBrief-Android-UI-V2-PRD-v2.0-20261127.md`。报告主体记录审查时状态；第 7 节记录审查后的修复、验证与提交。所有行号为审查时工作树近似位置。

## 7. 本轮修复状态（2026-11-29）

本轮完成 H1–H4 与 M1–M10，代码已落盘并通过编译与真机回归：

- **H1 本地数据删除**：新增 `LocalDataDeletion` 应用级事务，按“取消晨间调度 → 主线程清播放器 → cancel/join 下载 → 清 token/DataStore/四个 SharedPreferences → 最后清 Room”执行；`LegalScreen` 改为调用 `Application.deleteLocalData()`，并修正 `pairing` key、结果提示与隐私文案。删除过程中启动恢复队列/自动下载协程也会先取消。
- **H2 下载并发**：`DownloadManager` 增加 per-episode `Mutex`，`enqueue/downloadBatch` 统一注册 `jobs` 并便于 `pause/delete` cancel/join；新增 `deleteAllAndJoin()`；下载中每 64KB 复查仅 Wi-Fi，切换网络映射 `ERR_WIFI_REQUIRED`。
- **H3 48dp 触控**：我的页 Tab、设置页主题/保留天数、更新页搜索与 Tab、详情页倍速与进度条均改为“外层 ≥48dp 热区 + 内层原视觉”；法律页标题提升为 `headlineSmall`、编号列 `widthIn(min=30.dp)`、增加顶部留白。
- **H4 胶囊导航**：恢复到 32dp 可视胶囊 + 48dp 外层热区，新增 `capsule-nav-pill` 语义节点并补 `AccessibilityT06568Test` 断言；背景层使用 `matchParentSize`，不参与父容器测量，避免挤压标题。
- **M1 晨听跟随筛选**：`buildMorningQueue` 改用 `filteredEpisodes/filteredChannels`；晨听空态改为“今日暂无可加入的在线节目”，并补频道筛选断言。
- **M2 网络可用性**：`NetworkState`、`MorningOfflineWorker`、`DownloadManager` 统一要求 `NET_CAPABILITY_INTERNET && NET_CAPABILITY_VALIDATED`，并监听 `onCapabilitiesChanged`；所有“蜂窝网络”文案改为“非 Wi‑Fi 网络”。
- **M3 文稿时间轴**：`activeScriptCueIndex` 先按 `startMs` 排序；播放位置早于首句时返回 `null`，不再提前高亮；新增首句前/乱序 cue 单测。
- **M4 跨午夜日期**：`HomeViewModel` 注入 `Clock`，用 `todayFlow` 在日期变化时发射并 `delay` 到下一午夜；`HomeUiState.todayLabel` 由状态驱动，`HomeGreeting` 不再自己取 `LocalDate.now()`；日期流抽为 `homeTodayFlow`，新增假 Clock + 虚拟时间的跨午夜单测。
- **M5 我的页真实数据**：听书订阅、今日新增、同步时间、收听分钟、订阅频道数、收藏数、晨间模式均接入 `settings/channels/episodes/progress/favorites`；汇总逻辑抽为 `buildProfileLocalSummary` 并用固定时区单测同步时间/今日新增；周报明确标为“示例周报 · 占位”，不再冒充实测。
- **M6 法律页解析**：列表项后的非空行作为续行合并；中文硬换行直接相连、西文按词补空格、右行标点前不补空格，消除 CJK 段落被插空格与编号断裂；解析器抽为独立 `LegalDocumentParser.kt`，新增续行/中英文/标点单测。
- **M7 下载统计与配额**：存储统计改为所有下载记录 `sumOf { bytes }`（含 `.part`）；新增 `updateDownloadProgress`，进度回调不再刷新 `updatedAt`；下载实体新增 `createdAt`（Room V5 迁移 4→5），列表按 `createdAt DESC, episodeId ASC` 稳定排序；`quotaMutex` 把配额检查与 DOWNLOADING 占位写入原子化，并按“已完成 + 其他预留 + 当前 bytes”计算，避免并发超卖；配额公式与 DAO 排序均有单测。
- **M8 永久失败重试**：`MorningOfflineWorker` 仅在存在可重试错误时 `Result.retry()`；全部为 `ERR_QUOTA/ERR_SPACE/ERR_HTTP_404` 时返回 `Result.success()`，失败原因保留在 `morningOfflineLastResult`；永久失败判定抽到 core:data 并覆盖空/未知错误码单测。
- **M9 Hero 200% 字体**：Hero 由固定 `252dp` 改为 `heightIn(min = 252.dp)`，内容随字体撑高并预留底部天际线空间；统计标签 8sp → 11sp；新增 200% 字体不遮挡断言。
- **M10 首页列表去重**：`storyItems` 统一排除 hero、briefs、continueEpisode 后再取 4，补 `home-story-*` 测试标记；测试用重复 key 会崩溃的构造验证去重。

验证结果：

- `:app:compileDebugKotlin`、`:app:compileDebugAndroidTestKotlin` 通过；
- 单元测试 **36/36** 通过：core:data 19（含配额公式 3、永久失败判定 4）、core:database 8（含稳定排序与 V5 迁移）、app 5（法律解析 3、我的页汇总 2）、feature:home 4（跨午夜日期流 1）；
- `ScriptTimelineTest` 5/5 通过（含首句前不亮、乱序 cue 排序）；
- 真机 `SM-G9980` 本轮 31/31 通过：`ProfileScreenTest` 5、`HomeMorningListenUiTest` 4、`HomeFlowTest` 5、`AcceptanceT06567Test` 3、`AccessibilityT06568Test` 5、`LegalScreenUiTest` 1、`SettingsScreenTest` 2、`DetailScreenTest` 6；
- `AcceptanceT06567Test` 因 M10 去重后原 fixture 只剩 continue 一条、精选区被正确隐藏，已补一条独立 story，断言恢复通过。

构建排障备注：本轮一度出现 `core:data` 顶层函数/常量在 `:app:compileDebugKotlin` 中 unresolved，但 classpath jar 内字节码存在。根因是 Gradle build cache 恢复了旧的 Kotlin 增量编译产物（`.kotlin_module` 元数据不完整）；仅删模块增量缓存仍会 `FROM-CACHE`，必须同时 `--no-build-cache` 重编译 `core:data` 与 `feature:home`。不是源码缺失，后续遇到同类现象按此处理。

提交记录：`ebdfe67` M3、`235e7ac` M6、`a9163f3` M5/M9、`e876b4b` M7/M2、`68cd948` M2/M8、`87c64a4` M1/M4/M10。

补充验证提交：`9ad2296` M4 跨午夜、`88dde7a` M6 解析单测、`83c8264` M5 汇总单测、`994cdcc` M8 永久失败单测、`ef4156f` M7 稳定排序/V5 迁移/配额单测。

### 7.1 三项验证债补充闭环（2026-11-29 晚）

- **H1 `DataDeletionTest`（2/2）**：用隔离 `Context` 构造独立 `AppDataContainer`，播放器替换为只记录 `clearQueue` 的 fake；种入集/进度/收藏/下载记录/`.part`/legal、隐私、主题、intro、userJson、晨间与同步设置，经 `MorningBriefApplication.runLocalDataDeletion` 调用 `LocalDataDeletion.deleteAll()` 后断言业务表、下载记录、队列、临时文件与反馈草稿清空，隐私同意、`themeMode="dark"`、`introSeen` 保留，`userJson=null`、`morningOfflineEnabled=false`、`lastSyncAt=0`、`deviceId` 清空，播放器队列被清；删除前调度晨间唯一任务，删除后轮询断言无 `ENQUEUED/RUNNING/BLOCKED`。第二个用例在删除块挂起时取消调用方，断言 `NonCancellable` 块仍执行完成。生产入口仅抽出 `runLocalDataDeletion` 以允许注入隔离事务，页面仍走原 `deleteLocalData()`。
- **H2 `DownloadConcurrencyTest`（2/2）**：`SlowHttpServer` 以本机 2MB、8KB/块、30ms 间隔承接真实 `DownloadManager`；用例覆盖“批量下载中 delete 后 batch 为空、记录 null、`isActive=false` 且 300ms 不复活”和“删除后 enqueue 再 delete 仍不复活”。首跑暴露 `downloadBatch` 在 `job.join()` 后读记录与 `delete` 删记录的瞬时快照竞态；`DownloadManager` 增加 `deletedEpisodes` 墓碑（delete 先登记、batch join 后查墓碑、enqueue/重新下载清除），修复后 2/2。debug 清单仅新增明文 HTTP 网络安全配置，release 未改。
- **48dp 全页扫描（新增 4 项，`AccessibilityT06568Test` 9/9）**：`assertAllClickTargetsMeet48Dp(page)` 用 `hasClickAction()` 校验节点高度 ≥48dp；通用 `assertScrollablePageClickTargetsMeet48Dp` 通过 `VerticalScrollAxisRange + ScrollBy` 逐屏扫描，Settings/Detail/Library 强制要求至少滚动一次。资料库用隔离容器种入 10 条下载记录。首轮暴露设置 Switch 52×32dp、资料库返回 40dp、详情分享 32dp；滚动扫描又暴露资料库下载项「详情」「删除文件」两个 40dp 按钮，分别以 `Switch.height(48.dp)`、`TextButton.heightIn(min=48.dp)` 修复。Profile 当前内容一屏内、无屏幕外节点，故不强制滚动。

验证结果：

- 10 类 instrumentation **39/39** 通过（24.029s）：Profile 5、HomeMorningListen 4、HomeFlow 5、Acceptance 3、Accessibility 9、Legal 1、Settings 2、Detail 6、DataDeletion 2、DownloadConcurrency 2；
- `DownloadManager`、应用级删除入口与 UI 热区改动后 36 项单测重跑 **36/36** 通过：core:data 19、core:database 8、app 5、feature:home 4。

提交记录：`e1e230c` H1 数据删除测试、`da13ac6` H2 并发下载测试与墓碑修复、`9750016` 48dp 热区与全页扫描、`c273de2` H1 应用级 `NonCancellable`/WorkManager 覆盖、`15cf0c5` 48dp 滚动扫描与资料库列表热区。

三项验证债已闭环：H1 数据仍走隔离容器以避免清空真机，但应用级入口、`NonCancellable`、维护协程取消与 WorkManager 唯一任务取消均已实测；48dp 对存在溢出的 Settings/Detail/Library 已覆盖屏幕外节点。性能已补 T06382 真机启动基线（AC-11 未闭环），稳定性与发布检查单（`T06383/T06385`）仍为 todo。

### 7.2 T06382 真机启动基线（2026-11-29 晚）

- **产物**：以 `7c65a28` 重建 release APK/AAB；APK 3.237 MiB、SHA-256 `32DFEBAF...B38CE1`，AAB 6.569 MiB、SHA-256 `79506979...EEF56`；v2 签名、16KB 对齐、包名/版本/minSdk/targetSdk 均通过，`verify-apk.ps1` 退出 0。
- **设备**：Samsung SM-G9980 / Android 15 / API 35 / 1440×3200；属于旗舰机，不是 PRD 要求的“中端机”。动画缩放均为 0，电池 100% 充电状态。
- **启动**：冷启动 20 次 P50 183ms / P90 191ms / P95 195ms；温启动 20 次 P50 87ms / P90 102ms / P95 105ms；热启动 20 次 P50 62ms / P90 70ms / P95 81ms。全部为 `am start -W` 的 `TotalTime`，非 Macrobenchmark 帧指标。
- **结论**：AC-08 包体合规通过；AC-11 仅完成该旗舰机的启动维度，起播延迟、1 小时后台播放耗电、8 小时待机耗电、Android 8/12 多厂商代表机与中端机 P90 均未测，T06382 继续保持 `todo / verified=false`。
- **证据**：`docs/design/android-ui-v2/T06382-PERF-BASELINE.md` 与 `evidence/t06382-*`（冷/温/热启动 CSV、汇总 JSON、设备环境、签名/对齐/清单原始输出）。构建日志 `E:\t06382-build-20261129.log`。
- **后续**：T06383 的 7×24 稳定性窗口仍未启动；T06385 检查单已按新 APK/AAB 与 Samsung 真机安装/启动结果更新（`docs/store/android/release-checklist-261126001.md`、`README.md`），但仍因播放/下载、1 小时后台、多厂商真机、真实更新源、公网隐私 URL、商店后台与值班签字保持未全绿。
