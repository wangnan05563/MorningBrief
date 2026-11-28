# T06567 全量 AC 验收与回归（1/3）

日期：2026-11-28
范围：`T06567` 任务详情中的 AC-01、AC-02、AC-03、AC-04、AC-05、AC-07，以及首页修复后的全量回归。
设备：`hud1080_small`，Android 14 / API34，1080×2340，480dpi（3x），debug APK。

## 结论

- 六个 AC 均通过；AC-04 的封面同步因同频道占位图不可观测，单独标注为观察项；全量仪器测试 **33/33 通过**（`OK (33 tests)`，`Time 195.523`）。
- 本轮修复两个 P1：首页问候语把历史条数算成“今天”的条数；频道今天无更新时 Hero 退化成昨天的历史节目、导致空态走不到。
- 没有遗留 P0/P1。
- 性能门禁未判定：只有 debug 模拟器样本，不能代表 PRD 要求的中端真机 P90；由 `T06382` 承接真机基线。
- 无障碍部分通过：48dp 频道触控目标、200% 字体首页抽样通过；未做 TalkBack 实读或外部扫描，遗留 2 个 P2 观察项。

## AC 结果

| AC | 结果 | 证据 | 说明 |
| --- | --- | --- | --- |
| AC-01 首页首屏 | 通过 | `evidence/t06567-home-clean.png`、`t06567-back-home.png`；`AcceptanceT06567Test` | 日期“11月28日 · 星期六”、搜索框、频道 Tab、Hero“AI 周报：端侧模型与轻量智能体”、“开始收听”、“今日速览”、速览行、“为你精选”均可见；播放后出现迷你播放器，滚动后出现“继续”卡。 |
| AC-02 频道过滤与空态 | 通过（组件级 + 状态级） | `t06567-home-filter-tech.png`；`AcceptanceT06567Test`、`HomeFlowTest` | 选“科技前沿”后问候“今天有 1 条新声音”，Hero/内容只剩科技前沿。无今日内容频道组件测试显示“「英语晨读」今天还没有更新”和空态说明，且无“开始收听/今日速览”合成卡；真实 Room 数据删除今日书籍后，ViewModel 的 `hero=null`、`todayCount=0`、`hasContent=false`。种子数据所有频道都有今日内容，未取得自然空态实机截图。 |
| AC-03 双来源进详情并返回 | 通过 | `t06567-detail-from-home.png`、`t06567-back-home.png`、`t06567-updates-tech.png`、`t06567-updates-detail.png`、`t06567-updates-back.png` | 首页今日速览进《思考，快与慢》详情，顶部下滑返回首页；频道更新“科技前沿”进 AI 周报详情，系统返回后仍保留科技前沿筛选与蓝色下划线。 |
| AC-04 详情水平滑动切换 | 通过（封面同步不可观测） | `t06567-news-detail.png`、`t06567-news-next.png`、`t06567-news-prev.png` | 新闻早报今日详情左滑 750px（阈值 64dp=192px，垂直位移≈0）切到“昨日回顾：城市交通与公共服务”；日期由 11/28 变 11/27，播放条时长由 30:00 变 28:20；右滑切回“今日要闻”，时长回到 30:00。标题与播放条同步已实机确认；封面为频道级占位，同频道两集封面相同，无法用此样本区分，记为观察项。书籍详情左滑不切换是因为 `ep-books-today` 已是频道最新一条，`nextEpisodeId=null`，属边界行为，不是回归。 |
| AC-05 详情顶部下滑返回 | 通过 | `t06567-back-home.png` | 详情顶部从 y=500 下滑到 y=1200（800px > 82dp=246px，垂直 > 水平）成功返回首页。 |
| AC-07 频道更新分类过滤 | 通过 | `t06567-updates.png`、`t06567-updates-tech.png`、`t06567-updates-back.png`；`AcceptanceT06567Test` | “全部”选中时蓝色下划线；点“科技前沿”后下划线切换，仅剩科技卡，分类行自动滚到右侧；返回后选中态保留。 |

## 本轮修复

### P1-1 首页问候语今日条数错误

- 现象：首页显示“今天有 8 条新声音”，实际种子数据今日只有 4 条；历史 4 条被一起计入。
- 根因：`HomeScreen` 用 `sections.sumOf { it.total }`，统计的是频道历史总数。
- 修复：`HomeUiState` 新增 `todayCount`；`HomeViewModel.buildState` 用 `filteredEpisodes.filter { it.date == today }` 计算；`HomeScreen` 问候改用 `state.todayCount`。
- 回归：`HomeFlowTest` 断言 `todayCount == 4`；实机首页显示“早上好，今天有 4 条新声音”。

### P1-2 频道无今日更新时 Hero 退化

- 现象：频道今天无更新时，`hero` 取该频道最新一条历史节目，`hasContent` 仍为 true，空态不出现，旧节目被当成今日 Hero。
- 根因：`hero` 在全部历史中取 max，`hasContent` 用 `hero != null || sections.isNotEmpty()`。
- 修复：`hero` 只从 `todayEpisodes` 取；`hasContent` 改为 `todayCount > 0`；`todayHasContent` 改为当前筛选后的 `todayEpisodes.isNotEmpty()`。
- 回归：`HomeFlowTest` 删除 `ep-books-today` 后进入 `ch-books`，断言 `hero=null`、`todayCount=0`、`todayHasContent=false`、`hasContent=false`，随后在 `finally` 中恢复数据。
- 同步修正测试夹具：`HomeBriefUiTest`、`HomeMorningListenUiTest` 补 `todayCount`，避免旧夹具默认 0 被新语义判为空页。

