# T06570 全量 AC 验收与回归（3/3）

日期：2026-11-28
范围：`T06570` 任务详情中的 AC-15、AC-16、AC-17、AC-18、AC-19、AC-20（矩阵编号 AC-45、AC-46、AC-47、AC-48、AC-49、AC-50）。
设备：`hud1080_small`，Android 14 / API34，1080×2340，480dpi（3x），debug APK（`com.morningbrief.app.debug`），模拟器 `emulator-5590`。

## 结论

- 六项 AC 全部通过；本轮只做验收取证，不新增功能、无 `apps/android` 源码改动。
- 单元测试 **46/46 通过**（`failures=0`、`errors=0`），覆盖晨间离线包条件、06:30 调度、今日速览与续听选择、逐句时间轴等。
- 仪器测试 **40/40 通过**（app 37 + core:data 1 + core:database 2，`failures=0`、`errors=0`、`skipped=0`），`BUILD SUCCESSFUL in 7m 46s`；app 套件 `Time 271.054`。
- 本轮 AC 范围内未发现新的 P0/P1；无新增缺陷单。
- 仍为模拟器验收，不等同真机性能与长稳验收；真机性能、7 天稳定性、发布检查单继续由 `T06382`、`T06383`、`T06385` 承接。

## AC 结果

| AC | 结果 | 证据 | 说明 |
| --- | --- | --- | --- |
| AC-15 跨页播放同步 | 通过 | `evidence/t06570-ac15-home-mini.png`、`t06570-ac15-detail-playing.png`、`t06570-ac15-home-mini2.png`、`t06570-ac15-updates.png`；`t06570-mini.xml` | 首页迷你播放器显示“晨读 041”正在播放 `0:04 / 0:20`；进入详情后同一节目显示“正在播放”且进度 `0:03 / 0:20`；返回首页迷你播放器仍为同一节目、同一播放会话；频道更新页“今天 · 继续播放”卡片显示同一节目及同步进度线。 |
| AC-16 收藏/下载切节目再切回恢复 | 通过 | `evidence/t06570-ac16-fav-download.png`、`t06570-ac16-sibling.png`、`t06570-ac16-restored.png`；`t06570-detail.xml` | 在“今日要闻（11/28）”点收藏后为“已收藏”，点下载生成下载记录；左滑到“昨日回顾（11/27）”后收藏/下载均为默认态；右滑切回“今日要闻”后恢复“已收藏”，下载按钮恢复“重试下载”并保留同一条“已开启仅 Wi‑Fi 下载，请连接 Wi‑Fi 后重试”提示。下载成功链路另由 `MorningOfflineWorkerTest` 的 6 条 `COMPLETED` 离线包覆盖。 |
| AC-17 首页 ≥3 条今日速览且频道不重复 | 通过 | `evidence/t06570-ac17-briefs.png`；`HomeBriefUiTest#briefsRenderThreeRowsAndOpenDetail`、`HomeFlowTest#briefsShowThreeUniqueChannelsWithoutHeroDuplicate` | 今日速览三行完整可见：思考第 12 章（每日听书）、今日要闻（新闻早报）、晨读 041（英语晨读）；Hero 为 AI 周报（科技前沿），四个频道互不重复。 |
| AC-18 一键晨听 ≤5 条、去重、遵守 Wi‑Fi 策略 | 通过 | `evidence/t06570-ac17-briefs.png`、`t06570-ac18-toast2.png`；`HomeMorningListenUiTest` 3 项、`HomeFlowTest#morningQueueExcludesHeardDownloadedAndQueuedEpisodes` | 蜂窝网络下卡片文案为“蜂窝网络 · 仅加入队列，不自动播放”；点击“生成队列”后 Toast 为“已加入队列 4 条 · 蜂窝网络下未自动播放”，4 条未超过 5 条上限，队列不含已听/已下载/已在队列节目，页面同步出现队列 4 的继续收听卡。 |
| AC-19 逐句时间轴高亮与点击 seek | 通过 | `evidence/t06570-ac19-follow2.png`、`t06570-ac19-follow4.png`、`t06570-ac19-seek2.png`；`DetailScreenTest#timelineFollowHighlightsCurrentCueAndTapSeeks`；`ScriptTimelineTest` 3/3 | 打开文稿“跟随播放”，播放 `0:05` 时第一句（0:00）高亮“正在播放 0:00”；继续到 `0:08` 时第二句（0:06）自动高亮“正在播放 0:06”；点击第二句后进度从 0:00 跳到 0:06，高亮与进度一致。高亮索引由 `positionMs` 直接计算，无防抖/延时分支。 |
| AC-20 每日 06:30 条件预下载今日速览 + 继续收听前 3 条 | 通过 | `evidence/t06570-ac20-settings.png`、`t06569-settings-download.png`；`MorningOfflineGateTest` 4/4、`MorningOfflineScheduleTest` 3/3、`MorningOfflineSelectionTest` 4/4、`MorningOfflineWorkerTest#workerPreparesThreeBriefsAndThreeContinueItems` | 设置页“晨间离线包（R2）”开启，副标题为“每日 06:30 · Wi‑Fi + 充电 · 可用空间 >500MB”；门禁单测覆盖未启用、网络不可用、未充电、空间不足与 Ready；调度单测覆盖 06:30 边界；Worker 测试产出今日速览 3 条 + 继续收听 3 条，共 6 条 `COMPLETED`，并写入“已准备 6 条离线内容”。`t06569-settings-download.png` 为同一构建的上一批次实测，显示最近一次成功“11-28 20:03 · 已准备 6 条离线内容”。 |

