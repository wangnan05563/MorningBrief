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

## T06547 频道更新双视图（AC-06 / AC-07 / AC-08）

### 代码落点

- `apps/android/app/src/main/kotlin/com/morningbrief/app/UpdatesScreen.kt`
  - 顶部使用 `MBCapsuleNav("频道更新")`；右侧胶囊提供「更多（播放队列/全部更新/搜索）」和「我的」入口。
  - 二级 Tab 自绘「频道更新 / 收听记录」，使用蓝色下划线选中态；分类栏同样是自绘文字 Tab + 蓝色下划线，不使用 Material FilterChip。
  - `Feed` 显示继续播放卡、最新/最早排序、队列数和全部重置；`History` 只取 `positionMs > 0` 或 `completed` 的节目，隐藏继续卡，并按 `PlayProgress.updatedAt` 排序。
  - 列表统一复用 `MBUpdateCard + MBCoverPlaceholder(56dp) + MBProgressRing`；状态文案由真实进度生成「已听 X% · 时长 / 未播放 · 时长 / 已听完」，不展示不存在的播放量。
  - 分类由真实频道动态生成：我的偏爱 / 全部 / 新闻早报 / 每日听书 / 科技前沿 / 英语晨读；`preferredChannelIds` 为空时默认从「我的偏爱」回退「全部」，避免首屏空白。分类栏会自动滚动到当前选中项。
  - 筛选、排序、二级 Tab 和列表滚动位置提升到 `UpdatesScreenState` 会话状态；进入节目详情再返回、或切换底部 Tab 后仍保持当前筛选与位置，只有用户改筛选才回到列表顶部。
  - 空态 `MBEmptyState("这个分类还没有更新")`，动作回「全部」；`testTag` 覆盖 screen/view/category/sort/queue/reset/card。
- `apps/android/app/src/main/kotlin/com/morningbrief/app/MainScaffold.kt`
  - `UpdatesScreen` 接入 `onSearch = navController.navigate("search")`、`onProfile = navController.navigate("profile")` 与共享的 `UpdatesScreenState`。

### 验收映射

| AC 检查项 | 实机表现 | 证据 |
| --- | --- | --- |
| 双视图切换 | 顶部「频道更新 / 收听记录」可切换；选中项蓝色下划线，数据来源说明保持一致 | `evidence/t06547-updates-feed.png`、`evidence/t06547-updates-history.png` |
| 频道更新列表 | 继续卡 + 最新排序 + 队列 2 + 全部重置；多条更新卡显示频道、日期、状态和进度环 | `evidence/t06547-updates-feed.png`、`evidence/t06547-updates-list.png` |
| 最新/最早排序 | 点击后标签变为「最早」，11月25日的「产品观察」排到 11月26日之前 | `evidence/t06547-updates-sort-earliest.png` |
| 分类筛选 | 选择「科技前沿」后仅显示科技前沿节目，选中项保持蓝色下划线；分类栏自动滚到可视位置 | `evidence/t06547-updates-tech-filter.png` |
| 分类空态 | 无偏爱频道时「我的偏爱」显示「这个分类还没有更新」，正文提示选择频道或查看全部 | `evidence/t06547-updates-preferred-empty.png` |
| 收听记录 | 切到收听记录后继续卡消失，只显示有进度/已完成的节目，状态为「已听完 · 18:20」 | `evidence/t06547-updates-history.png` |
| 卡片进详情并返回 | 点击「产品观察：效率工具的下一站」进入详情，系统返回后仍在频道更新，且科技筛选与列表位置保持 | `evidence/t06547-updates-detail.png`、`evidence/t06547-updates-back-state.png` |
| 更多菜单 | 展开菜单包含「播放队列 / 全部更新 / 搜索」；队列按钮进入播放页 | `evidence/t06547-updates-more-menu.png`；`uiautomator` 节点已核对 |
| 头像/搜索入口 | 头像进入「我的」，搜索圆钮进入搜索页 | `uiautomator` 节点已核对；路由由 `MainScaffold` 接线 |
| 构建/安装 | `:app:assembleDebug` 成功；`adb install -r` 成功；最终包重启后复测 | `E:\t06547-build4.log`；`emulator-5556` 实机 |

### 已知边界

- PRD 示例分类中的「城市观察」在真实演示数据里没有对应频道；本任务不使用伪造频道，而是按真实频道生成分类，因此分类数量为 6 个并支持横向滚动。
- 当前 demo 的 `preferredChannelIds` 为空，首次进入频道更新会回退「全部」；「我的偏爱」空态因此可被自然验证，而不是伪造偏好数据。
- 页面筛选状态为会话级保留；进程被系统回收后会回到默认「全部 / 最新」，这与当前 App 其他页面保持一致。
- 播放页仍是既有 V1 页面（T06548 范围），其频道副标题显示原始 `ch-tech`，不在本任务内修复。

