# T06564 听读同步实现报告

关联任务：`T06564` / AC-19（矩阵 AC-48）/ REQ-016（矩阵 REQ-130）

## 1. 范围与目标

按 PRD `MorningBrief-Android-UI-V2-Final-PRD.md` 与 Final Demo 的文稿 Tab 实现：

- 节目有逐句时间轴时，文稿卡片显示“跟随播放”开关，默认关闭；
- 开启后按播放位置高亮当前句，位置变化在 300ms 内反映到 UI；
- 点击任意一句跳转到该句起点；若当前不是本节目或已暂停，先切到本节目/恢复播放，再执行跳转；
- 无时间轴时只显示静态文稿并隐藏跟随开关，不按字数或时长臆造时间轴；
- 不改变既有文稿数据与生产口径，不扩展本期范围外功能。

## 2. 实现

### 2.1 数据模型与存储

`apps/android/core/model/src/main/kotlin/com/morningbrief/core/model/ContentModels.kt`

- 新增 `ScriptCue(text, startMs, endMs)`，区间为 `[startMs, endMs)`；
- `Episode` 增加 `scriptCues: List<ScriptCue> = emptyList()`，空列表明确表示“无时间轴”。

`apps/android/core/data/src/main/kotlin/com/morningbrief/core/data/ContentRepository.kt`

- 新增 `encodeScriptCues/decodeScriptCues`，使用 U+001F 分隔字段、U+001E 分隔行；
- 只写入合法 cue（非空文本、`endMs > startMs`、`startMs >= 0`），坏数据解码时丢弃；
- 既有 `script` 字段及段落编码保持不变，听读同步不改文稿原文。

`apps/android/core/database/src/main/kotlin/com/morningbrief/core/database/`

- `EpisodeEntity` 增加 `scriptCues` 文本列，默认空串；
- Room 版本从 3 升到 4，新增 `MIGRATION_3_4`：
  `ALTER TABLE episodes ADD COLUMN scriptCues TEXT NOT NULL DEFAULT ''`；
- 生成 `schemas/com.morningbrief.core.database.MorningBriefDatabase/4.json`；
- 老缓存升级后 `scriptCues` 为空，详情页自动回退到“静态文稿 + 无跟随开关”，不会崩溃或伪造时间轴。

### 2.2 详情页交互

`apps/android/feature/detail/src/main/kotlin/com/morningbrief/feature/detail/DetailScreen.kt`

- `ScriptCard` 在 `cues` 非空时显示“跟随播放”开关，标签 `detail-script-follow`；
- `followEnabled` 默认 false；开启后用 `activeScriptCueIndex` 计算当前句；
- 当前句用品牌浅色底高亮，显示“正在播放 + 起始时间”，标签 `detail-cue-active-$index`；
- 点击任意句：
  - 本节目正在播放/暂停：直接 `onSeekTo(cue.startMs)`，暂停态同时恢复播放；
  - 非本节目：记录 `pendingSeekMs` 并 `onPlay()`，等播放器切到本节目后由 `LaunchedEffect` 执行 seek，避免 seek 落空；
- 无 `cues` 但 `script` 非空：保留原有“查看完整文稿/收起文稿”静态阅读器；
- 无 `script`：保留“本期暂无完整文稿”空态，并隐藏跟随开关。

`apps/android/feature/detail/src/main/kotlin/com/morningbrief/feature/detail/ScriptTimeline.kt`

- `activeScriptCueIndex(cues, positionMs)` 纯函数；
- 空列表返回 null；位置早于第一句返回 0；其余取 `startMs <= positionMs` 的最后一句；
- 末尾超出仍保持最后一句，避免播放结束后高亮消失。

### 2.3 300ms 刷新

`apps/android/core/player/src/main/kotlin/com/morningbrief/core/player/MediaPlaybackController.kt`

- 播放态 ticker 从 500ms 收紧到 250ms；
- 每次 tick 发布 `PlaybackState.positionMs`，详情页在同一帧重算 `activeIndex`；
- 250ms 发布周期低于 AC-19 的 300ms 上限。

### 2.4 调试时间轴

`apps/android/app/src/main/kotlin/com/morningbrief/app/DemoContent.kt`

- 仅 debug 包（`BuildConfig.DEBUG` 控制）为演示文稿生成模拟时间轴；
- `demo_tone.wav` 实际约 20 秒，按 3 段均分为 0–6666ms、6666–13332ms、13332–20000ms；
- 代码注释明确写明“生产文稿必须由内容侧下发逐句时间，禁止客户端按字数估算”。

