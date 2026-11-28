# T06563 一键晨听实现报告

关联任务：`T06563` / AC-18（矩阵 AC-47）/ REQ-016（矩阵 REQ-130）

## 1. 范围与目标

按 PRD `MorningBrief-Android-UI-V2-Final-PRD.md` §9.2 N2 实现：

- 首页在“今日速览”与“继续收听”之间加入“一键晨听”白卡；
- 今日未听、未下载完成、有可播源的节目，按频道优先级 + 发布时间排序，最多 5 条；
- 已在队列中的节目去重；
- 蜂窝网络且开启“仅 Wi-Fi 自动播放”时，只入队、不自动播；
- 不改变现有队列服务，不跳到详情页，保持首页 + 迷你播放器的连续体验。

## 2. 实现

### 2.1 选单算法

新增 `D:\code\otherProjects\MorningBrief\apps\android\feature\home\src\main\kotlin\com\morningbrief\feature\home\MorningQueue.kt`：

- `buildMorningQueue` 只保留 `date == today`；
- 过滤已在队列 `queueIds` 的节目；
- 过滤 `completed=true` 或 `positionMs>0` 的已听节目；
- 过滤已下载完成（`state == "COMPLETED"`）的节目；
- 过滤无 `audioUrl` 且无 `hlsUrl` 的节目；
- 按 id 去重；
- 频道优先级：偏爱频道优先，其余按频道列表顺序；同频道按发布时间、更新时间倒序；
- `take(5)`。

说明：PRD 未规定“频道优先级”的明确定义，本单采用项目既有“偏爱频道优先”的语义；今日焦点节目若未听、未下载，也属于“今日未听”，不额外剔除。

### 2.2 状态组合与 Wi-Fi 策略

`HomeViewModel.kt`：

- `HomeUiState` 增加 `morningCandidates`、`todayHasContent`、`wifiOnlyAutoplay`；
- 因 Kotlin `combine` 只有 2–5 个 typed overload，先用 `combine(downloads, queueIds, filter)` 组成 `sourceContext`，再与 episodes、channels、progress、settings 组合，避免 6 源编译失败。

`MorningQueue.kt` 同时提供：

```kotlin
fun shouldAutoPlayMorningListen(isWifi: Boolean, wifiOnlyAutoplay: Boolean): Boolean =
    isWifi || !wifiOnlyAutoplay
```

### 2.3 首页卡片

`HomeScreen.kt` 新增 `MorningListenCard`：

- 位置：速览卡之后、继续收听之前；`todayHasContent` 为真时展示；
- 太阳图标 + “一键晨听”标题 + 状态副标题 + “生成队列 / 暂无节目”胶囊；
- 副标题优先级：离线 > 候选为空 > 蜂窝且仅 Wi-Fi 自动播放 > 正常候选数；
- 标签 `home-morning-listen`；
- 离线或候选为空时禁用并降低透明度。

### 2.4 网络状态与入队

`NetworkState.kt` 从单一 `Boolean` 重构为 `NetworkStatus(available, isWifi)`，`rememberNetworkStatus()` 同时提供网络可用与 Wi-Fi 传输状态。

`MainScaffold.kt` 的 `onMorningListen`：

- 读取当前播放器队列 id 集合，二次过滤重复；
- 逐条 `player.enqueue`；
- 策略允许自动播放时定位第一条新节目并 `player.playAt(index)`；
- Toast 三种结果：“已开始晨听 · 加入 N 条”“已加入队列 N 条 · 蜂窝网络下未自动播放”“今日节目已在队列中”；
- 不导航到详情，保持首页和迷你播放器。

## 3. 测试

### 3.1 单元测试

`MorningQueueTest.kt`（feature:home）：

1. `buildsAtMostFiveUniqueUnheardUndownloadedEpisodes`
2. `preferredChannelsLeadTheQueue`
3. `cellularWithWifiOnlyAutoplayEnqueuesWithoutPlaying`

结果：`tests=3 failures=0 errors=0 skipped=0`，XML 见 `apps/android/feature/home/build/test-results/testDebugUnitTest/TEST-com.morningbrief.feature.home.MorningQueueTest.xml`。

### 3.2 仪器测试