## T06548 全局迷你播放器与底栏（AC-15）

### 代码落点

- `apps/android/app/src/main/kotlin/com/morningbrief/app/MainScaffold.kt`
  - 删除私有 `MiniPlayerBar` / `MiniPlayerControl`，统一改用设计系统 `MBMiniPlayer`：频道封面占位、节目标题、`正在播放 / 已暂停 / 播放失败` 状态、进度条、播放/暂停、下一集。
  - 点击迷你播放器主体进入播放页，播放按钮直接调用同一个 `PlayerController`，不新建播放器实例。
  - Material3 `NavigationBar` 替换为 `MBBottomTabBar` + `MBBottomTabItem`，三个 Tab 使用 `MBVector` 的 Sun / Refresh / Person 图标，选中态走品牌色，未选中态走次级文字色。
  - `PlayerController.state` 作为唯一播放状态源：同一份 `PlaybackState` 传给全局迷你播放器、首页与频道更新。
- `apps/android/feature/home/src/main/kotlin/com/morningbrief/feature/home/HomeScreen.kt`
  - `HomeRoute` / `HomeScreen` 增加当前播放节目、位置与时长入参；当前节目不是 Hero 时，继续收听卡优先展示实时播放节目和实时进度，没有实时节目时回退仓库进度。
  - 进度比例与剩余时间支持实际播放器时长，避免「播放条 0:16/0:20，继续卡却按 25:00 计算」的错位。
- `apps/android/app/src/main/kotlin/com/morningbrief/app/UpdatesScreen.kt`
  - 继续播放卡优先使用当前播放节目；列表当前节目的进度环与状态文案使用实时 `PlaybackState`，其余节目继续使用落库 `PlayProgress`。
  - 实时状态文案为「正在播放 X% · 时长 / 已暂停 X% · 时长」，不伪造播放量。
  - 没有改动 `MediaPlaybackController`、播放服务、通知或队列持久化逻辑，只改 UI 读取路径。

### 验收映射

| AC-15 检查项 | 实机表现 | 证据 |
| --- | --- | --- |
| 当前节目变化后迷你播放器同步 | 从「AI 周报」自动连播到「产品观察」时，标题、封面首字、状态和 0:01/0:20 进度同时变化；暂停/播放图标随 `isPlaying` 切换 | `evidence/t06548-home-miniplayer.png` |
| 首页继续收听同步 | 首页继续卡与迷你播放器同时显示「《思考，快与慢》第 12 章」；两边均为 `0:16 / 0:20`，继续卡剩余 `0:03`、进度 82% | `evidence/t06548-home-sync.png` |
| 频道更新进度环同步 | 第 12 章更新卡显示「已暂停 82% · 0:20」，右侧进度环同为 82%；迷你播放器同为 `0:16 / 0:20` | `evidence/t06548-updates-sync.png` |
| 详情页播放条同步 | 从频道更新进入第 12 章详情，详情页底部全局播放条显示同一节目与 `0:16 / 0:20`；点击播放后切到第 11 章并显示「正在播放 · 0:00 / 0:20」 | `evidence/t06548-detail-playerbar.png`、`evidence/t06548-detail-playing.png` |
| 底栏替换 | 今日/更新/我的使用 Sun/Refresh/Person 矢量图标，选中项品牌色，切换页面保持选中态 | `evidence/t06548-home-miniplayer.png` |
| 构建/安装 | `:app:assembleDebug` 成功；`adb install -r` 成功；最终包冷启动后复测 | `E:\t06548-build2.log`；`emulator-5556` 实机 |

### 已知边界

- 详情页主体仍是 V1 页面，Hero 内的大按钮不会随播放状态切换文案；本任务交付的是详情页底部全局播放条。详情页主体重构由 T06551～T06556 负责。
- 当前演示音频文件实际时长约 20 秒，而节目元信息时长写作 25:00；迷你播放器与实时进度按实际媒体时长显示，落库状态仍按既有播放器逻辑保存。这是演示夹具差异，不在本任务修改播放服务。
- `MBMiniPlayer` 的播放/暂停与下一集按钮已可点击；TalkBack 文案与触控目标将在无障碍收口任务统一补齐。

## T06549 离线降级与入口收敛（EX-01）

### 代码落点

