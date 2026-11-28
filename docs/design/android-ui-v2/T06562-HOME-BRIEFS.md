# T06562 今日速览实现报告

## 根因

PRD §9.1 要求首页 Hero 下方提供“今日速览”，按现有排序取前 3 条、频道去重、不足不补假数据、点击进详情；当前 `HomeUiState` 没有速览数据，首页也未渲染该区块，属于功能缺口而非既有缺陷。

## 影响范围

仅首页 `feature:home`。不改 Hero、继续收听、精选列表、播放器与详情页；速览复用现有 `filteredEpisodes` 排序结果，不新增数据源。

## 修复

- `D:\code\otherProjects\MorningBrief\apps\android\feature\home\src\main\kotlin\com\morningbrief\feature\home\HomeViewModel.kt:36`
  `HomeUiState` 新增 `briefs: List<Episode>`。
- 同文件 `:83` 新增速览算法：仅取 `date == LocalDate.now()`、排除 Hero 当前节目避免重复，按 `date`、`updatedAt` 倒序后 `distinctBy(channelId).take(3)`；不足 3 条不补假数据。`:106` 写入 UiState。
- `D:\code\otherProjects\MorningBrief\apps\android\feature\home\src\main\kotlin\com\morningbrief\feature\home\HomeScreen.kt:242`
  Hero 与继续收听之间增加“今日速览 / 今日内容 · 频道不重复”区块，白卡内数字序号、标题、`频道 · 时长`、Chevron，行间分隔线；`home-briefs` 与 `home-brief-row-<id>` 测试标签。
- 同文件 `:340` 新增 `BriefRow` 组合函数；`:153` 为首页 LazyColumn 增加 `home-feed` 标签，供滚动测试定位。
- `D:\code\otherProjects\MorningBrief\apps\android\app\src\androidTest\kotlin\com\morningbrief\app\HomeFlowTest.kt`
  新增 `briefsShowThreeUniqueChannelsWithoutHeroDuplicate`：断言 3 条、3 个不同频道、全部为今日、均非 Hero。
- `D:\code\otherProjects\MorningBrief\apps\android\app\src\androidTest\kotlin\com\morningbrief\app\HomeBriefUiTest.kt`
  新增 Compose 测试：滚动到速览区、逐行断言可见、点击第一条校验回传 `episodeId`。

## 验证（实测证据）

- 构建：`:app:assembleDebug` + `:app:compileDebugAndroidTestKotlin` 通过（`E:\t06562-build1.log` 首次组装成功、测试编译缺 `onProfile`；补齐后 `E:\t06562-build2.log` `BUILD SUCCESSFUL in 1m`）。
- 定向：`HomeFlowTest,HomeBriefUiTest` 4/4 通过（`E:\t06562-test-target3.log`，0 skipped / 0 failed）。
- 全量：`connectedDebugAndroidTest` **19/19 通过**（`E:\t06562-test-full.log`，0 skipped / 0 failed）。
- 实机（`hud1080_small`，Android 14，1920×1080，包 `com.morningbrief.app.debug`）：
  - 首页顶部仍为 8 条新声音与 Hero；下滑后“今日速览”显示 3 行：01《思考，快与慢》第 12 章（每日听书·25:00）、02 今日要闻：城市更新与 AI 治理新进展（新闻早报·30:00）、03 晨读 041（英语晨读·12:00），频道不重复。
  - 点击第 01 条进入详情，标题、频道、时长与速览一致（《思考，快与慢》第 12 章 / 每日听书 / 25:00）。
- 证据：`docs/design/android-ui-v2/evidence/t06562-home.png`、`t06562-briefs-three.png`、`t06562-brief-detail.png`。

## 本次回写

已回写 MTask：状态 `done`、`verified=true`，并关联本任务 commit（详见回传记录）。

## 下一步建议

按 task_no 升序继续 T06563 一键晨听，不新建派生单（原待办已存在，仅观察）。