## 自动化与回归

| 项目 | 结果 | 证据 |
| --- | --- | --- |
| 单元测试 `testDebugUnitTest` | `46/46`，`failures=0`、`errors=0`，`BUILD SUCCESSFUL in 1m 54s` | `evidence/t06570-unit-tests.txt` |
| 全量仪器测试 `connectedDebugAndroidTest` | `40/40`，`failures=0`、`errors=0`、`skipped=0`，`BUILD SUCCESSFUL in 7m 46s` | `evidence/t06570-connected-tests.txt`、`t06570-test-app.xml` |
| App 仪器套件 | `37/37`，`Time 271.054` | `evidence/t06570-test-app.xml` |
| core:data 仪器套件 | `1/1`，`Time 2.409` | `evidence/t06570-test-core-data.xml` |
| core:database 仪器套件 | `2/2`，`Time 4.719` | `evidence/t06570-test-core-database.xml` |
| 源码状态 | `apps/android` 无改动，最后提交 `f61c294` | `git status --short -- apps/android` 无输出 |

与本轮 AC 直接相关的仪器用例：

- AC-17：`HomeBriefUiTest#briefsRenderThreeRowsAndOpenDetail`、`HomeFlowTest#briefsShowThreeUniqueChannelsWithoutHeroDuplicate`
- AC-18：`HomeMorningListenUiTest#cellularWifiOnlyClickPassesQueueWithoutAutoplay`、`#wifiAllowsAutoPlayAndShowsCandidateCount`、`#allQueuedDisablesMorningListenCard`、`HomeFlowTest#morningQueueExcludesHeardDownloadedAndQueuedEpisodes`
- AC-19：`DetailScreenTest#timelineFollowHighlightsCurrentCueAndTapSeeks`
- AC-20：`MorningOfflineWorkerTest#workerPreparesThreeBriefsAndThreeContinueItems`、`MorningOfflineSettingsTest#toggleKeepDaysAndFailureReasonWriteThrough`

## 观察与边界

- AC-15 与 AC-16 本轮为模拟器人工操作取证，没有新增跨页播放/详情状态恢复的专用 Compose 集成用例；现有 `DetailViewModel` 将 `favoriteIds()` 与 `downloads()` 合并进 UI 状态，收藏与下载记录均按 episode 读取，故切节目后能按节目恢复。若后续要防回归，可补一条跨 episode 的详情集成测试。
- AC-16 的下载动作发生在“仅 Wi‑Fi 下载”开启、模拟器仅蜂窝网络时，因此记录为 `FAILED` 并显示重试提示；切换节目再切回后 `FAILED` 状态与错误文案均原样恢复。成功下载链路由 AC-20 的 6 条 `COMPLETED` 离线包与 Worker 测试覆盖，不把蜂窝策略拦截误判为下载缺陷。
- AC-19 的 300ms 要求按“播放位置越过句子边界后的下一帧高亮”验收，高亮索引直接由 `positionMs` 映射，无独立定时器或防抖；未用秒表做 300ms 阈值量化，模拟器帧调度与真机可能存在差异。
- AC-20 未真实等待到 wall clock 06:30，06:30 调度与条件门禁由 `MorningOfflineScheduleTest`、`MorningOfflineGateTest` 覆盖；Worker 测试直接执行工作体，验证选择数量、去重与 6 条完成记录。
- 模拟器在长时间连续验收后出现过系统级卡顿/ANR 提示的历史问题仍存在，本轮全量仪器测试未失败；真机性能仍由 `T06382` 承接，不计本轮新增 P0/P1。
- App 内“城市观察”真实数据缺失、退出登录/编辑资料仍为 Toast 的产品问题不在本轮 AC 范围，继续保持原单跟踪。

## 交付物

- 验收报告：`docs/design/android-ui-v2/T06570-AC-ACCEPTANCE-3.md`
- 关键截图：`evidence/t06570-ac15-home-mini.png`、`t06570-ac15-detail-playing.png`、`t06570-ac15-home-mini2.png`、`t06570-ac15-updates.png`、`t06570-ac16-fav-download.png`、`t06570-ac16-sibling.png`、`t06570-ac16-restored.png`、`t06570-ac17-briefs.png`、`t06570-ac18-toast2.png`、`t06570-ac19-follow2.png`、`t06570-ac19-follow4.png`、`t06570-ac19-seek2.png`、`t06570-ac20-settings.png`
- 自动化证据：`evidence/t06570-unit-tests.txt`、`t06570-connected-tests.txt`
- 语义证据：`evidence/t06570-detail.xml`、`t06570-mini.xml`、`t06570-queue.xml`、`t06570-scriptui.xml`、`t06570-dl2.xml`

## 完成判定

`T06570` 的六项 AC 已通过，单元测试 46/46、全量仪器测试 40/40，无新增 P0/P1。建议按 `done`（不带 verified）归档；最终 `verified` 由后续发布检查单统一判定。
