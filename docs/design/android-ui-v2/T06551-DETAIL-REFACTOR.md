# T06551 节目详情页重构

日期：2026-11-28
范围：Android UI V2 节目详情页（REQ-003 / REQ-122），不含左右滑切换与下滑返回（T06552）。

## 结构落地

- 顶栏：返回、标题“详情”、分享、更多。更多菜单提供“复制节目标题”“复制节目简介”，均写入系统剪贴板。
- 文章头：频道标签、日期、标题、时长、评论数、AI 生成标识与来源数。
- 封面：200dp 渐变封面，取频道色与节目首字，无封面图时复用设计系统占位组件。
- 播放卡：当前节目显示“正在播放/已暂停”，其他节目显示“本期节目”；进度条可拖动 seek，显示当前/总时长，倍速按 1.0× → 1.25× → 1.5× → 2.0× 循环。
- 操作栏：收藏、加入队列、下载、评论。已下载 / 下载中 / 排队中不再重复触发下载；离线时禁用新下载与评论。
- 分段 Tab：概览 / 文稿 / 评论。概览包含 AI 提示、简介、要点与来源；文稿保留展开/收起与无文稿说明；评论保留入口与评论列表。
- 离线：展示 `MBOfflineBanner`，已下载节目仍可播放，未下载播放入口保持禁用语义。
- 详情路由隐藏全局迷你播放器，避免与详情播放卡重复；返回首页后迷你播放器继续显示。
- 为 T06552 手势切换预留同频道上一期/下一期 ID，本期不启用左右滑。

## 代码改动

1. `apps/android/feature/detail/src/main/kotlin/com/morningbrief/feature/detail/DetailScreen.kt`
   - 整篇重组详情页结构，接入 `MBCapsuleNav`、`MBCoverPlaceholder`、`MBChip`、`MBOfflineBanner`、`MBIconButton/MBIconVector`。
   - 新增 `DetailTab`、分段 Tab 测试标签、更多菜单、播放卡实时状态、拖动 seek、倍速循环和操作栏禁用态。
   - 将 `onAddToQueue` 从 `DetailRoute` 透传到 `DetailScreen`，避免操作栏空回调。
2. `apps/android/feature/detail/src/main/kotlin/com/morningbrief/feature/detail/DetailViewModel.kt`
   - 从同频道按日期排序的兄弟节目计算 `previousEpisodeId/nextEpisodeId`，供后续手势切换使用。
3. `apps/android/app/src/main/kotlin/com/morningbrief/app/MainScaffold.kt`
   - 为 `DetailRoute` 注入 `playback`、`player::toggle`、`player::seekTo`、倍速循环与 `player::enqueue`。
   - `episode/` 路由隐藏全局迷你播放器，详情播放卡成为该页唯一播放条。
4. `apps/android/core/player/src/main/kotlin/com/morningbrief/core/player/PlayerController.kt`
   - 新增 `enqueue(episode)` 接口，只追加队列，不改变既有播放/暂停、自动连播和队列推进语义。
5. `apps/android/core/player/src/main/kotlin/com/morningbrief/core/player/MediaPlaybackController.kt`
   - 实现 `enqueue`：去重后追加 `MediaItem`；队列为空时建立暂停队列，不打断正在播放的节目。
6. `apps/android/app/src/androidTest/kotlin/com/morningbrief/app/DetailScreenTest.kt`
   - 适配概览/文稿分段：先滚动到“文稿”Tab 再点击，验证文稿展开与无文稿兜底。
7. `apps/android/app/src/androidTest/kotlin/com/morningbrief/app/PlaybackErrorUiTest.kt`
   - `FakePlayerController` 补齐 `enqueue` 空实现，保持测试替身与接口一致。

## 验证

- 构建：`.\gradlew.bat :app:assembleDebug :app:compileDebugAndroidTestKotlin --no-daemon`，`BUILD SUCCESSFUL in 1m 9s`（`E:\t06551-build5.log`）。
- UI 测试：`.\gradlew.bat :app:connectedDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.morningbrief.app.DetailScreenTest' --no-daemon`，2/2 通过（`E:\t06551-ui-test2.log`）。
- 实机：`emulator-5554` / `hud1080_small` / Android 14 / 1920×1080，安装最终 `app-debug.apk`。
- 实机结果：
  - 详情顶栏显示“详情 / 分享 / 更多”，更多菜单打开“复制节目标题 / 复制节目简介”。
  - 播放卡点击播放后显示“正在播放”、`0:17 / 0:20`、按钮“暂停”。
  - 收藏后显示“已收藏”；文稿页显示“节目文稿 / 查看完整文稿”和首段文稿。
  - 在新闻详情点击“加入队列”，播放器队列由 `1/2` 变为 `1/3`，当前节目和进度不变，证明追加队列不打断播放。
  - 详情页隐藏全局迷你播放器；返回首页后迷你播放器恢复显示。

## 证据

- `docs/design/android-ui-v2/evidence/t06551-detail-top.png`
- `docs/design/android-ui-v2/evidence/t06551-detail-more.png`
- `docs/design/android-ui-v2/evidence/t06551-detail-controls.png`
- `docs/design/android-ui-v2/evidence/t06551-detail-playing.png`
- `docs/design/android-ui-v2/evidence/t06551-detail-script.png`
- `docs/design/android-ui-v2/evidence/t06551-queue-append.png`

## 边界

- 演示音频实际约 20 秒，节目元信息时长为 20:00/30:00，属夹具差异，未伪造真实时长。
- 文稿时间轴与跟随播放属于 T06564，本期只落静态文稿与无文稿兜底。
- 左右滑切换、下滑返回属于 T06552，本期只预留 sibling ID。
