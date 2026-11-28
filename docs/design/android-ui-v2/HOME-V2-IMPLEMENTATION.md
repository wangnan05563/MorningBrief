# 首页与频道更新 V2 落地记录

本文件记录 `MorningBrief二期` 首页/频道更新批次（T06545～T06550）的代码落点、验收映射与实机证据。视觉基线为 `docs/prd/android-ui-v2/MorningBrief-Android-UI-V2-Final-Demo.html` 与同目录 Final PRD；不以旧版首页为基线。

## T06545 首页首屏结构（AC-01）

### 代码落点

- `apps/android/feature/home/src/main/kotlin/com/morningbrief/feature/home/HomeScreen.kt`
  - 首屏改为 `MBCapsuleNav + 日期问候 + 搜索入口 + 频道 MBChip + MBHeroCard + MBContinueCard + MBSectionHeader/MBStoryRow` 的 V2 结构。
  - 标题、元信息、时长和日期均来自 `ContentRepository` 的节目数据，不写静态假卡片。
  - 无封面时统一走 `MBCoverPlaceholder`，按频道渐变与首字生成占位。
  - Hero 的播放按钮与整卡点击分别进入详情并开始播放 / 仅进入详情。
  - 列表使用 `rememberLazyListState`，同一页面返回时保留滚动位置。
- `apps/android/app/src/main/kotlin/com/morningbrief/app/MainScaffold.kt`
  - `HomeRoute` 增加 `onProfile`，顶栏头像可进入「我的」。
  - Hero/精选的播放入口统一为「播放 + 打开节目详情」，避免停留在首页时没有可见的播放上下文。
  - 继续收听卡点击进入节目详情，继续按钮立即播放。

### 验收映射

| AC-01 检查项 | 实机表现 | 证据 |
| --- | --- | --- |
| 首屏有日期、搜索、频道 Tab | `11月28日 · 星期六`、搜索框、全部/我的偏爱/新闻早报/每日听书/科技前沿 | `evidence/t06545-home-top.png` |
| 首屏有 Hero、继续收听、精选列表、迷你播放器 | Hero「AI 周报：端侧模型与轻量智能体」、继续收听「《思考，快与慢》第 12 章」、为你精选、迷你播放器 | `evidence/t06545-home-hero.png`、`evidence/t06545-home-list.png` |
| 点击 Hero 播放后进入详情且开始播放 | 详情页出现「AI 周报」且迷你播放器状态切换为该节目 | `evidence/t06545-hero-play-detail.png` |
| 无封面不显示假图 | 科技前沿/每日听书/新闻早报均显示频道渐变 + 首字占位 | `evidence/t06545-home-hero.png` |
| 构建可安装 | `:app:assembleDebug` 成功，`adb install -r` 成功，`topResumedActivity=MainActivity` | `E:\t06545-app-build.log`，提交记录 |

### 已知边界

- 本任务只重构首页结构，底部导航与迷你播放器仍是既有 Material 实现；它们由 T06548 统一替换为 V2 组件。
- 游客模式下会先显示隐私提示，接受后才加载网络内容；这是既有隐私门，不是 UI 回归。
- 实机为 `emulator-5556`（qsui AVD），截图分辨率 720×1280，状态栏占用较高，首屏可见区域小于设计稿 390×844 的比例。

## T06546 首页频道筛选与空态（AC-02）

### 代码落点

- `apps/android/feature/home/src/main/kotlin/com/morningbrief/feature/home/HomeScreen.kt`
  - 频道 `MBChip` 保持 `HomeFilter` 单一选中态：全部 / 我的偏爱 / 频道列表。
  - 选中频道后，问候条数、Hero、精选列表统一使用 `HomeViewModel.buildState` 的频道过滤结果，不在 UI 层二次拼数据。
  - 无内容时按当前筛选生成专属空态：频道显示「『频道名』今天还没有更新」，并提供「查看全部频道」回到 `HomeFilter.All`；我的偏爱保持独立空态。
  - 空态内容使用紧凑内边距，避免「查看全部频道」被迷你播放器遮挡。
- `apps/android/core/designsystem/src/main/kotlin/com/morningbrief/core/designsystem/MorningBriefComponents.kt`
  - `MBEmptyState` 增加 `contentPadding` 参数，默认值保持原展厅/其他页面视觉不变。

### 验收映射

| AC-02 检查项 | 实机表现 | 证据 |
| --- | --- | --- |
| 频道 Tab 可切换，选中态明确 | 点击「每日听书」后 chip 高亮，问候条数由 8 变为 2，Hero 变为「《思考，快与慢》第 12 章」 | `evidence/t06546-channel-filter-daily.png` |
| 列表按频道过滤 | 同一屏的 Hero 与精选来源均为每日听书；`HomeFlowTest.switchingChannelKeepsOnlyItsEpisodes` 断言 `sections.all { it.channel.id == "ch-books" }` | `apps/android/app/src/androidTest/kotlin/com/morningbrief/app/HomeFlowTest.kt` |
| 频道无内容有专属空态 | 受控夹具下空态标题为「『英语晨读』今天还没有更新」，正文为「这个频道今天还没有更新，试试其他频道或去频道更新看看。」 | `evidence/t06546-channel-empty.png`；`uiautomator` 节点文本已核对 |
| 空态可返回全部 | 点击「查看全部频道」回到全部筛选，问候条数恢复为夹具内全部节目数 | `evidence/t06546-empty-cta-all.png` |
| 构建/安装 | `:app:assembleDebug` 成功；`adb install -r` 成功 | `E:\t06546-build.log` |

### 空态证据说明

- 演示数据中四个频道均有节目，无法自然触发“频道空”。本次只在模拟器 debug 包内临时移除 `ch-english` 的 2 条节目，采集空态截图后立即恢复原数据库；源码与 `DemoContent` 数据未改动，恢复后首页重新显示 8 条。
- 恢复后再次选中「每日听书」仍为 2 条，说明筛选链路与数据库恢复均有效。
