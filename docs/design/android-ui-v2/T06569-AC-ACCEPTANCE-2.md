# T06569 全量 AC 验收与回归（2/3）

日期：2026-11-28
范围：`T06569` 任务详情中的 AC-08、AC-09、AC-10、AC-11、AC-13、AC-14（矩阵编号 AC-37、AC-38、AC-39、AC-40、AC-42、AC-43）。
设备：`hud1080_small`，Android 14 / API34，1080×2340，480dpi（3x），debug APK（`com.morningbrief.app.debug`），模拟器 `emulator-5590`。

## 结论

- 六项 AC 全部通过；本轮为验收取证，不新增功能、无源码改动。
- 定向仪器测试 **7/7 通过**（`failures=0`、`errors=0`，`time=87.217s`）；动态取色单元测试 **5/5 通过**（`time=0.505s`）。
- 全量回归沿用 `T06568` 的 **37/37 通过**（`Time 331.905`），因为 `T06568` 的 commit `a238794` 之后本轮没有修改 `apps/android` 源码。
- 本轮 AC 范围内未发现新的 P0/P1；无新增缺陷单。
- 调试包在模拟器冷启动耗时 24.153s，强制停止重启期间出现过一次系统 ANR 提示，点击“等待”后正常进入并完成 AC-14 验证。这与 `T06568` 已记录的模拟器性能问题同源，真机性能仍由 `T06382` 承接，不计为本轮新增 P0/P1。
- 本单只是 2/3 验收批次：发布级检查整体仍未通过，`T06570-T06573` 与阻塞单 `T06382/T06383/T06385` 尚未闭环。

## AC 结果

| AC | 结果 | 证据 | 说明 |
| --- | --- | --- | --- |
| AC-08 最新/最早排序与标签同步 | 通过 | `evidence/t06569-updates-all.png`、`t06569-updates-earliest.png`、`t06569-updates-tech-earliest.png` 及对应 XML | “最新”选中时显示“今天”的 AI 周报（科技前沿）、思考（每日听书）、今日要闻（新闻早报）；点击后按钮文案变“最早”，列表切到“昨天”的思考第 11 章（每日听书）、产品观察（科技前沿）、昨日回顾（新闻早报），每张卡的频道标签与内容一致。再筛“科技前沿”，仅保留两条科技卡，标签同步。 |
| AC-09 我的页骨架 | 通过 | `evidence/t06569-profile-listen.png`、`t06569-profile.xml`、`t06569-profile-news.png`、`t06569-profile-stats.png`、`t06569-profile-course.png` | Hero 头像/游客听众/本地同步时间可见；四项统计 1450、42、18、7；“资讯/听书/课程/统计”四 Tab；收听、收藏、频道、下载、偏爱五快捷入口；听书/资讯/课程面板均为白卡。 |
| AC-10 分类 Tab 切换与默认听书 | 通过 | `evidence/t06569-profile-listen.png` 与 `t06569-profile-news/stats/course.png`；`ProfileScreenTest#tabsSwitchPanelsAndListenIsDefault` | 进入我的页默认选中“听书”；点击资讯、统计、课程后面板对应切换，选中态、内容与图表同步更新。 |
| AC-11 设置页分组 | 通过 | `evidence/t06569-settings-top.png`、`t06569-settings-download.png`、`t06569-settings-privacy.png`；`SettingsScreenTest#allSettingsGroupsRender` | 外观（主题模式、动态取色）、播放（自动连播、Wi‑Fi、跳过静音、音量增强）、下载与存储（Wi‑Fi 下载、自动下载、晨间离线包、保留天数、配额）、通知与隐私、关于、危险操作六组齐全，组标题与分隔层级清晰。 |
| AC-13 动态取色与 Hero 品牌色 | 通过 | `evidence/t06569-color-pixels.txt`、`t06569-profile-dynamic-on/off.png`、`t06569-settings-dynamic-on/off.png`；`DynamicColorFallbackTest` 5/5 | 关闭再打开动态取色后，设置页常开开关轨道由 `#3F6C8F`（品牌主色）变为 `#495D92`（壁纸动态主色）；我的页 Hero 背景 `#182C3F`、柱状区 `#214158` 在开关前后完全一致，品牌 Hero 未被动态色改写。 |
| AC-14 任意开关重启保持 | 通过 | `evidence/t06569-settings-before-restart.xml`、`t06569-settings-after-restart.xml`、`t06569-settings-restored.xml` 及前后截图 | 重启前将“跳过静音”由关改开，动态取色保持开；`am force-stop` 后重新启动，两个开关仍分别为开/开，状态与操作前一致；验证后已将“跳过静音”恢复为关，动态取色保持开。 |

