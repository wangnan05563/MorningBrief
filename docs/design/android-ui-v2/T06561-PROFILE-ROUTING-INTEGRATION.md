# T06561 我的页与路由联调

## 范围

- 关联验收：AC-09（我的页结构完整）、AC-10（分类面板切换、默认听书）、AC-15（当前节目变化后的跨页状态同步）。
- 任务定义：联调我的页分类、快捷入口、白卡操作行，验证路由跳转与空态；不新增业务功能，完成旅程 C 可用。
- 本文只记录联调结果与为此修复的集成缺陷，不把演示 Toast 冒充真实账号操作。

## 联调发现并修复的问题

### 1. 我的页仍在显示迷你播放器

- 现象：有播放进度时进入我的页，底部出现迷你播放器，与 PRD §7.6 跨页状态矩阵“我的：当前节目 — / 播放暂停 —”不一致，也挤压 Hero 与白卡。
- 根因：`MainScaffold` 仅对 `player/drive/settings/episode` 隐藏迷你播放器，遗漏 `profile`。
- 修复：`MainScaffold.kt` 的显示条件增加 `route != "profile"`。
- 证据：`t06561-profile.png`（有播放进度时我的页无迷你播放器）。

### 2. 快捷入口落点与 PRD/DEMO 不一致

- 现象：
  - “收听”和听书白卡进入独立 `library/recent`，而 PRD §7.5 要求进入频道更新的“收听记录”。
  - “收藏”进入独立 `library/favorites`，要求进入频道更新的“我的偏爱”。
  - “频道”只 `navigate("updates")`，未强制切回“全部”，可能沿用上次筛选。
- 根因：T06559 只保证入口可点，使用就近的 Library 路由；T06561 按 DEMO 的 `recent/favorites/channels` 动作联调时暴露出语义偏差。
- 修复：
  - `UpdatesScreenState` 新增 `showHistory()` / `showPreferredFeed()` / `showAllFeed()`，同时设置视图、分类和滚动复位请求。
  - `MainScaffold` 将 `onLibrary("recent")`、`onLibrary("favorites")`、`onChannels` 映射到上述动作；下载仍进入下载管理，偏爱仍进入设置播放分组。
  - `UpdatesScreen` 消费 `scrollToTopRequest`，从我的页进入时从列表顶部开始。
- 证据：
  - `t06561-route-history.png`：收听记录视图选中，进度环 89%。
  - `t06561-route-favorites-content.png`：频道更新 + 我的偏爱。
  - `t06561-route-all.png`：频道更新 + 全部。
  - `t06561-route-downloads.png`：下载管理空态。
  - `t06561-route-playback.png`：设置播放分组。

### 3. 偏爱为空时收藏入口被默认回退成“全部”

- 现象：全新安装、未选择偏爱频道时，从我的页点“收藏”，频道更新落到“全部”，看不到“我的偏爱”空态。
- 根因：首次进入频道更新的默认逻辑检测到 `preferredIds.isEmpty()`，把 `categoryKey` 从 `preferred` 回退为 `all`；它无法区分“默认进入”与“用户显式从我的页进入”。
- 修复：`showPreferredFeed()` 标记 `didAdjustDefaultCategoryState = true`，显式进入时保留“我的偏爱”，显示空态与“查看全部”行动按钮。
- 证据：`t06561-route-favorites-empty.png`、`t06561-route-favorites-empty-hierarchy.xml`。

## 逐项联调结果

### AC-09 我的页结构

- Hero：夜空星点、同心圆轨道、82dp 头像、昵称“早安听众”、示例数据同步说明、四项统计、城市天际线。
- 四分类 Tab：资讯 / 听书 / 课程 / 统计，默认“听书”。
- 五快捷入口：收听 / 收藏 / 频道 / 下载 / 偏爱。
- 内容白卡：前往收听记录、未订阅提示、退出登录、编辑个人资料，右侧箭头符合 DEMO。
- 有播放进度时我的页不再显示迷你播放器。
- 证据：`t06561-profile.png`、`t06561-profile-listen-cards.png`、`t06561-profile-hierarchy.xml`、`t06561-profile-listen-hierarchy.xml`。

### AC-10 分类切换