## 3. 测试

### 3.1 单元测试

- `ScriptTimelineTest`：3/3 通过（边界、空时间轴、播放结束后保持末句）。
- `RoomMigrationTest`：2/2 通过（V1→V4，`scriptCues` 默认空串，版本为 4）。
- `MorningBriefDatabaseTest`：4/4 通过。
- `PlaybackErrorClassifierTest`：3/3 通过（播放器改动回归）。

相关模块 `:core:data:testDebugUnitTest :core:player:testDebugUnitTest :feature:detail:testDebugUnitTest :core:database:testDebugUnitTest` → `BUILD SUCCESSFUL in 34s`。

### 3.2 仪器测试

`DetailScreenTest` 新增/调整：

- `scriptWithoutCuesKeepsStaticReaderAndHidesFollow`：有文稿、无时间轴时，跟随开关不存在，静态阅读器与“查看完整文稿”仍在；
- `timelineFollowHighlightsCurrentCueAndTapSeeks`：开启跟随后播放位置 7000ms，第二句高亮；点击第三句 seek 到 13200ms；
- `emptyScriptShowsNonBlankFallback`：空文稿不显示跟随开关。

定向 `DetailScreenTest`：6/6 通过，`BUILD SUCCESSFUL in 1m 38s`。

全量 `:app:connectedDebugAndroidTest`：25/25 通过，`BUILD SUCCESSFUL in 3m 28s`。

> 全量回归首次暴露 `OnboardingTest` 的既有竞态：`ActivityScenario.launch` 返回时首帧语义树可能尚未 attach，偶发 “No compose hierarchies found”。已在 `OnboardingTest` 的首屏断言前增加 `waitUntil(5_000)` 等待语义树，定向 1/1 通过；产品代码未因此改动。

## 4. 实机验证

设备：`hud1080_small` AVD，Android 14，1920×1080；清数据重装后完成隐私与引导，首页 Hero 为 `ep-tech-today`（AI 周报）。

### 4.1 默认关闭与开启跟随

- 进入详情，播放后切“文稿”Tab；
- “节目文稿”右侧可见“跟随播放”开关，初始为关闭；
- 开启后，播放到约 0:06 时第二句显示“正在播放 0:06”并高亮；
- 继续播放到约 0:13 时第三句显示“正在播放 0:13”并高亮。

证据：

- `docs/design/android-ui-v2/evidence/t06564-script2.png`
- `docs/design/android-ui-v2/evidence/t06564-follow1.png`
- `docs/design/android-ui-v2/evidence/t06564-follow2.png`

### 4.2 点击回跳与恢复播放

- 播放结束后媒体会话为 `STOPPED position=20000`；
- 点击第二句，媒体会话变为 `PLAYING`，截图显示第二句“正在播放 0:06”；
- 随后 `dumpsys media_session` 位置约 15418ms，证明不是只改 UI，而是真实 seek 后继续播放。

证据：`docs/design/android-ui-v2/evidence/t06564-seek.png`

### 4.3 Room 持久化

清数据重装并完成播放后，连同 WAL 拉取应用数据库，Python sqlite3 读取结果：

- `pragma user_version = 4`；
- `ep-tech-today.scriptCues` 为三段：0–6666ms、6666–13332ms、13332–20000ms。

证据：`docs/design/android-ui-v2/evidence/t06564-db.txt`

## 5. 已知边界

- 演示音频 `asset:///demo_tone.wav` 实际约 20 秒，节目元数据时长 20–30 分钟；时间轴只覆盖演示音频，不代表生产节目时长。
- 模拟时间轴只在 debug 种子数据生成，生产必须由内容侧下发；客户端没有按字数/时长估算。
- 300ms 指标由 250ms 播放位置发布周期保证，并有阈值单测；未做毫秒级高速摄像测量，实机以逐秒截图与媒体会话状态取证。
- 旧缓存升级后 `scriptCues` 为空，按“无时间轴”处理，只显示静态文稿并隐藏开关。

## 6. 结论

AC-19 的四个关键点均已闭环：有逐句时间轴才显示跟随开关；开启后当前句高亮并随播放推进；点击句子可 seek 并在需要时恢复播放；无时间轴时隐藏开关且不改变文稿原文。模拟器实机、数据库、单元测试与全量 25/25 仪器测试均通过。