- `core/designsystem/.../MorningBriefComponents.kt`
  - 新增 `MBOfflineBanner(modifier, message)`，统一 `testTag("offline-banner")`，使用 `sunriseSoft` 底色、下载图标和「离线模式 · 本地内容优先」标题，作为首页、频道更新、我的、下载管理、课程与详情的统一离线提示。
- `app/.../MainScaffold.kt`
  - 将现有的 `!networkAvailable` 状态分别传入首页、频道更新、我的、下载管理与课程；详情页沿用原有离线参数。
- `feature/home/.../HomeScreen.kt`
  - `HomeRoute` / `HomeScreen` 增加 `offline`，问候语后展示离线横幅，在线内容入口保持原样。
- `app/.../UpdatesScreen.kt`
  - 从 `repository.downloads()` 生成仅含 `COMPLETED` 的已下载节目集合。
  - 离线且已下载：继续卡与更新卡标记「已下载 · 离线可听」；离线且未下载：标记「未下载 · 联网后可播」，点击不再自动起播，只进入详情。
  - 在线时不展示离线文案，列表状态继续使用播放进度与频道聚合逻辑。
- `app/.../ProfileScreen.kt`
  - 离线时隐藏「配对码登录 / 多端同步」「意见反馈」「检查更新」，以提示行说明暂不可用；崩溃记录、协议、删除数据与下载管理保留，便于本地排障和播放。
- `app/.../LibraryScreen.kt`
  - 下载状态改为「已下载 · 离线可听」「下载失败 · 联网后可重试」等可读文案；在线失败项提供「重试下载」，离线时隐藏重试入口。
- `app/.../CourseScreen.kt`
  - 离线时隐藏整课批量下载、暂停全部与章节下载按钮，提示「离线模式：仅可播放已下载章节。」；已下载章节显示「已下载 · 离线可听」。
- `feature/detail/.../DetailScreen.kt`
  - 返回栏下增加全局离线横幅，原有离线下载/评论提示保留。

未修改 `NetworkState.kt`、`MediaPlaybackController`、下载实现、播放服务、通知与队列持久化；本次只收敛离线场景的展示与入口。

### 验收映射

| EX-01 检查项 | 实机表现 | 证据 |
| --- | --- | --- |
| 在线首页不出现离线横幅 | 飞行模式关闭时首页、频道更新、详情均无离线提示 | `evidence/t06549-home-online.png` |
| 离线首页提示 | 飞行模式开启后首页问候语下出现「离线模式 · 本地内容优先」及已下载内容说明 | `evidence/t06549-home-offline.png` |
| 已下载内容离线可听 | 下载管理显示「AI 周报」与第 12 章均为 `625KB`、`已下载 · 离线可听`；点击迷你播放器在飞行模式下继续播放并推进至 `0:18 / 0:20` | `evidence/t06549-downloads-offline.png`、`evidence/t06549-play-offline.png` |
| 未下载内容提示联网后可播 | 频道更新继续卡离线且未下载时显示「未下载 · 联网后可播」；已下载当前节目显示「已下载 · 离线可听」 | `evidence/t06549-updates-offline.png` |
| 我的页网络入口隐藏 | 离线时看不到配对登录/多端同步、意见反馈、检查更新，保留崩溃记录、协议、删除数据与下载管理 | `evidence/t06549-profile-offline.png`、`evidence/t06549-profile-offline-hidden.png` |
| 课程页下载入口收敛 | 离线时整课批量下载、暂停全部与章节下载按钮消失，仅提示可播放已下载章节；已下载章节显示 `625KB`、`已下载 · 离线可听` | `evidence/t06549-course-offline.png`、`evidence/t06549-course-offline-list.png` |
| 详情页全局提示 | 详情页返回栏下展示离线横幅，说明已下载节目仍可播放、新下载/评论/在线搜索不可用 | `evidence/t06549-detail-offline.png` |
| 构建/安装 | `:app:clean :app:assembleDebug --no-daemon` 成功，`BUILD SUCCESSFUL in 10m 42s`；`adb install -r` 成功并冷启动 | `E:\t06549-build3.log`；`emulator-5556` 实机 |

### 已知边界

- 断网实测采用模拟器飞行模式，恢复联网时模拟器自身异常重启；恢复后未重新完成一轮在线回归，代码上仍由同一个 `rememberNetworkAvailable()` 驱动 `offline` 反向恢复，后续 T06550 联调会覆盖在线恢复路径。
- 尚未将 `NET_CAPABILITY_VALIDATED` 纳入判定；当前沿用既有 `NET_CAPABILITY_INTERNET` 口径，避免扩大 T06549 对网络检测的改动范围。
- 演示音频实际约 20 秒，课程页与下载管理按下载行显示 `625KB`，不伪造真实媒体时长/体积。