- 默认听书；资讯、课程、统计逐项点击后选中态与面板同步切换，互斥显示。
- 统计面板显示“3 小时 42 分 / 较上周 +18 分钟”、周一至周日 7 根柱和连续晨听说明。
- 课程面板显示 3 个课程系列入口；点击进入“课程与有声书”，显示每日听书/英语晨读及章节列表。
- 证据：`t06561-profile-stats.png`、`t06561-profile-course.png`、`t06561-route-course.png`、`t06561-profile-stats-hierarchy.xml`。
- 仪器测试 `ProfileScreenTest.tabsSwitchPanelsAndListenIsDefault` 通过。

### 路由与空态

| 入口 | 目标 | 结果 |
| --- | --- | --- |
| 收听 / 白卡 | 频道更新 → 收听记录 | 选中“收听记录”，按进度时间倒序 |
| 收藏 | 频道更新 → 我的偏爱 | 有偏爱时仅显示偏爱频道；无偏爱时显示空态 |
| 频道 | 频道更新 → 全部 | 选中“全部”，回到列表顶部 |
| 下载 | 下载管理 | 无下载时显示空态与说明 |
| 偏爱 | 设置 → 播放分组 | 滚动定位到“播放”分组 |
| 课程面板 | 课程与有声书 | 显示课程系列与章节 |

- 空态实测：
  - 全新安装且未选偏爱时，“我的偏爱”空态文案为“这个分类还没有更新 / 「我的偏爱」下还没有节目，先去首页选择频道，或查看全部更新”，按钮“查看全部”可用。
  - 下载管理空态为“还没有下载内容。到节目详情页点「下载」后，完成态会出现在这里。”
- 证据：`t06561-route-favorites-empty.png`、`t06561-route-downloads.png`、`t06561-route-favorites-empty-hierarchy.xml`、`t06561-route-downloads-hierarchy.xml`。

### AC-15 跨页播放状态

实测链路（Android 14 模拟器、真实播放）：

1. 详情页播放“AI 周报：端侧模型与轻量智能体”，详情播放条显示“正在播放 0:09 / 0:20”。
2. 音频结束自动切到同频道下一条“产品观察：效率工具的下一站”；返回频道更新，继续卡与迷你播放器均显示当前节目，迷你播放器显示“正在播放 · 0:07 / 0:20”。
3. 切到首页，继续收听卡显示同一节目与进度，底部迷你播放器显示“已暂停 · 0:20 / 0:20”。
4. 从首页继续卡回详情，播放条显示“已暂停 0:20 / 0:20”，标题与当前节目一致。
5. 重启后当前节目“AI 周报”为 0:17/0:20；进入频道更新 → 收听记录，该节目进度环为 89%，与迷你播放器 0:17/0:20 同步。
6. 我的页隐藏迷你播放器，符合跨页矩阵。

证据：
- `t06561-ac15-detail-playing.png`
- `t06561-ac15-updates.png`
- `t06561-ac15-home-mini.png`
- `t06561-ac15-home-continue.png`
- `t06561-ac15-detail-end.png`
- `t06561-route-history.png`（重启后进度 0:17/0:20 与进度环 89% 同步）

## 自动化验证

- 构建：`:app:assembleDebug :app:compileDebugAndroidTestKotlin`，`BUILD SUCCESSFUL in 45s`（`E:/t06561-build2.log`）。
- 仪器测试：17 tests、0 skipped、0 failed，`BUILD SUCCESSFUL in 1m 57s`（`E:/t06561-test2.log`）。
- 新增 `ProfileRoutingTest`：断言收听/收藏/频道分别选择 `History+all`、`Feed+preferred`、`Feed+all`，并显式标记已处理默认分类。
- 既有 `ProfileScreenTest` 4/4 通过（Hero、分类互斥、五入口、白卡）。

## 边界与未决

- “退出登录 / 编辑个人资料”仍是演示 Toast，不执行真实账号操作；T06560 已明确不改变业务逻辑。
- 本次未新增登录、资料编辑、下载或课程业务接口。
- 空态覆盖“偏爱”和“下载”；收听记录已有真实进度，未构造“空收听记录”的额外数据清理。
- 路由语义以 PRD §7.5 与 DEMO 的 `data-action` 行为为准，不再保留独立 Library 的最近/收藏路径。