## 自动化与回归

| 项目 | 结果 | 证据 |
| --- | --- | --- |
| 定向仪器测试 `ProfileScreenTest + SettingsScreenTest + ProfileRoutingTest` | `7/7`，`BUILD SUCCESSFUL in 3m 12s` | `evidence/t06569-targeted-tests.txt`、`t06569-targeted-gradle.txt`、`TEST-hud1080_small…xml` |
| 动态取色单元测试 `DynamicColorFallbackTest` | `5/5`，0.505s | `evidence/t06569-targeted-tests.txt` |
| 全量仪器回归（T06568 基线） | `37/37`，`Time 331.905` | `evidence/t06568-alltests-final.txt` |
| 源码状态 | 无改动，最后提交 `a238794` | `git status --short -- apps/android` 无输出 |

定向测试全部在 `hud1080_small` API34 上执行；`ProfileScreenTest` 覆盖我的页 Hero、四统计、默认听书、分类切换、五快捷入口、白卡动作，`SettingsScreenTest` 覆盖六分组与主题写入，`ProfileRoutingTest` 覆盖快捷入口路由。

## 观察与边界

- AC-08 的排序正确性目前由 UI 截图与语义树人工核对，没有专用自动化排序用例；后续若要防回归，可补 `updates-sort` 的 Compose 测试。
- AC-13 的动态色来自模拟器壁纸调色板，颜色值只能在当前模拟器上复现；品牌 Hero 不变的判定已用同一坐标像素对比，不依赖肉眼。
- AC-14 的“重启”是应用进程级 `force-stop` 后重启，不是整机重启；DataStore 持久化路径已覆盖。
- 性能、7 天稳定性、发布检查单分别由 `T06382`、`T06383`、`T06385` 承接，本单不重复新建派生单。
- App 内“城市观察”真实数据缺失、退出登录/编辑资料仍为 Toast 的产品问题不在本轮 AC 范围，继续保持原单跟踪。

## 交付物

- 验收报告：`docs/design/android-ui-v2/T06569-AC-ACCEPTANCE-2.md`
- 关键截图：`evidence/t06569-updates-all.png`、`t06569-updates-earliest.png`、`t06569-updates-tech-earliest.png`、`t06569-profile-listen.png`、`t06569-profile-news.png`、`t06569-profile-stats.png`、`t06569-profile-course.png`、`t06569-settings-top.png`、`t06569-settings-download.png`、`t06569-settings-privacy.png`、`t06569-profile-dynamic-on/off.png`、`t06569-settings-before/after-restart.png`
- 自动化证据：`evidence/t06569-targeted-tests.txt`、`t06569-targeted-gradle.txt`、`t06569-color-pixels.txt`
- 语义证据：`evidence/t06569-updates-*.xml`、`t06569-profile.xml`、`t06569-settings-top/download/privacy.xml`、`t06569-settings-before/after-restart.xml`

## 完成判定

`T06569` 的六项 AC 已通过，定向测试 7/7、动态色单测 5/5、全量基线 37/37，无新增 P0/P1。建议按 `done`（不带 verified）归档；最终 `verified` 由后续发布检查单统一判定。