新增 `HomeMorningListenUiTest.kt`，覆盖：

- 蜂窝 + 仅 Wi-Fi：点击回传候选，`autoPlay=false`；
- Wi-Fi：副标题显示“今日未听 2 条 · 最多加入 5 条”，点击回传 `autoPlay=true`；
- 候选为空：卡片禁用、显示“今日节目已全部在队列或听过了 / 暂无节目”，点击不触发回调。

`HomeFlowTest.morningQueueExcludesHeardDownloadedAndQueuedEpisodes` 断言：不超过 5 条、id 不重复、均为今日、不与队列重复、不含已听/已下载完成节目。

构建与测试：

- `:feature:home:testDebugUnitTest --tests '*MorningQueueTest' :app:assembleDebugAndroidTest` → `BUILD SUCCESSFUL in 52s`；
- 定向 `HomeMorningListenUiTest` → 3/3 通过；
- 全量 `:app:connectedDebugAndroidTest` → 23/23 通过，`BUILD SUCCESSFUL in 2m 16s`。

> 过程中发现初次 UI 测试把 `HomeScreen` 置于无 Hero、无 sections 的“空态”，晨听卡在 `hasContent=false` 分支不渲染，导致 `performScrollToNode` 找不到节点；补 Hero 后 3/3 通过。这是测试夹具问题，不是产品缺陷。

## 4. 实机验证

设备：`hud1080_small` AVD，Android 14，1920×1080；网络 3G，`isWifi=false`；默认 `wifiOnlyAutoplay=true`。

### 4.1 蜂窝 + 仅 Wi-Fi 自动播放（默认）

- 首页速览下方可见“一键晨听”，副标题“蜂窝网络 · 仅加入队列，不自动播放”，尾部“生成队列”；
- 点击后 Toast：“已加入队列 4 条 · 蜂窝网络下未自动播放”；
- 迷你播放器显示“已暂停 · 0:00 / 0:20”，未切到新节目；
- Room `queue_items` 4 条，顺序 `ep-news-today`、`ep-books-today`、`ep-tech-today`、`ep-english-today`；`play_progress` 仅 `ep-news-today` 位置 0，未播放。

证据：

- `docs/design/android-ui-v2/evidence/t06563-morning-card-cellular.png`
- `docs/design/android-ui-v2/evidence/t06563-morning-queued-cellular.png`
- `docs/design/android-ui-v2/evidence/t06563-morning-paused.png`

### 4.2 关闭“仅 Wi-Fi 自动播放”（蜂窝下允许自动播）

- 设置 → 播放 → 关闭“仅 Wi-Fi 自动播放”；
- 首页卡片副标题变为“今日未听 4 条 · 最多加入 5 条”；
- 点击后 Toast：“已开始晨听 · 加入 4 条”，迷你播放器“正在播放”，4 秒后进度从 `0:00` 推进到 `0:05`；
- Room `queue_items` 仍为 4 条且 id 不重复；`play_progress` 记录播放位置，证明真实播放而非仅 UI 态。

证据：

- `docs/design/android-ui-v2/evidence/t06563-morning-card-autoplay.png`
- `docs/design/android-ui-v2/evidence/t06563-morning-autoplay.png`
- `docs/design/android-ui-v2/evidence/t06563-morning-playing.png`

## 5. 已知边界

- 模拟器无可用 Wi-Fi，Wi-Fi 自动播分支由单元测试 `shouldAutoPlayMorningListen` + Compose UI 测试覆盖；蜂窝下关闭“仅 Wi-Fi 自动播放”已在实机证明真实播放。
- 演示音频 `asset:///demo_tone.wav` 实际时长 20 秒，节目元数据时长为 25–30 分钟，故迷你播放器总时长显示 0:20；这是种子数据音源限制，不是队列逻辑问题。
- 本次未改队列服务、未改下载语义；晨间离线包、听读同步在后续单处理。

## 6. 结论

AC-18 的三项验收均已闭环：≥2 条未听可生成队列（实机 4 条）、蜂窝遵循 Wi-Fi 策略（默认只入队，关闭仅 Wi-Fi 后自动播）、重复节目去重（Room 与 UI 双层断言）。全量 23/23 仪器测试通过。