## 自动化验收

| 项目 | 结果 | 证据 |
| --- | --- | --- |
| 主 APK + 测试 APK 构建 | `BUILD SUCCESSFUL in 9m 5s` | `evidence/t06567-build-app.txt` |
| 测试 APK 增量构建 | `BUILD SUCCESSFUL in 1m 57s` | `evidence/t06567-build-test.txt` |
| 定向验收 `HomeFlowTest + AcceptanceT06567Test` | `OK (8 tests)`，`Time 40.151` | `evidence/t06567-acceptance-8.txt` |
| 干净数据全量回归 | `OK (33 tests)`，`Time 195.523` | `evidence/t06567-regression-33.txt` |

首次全量 29 个用例全绿；加入 3 个 AC 用例后，曾在模拟器 Wi‑Fi 未接通时出现 `MorningOfflineWorkerTest` 唯一失败（`assertTrue(result is Success)`），`ping 8.8.8.8` 100% 丢包；执行 `cmd wifi connect-network AndroidWifi open` 后最终 33/33 全绿，确认是环境前置而非产品回归。污染数据下曾出现一次 `MorningOfflineSettingsTest` 的 `SnapshotStateObserver` 多线程断言失败，干净数据最终轮未复现，属测试隔离/顺序敏感，已记录。

## 性能

`evidence/t06567-performance.txt` 与 `t06567-performance-final.txt`：

- 首次成功冷启动：`LaunchState: COLD`，`TotalTime 8359ms`，`WaitTime 8368ms`。
- 后续三次补采：均为 `Status: timeout`，`WaitTime` 分别为 11543ms、11991ms、11605ms。
- PRD 阈值是“中端机 P90 冷启动首帧 ≤1.5s”；本轮是 debug APK + API34 模拟器，且模拟器自身存在 SystemUI/Launcher ANR 与进程消失，样本不能作为产品性能结论。
- 本轮未采集帧率/Jank；真机基线仍由阻塞单 `T06382` 承接。

## 无障碍与兼容性

- 200% 字体：`font_scale 2.0` 下首页日期、问候、搜索、频道名、底部 Tab 可读，问候自动换行；证据 `evidence/t06567-font200-home.png`。未发现关键按钮截断，未判 P0/P1。
- P2 观察：左上 MB 品牌方块只显示“M”；Hero 标题出现省略号；迷你播放器副行“已暂停 · 0:15 /”缺总时长。
- 触控目标：首页“全部”和频道更新“全部”的可点击父节点高度均为 144px=48dp；证据 `evidence/t06567-touch-targets.txt`、`t06567-home-ui.xml`。
- 未做 TalkBack 实读，未跑外部 a11y 扫描器。

## 隐私与状态

- 游客态首页有本地优先提示条与“开启同步”入口；证据 `evidence/t06567-home-guest.png`。
- `OnboardingTest` 在全量回归中通过。

## 遗留与风险

- AC-02 的自然空态实机截图缺失：种子数据每个启用频道都有今日内容；空态由组件测试与真实 Room 状态测试覆盖。后续可补一个“删除今日内容后截图”的专用演示构建。
- AC-04 的封面同步观测缺口：同频道两集均使用频道级封面占位，截图无法证明封面随集切换；标题与播放条已实机验证。
- 性能未判定，`T06382` 仍需真机 P90 采样；本轮未采集 Jank。
- 无障碍未做 TalkBack 与全页扫描；2x 字体 3 个 P2 观察项未阻塞本期。
- 模拟器环境不稳定：E 盘空间接近耗尽曾导致 AVD 进程反复消失，本轮将 `hud1080_small` 复制到 F 盘后完成最终全绿；`t06567-anr.png` 记录了 SystemUI ANR。
- 后续 `T06568-T06573` 尚未逐单读取，本单只覆盖 `T06567` 的六项 AC 与首页回归。

## 交付物

- 验收报告：`docs/design/android-ui-v2/T06567-AC-ACCEPTANCE-1.md`
- 关键截图：`evidence/t06567-home-clean.png`、`t06567-back-home.png`、`t06567-home-filter-tech.png`、`t06567-updates.png`、`t06567-updates-tech.png`、`t06567-updates-back.png`、`t06567-news-detail.png`、`t06567-news-next.png`、`t06567-news-prev.png`、`t06567-font200-home.png`
- 自动化证据：`evidence/t06567-regression-33.txt`、`t06567-acceptance-8.txt`、`t06567-build-app.txt`、`t06567-build-test.txt`
- 环境/性能证据：`evidence/t06567-performance.txt`、`t06567-performance-final.txt`、`t06567-touch-targets.txt`、`t06567-home-ui.xml`

## 完成判定

`T06567` 的六项 AC 已通过，无遗留 P0/P1；性能与 TalkBack 属环境/后续质量门禁，不作为本单 AC 失败。建议按 `done`（不带 verified）归档，性能真机基线继续由 `T06382` 跟踪。
