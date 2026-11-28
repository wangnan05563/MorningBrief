# T06568 全量 AC 验收与回归（1/3）— NFR-01 / NFR-02 验收报告

- 任务：`[PRD] 全量AC验收与回归（1/3）（续1）`
- 日期：2026-11-28（模拟器本地日期；宿主已跨 00:00）
- 环境：`emulator-5590`，API 34 / Android 14，`sdk_gphone64_x86_64`，覆盖分辨率 `1080x2340 / 480dpi`；无物理真机
- 范围：`NFR-01（矩阵 NFR-04）`、`NFR-02（矩阵 NFR-05）`；同时执行全量 Android 回归
- 结论：**NFR-02 通过；NFR-01 在模拟器上不达标且掉帧不可判定**，因此本任务建议 `done`，不标 `verified`

## 需求验收矩阵

| PRD 编号 | 矩阵编号 | 验收准则 | 结论 | 主要证据 |
| --- | --- | --- | --- | --- |
| NFR-01 | NFR-04 | 首页缓存首帧 ≤0.5s、冷启动 ≤1.5s、掉帧 <1% | **模拟器不达标 / 掉帧不可判定** | 冷启动 5 次 3.99–6.03s；HOT 1.29s；`home_content` 样本 9.87s、13.40s；gfxinfo 仅 6 帧无效 |
| NFR-02 | NFR-05 | 200% 字体不截断、触控目标 ≥48dp、TalkBack 语义 | **通过** | `AccessibilityT06568Test` 4/4；200% 首页/详情截图与 UI 边界；全量 37/37 |

## NFR-01：启动与流畅度

### 已落地实现

- `apps/android/app/src/main/kotlin/com/morningbrief/app/StartupTiming.kt`：新增启动计时锚点，记录 Activity 创建到首页内容完成、以及进程启动到首页内容完成的耗时。
- `MainActivity.kt`：`onCreate` 开始时打点。
- `MainScaffold.kt`：首页首次内容完成时调用 `reportFullyDrawn()`，并输出 `MorningBriefStartup: home_content activity_ms=… process_ms=…`；使用一次性标记避免重复上报。
- `HomeScreen.kt`：`HomeRoute/HomeScreen` 增加 `onFirstContent`，仅在 `loading=false` 后触发一次。

### 实测数据（release，签名 debug keystore）

冷启动 5 次，`am start -W`：

| 次数 | LaunchState | TotalTime | WaitTime |
| --- | --- | --- | --- |
| 1 | COLD | 5881ms | 6042ms |
| 2 | COLD | 3994ms | 4067ms |
| 3 | COLD | 4501ms | 4520ms |
| 4 | COLD | 5218ms | 5477ms |
| 5 | COLD | 6029ms | 6061ms |

- 中位数 `TotalTime=5218ms`，最小值 3994ms，全部远高于 PRD `≤1500ms`。
- 热启动一次 `HOT TotalTime=1292ms`，仍高于缓存首帧 `≤500ms`。
- 首页首帧日志两个有效样本：`activity_ms=13403 / process_ms=14096`、`activity_ms=9868 / process_ms=12323`；均远高于 1.5s。
- 早期含引导流程的 `activity_ms=194204` 样本不纳入结论。

**关于 `HomeFlowTest#cachedHomeFlowIsReadyUnder500ms`**：该用例在本轮全量回归中通过，但其断言是“Room 缓存二次读取 <500ms”，且首次查询已预热 Room；它不能等价于 UI 首帧、冷启动或真机端到端启动。报告中按“缓存读取层替代证据”记录，不作为 NFR-01 通过依据。

**掉帧 <1%**：`dumpsys gfxinfo` 仅采集到 6 帧且 100% janky。release 首页无 demo 数据、列表几乎不产生新帧，样本没有统计意义，不能据此判定达标或不达标。本轮未建立 Macrobenchmark 真机基准，故“不可判定”。

**判定**：NFR-01 的实现与埋点已落地，但模拟器性能不满足目标；真机 P90/掉帧验收由既有阻塞单 `T06382` 承接，本任务不伪标通过。

## NFR-02：无障碍与 200% 字体

### 已落地修复

- `MorningBriefComponents.kt`
  - `MBChip` 外层触控区提升到 48dp，并用 `selectable` 暴露选中态；视觉胶囊仍保持 32dp。
  - `MBCapsuleNav` 右侧胶囊行由固定 32dp 改为固定 48dp。**注意**：本轮第一次改成 `heightIn(min=48dp)` 后，子项 `fillMaxHeight` 把导航行撑满全屏（语义树高度 2220px、内容区 top=2340），已改为 `height(48dp)` 修复；该问题由频道更新回归用例暴露。
  - `MBBottomTabBar` 改用 `selectable`，TalkBack 可读出 Tab 选中态。
  - 迷你播放器标题/状态放宽到 2 行并加 `mini-player-status`，播放/暂停/下一集补 `contentDescription`；“继续”按钮提升到 48dp。
- `HomeScreen.kt`
  - `MBBrandMark` 由固定 34dp 方块改为 `defaultMinSize(34dp)` + 内边距自适应，并设 `brand-mark` 与 “MorningBrief” 语义。
  - Hero 标题移除 `maxLines=2` / Ellipsis，加 `hero-title` tag；Hero“开始收听”按钮 48dp。

### 验证结果

- `AccessibilityT06568Test` 4/4 通过，`Time 48.737`：
  - 首页可点击节点均 ≥48dp；
  - 迷你播放器标题、状态、播放/暂停/下一集具备 TalkBack 文案；
  - 底部 Tab 暴露 selected 状态；
  - 200% 字体下 Hero 标题不截断、品牌方块自适应。
- 200% 字体实机截图与 UI 边界（`font_scale=2.0`，debug demo 内容）：
  - 首页问候 `早上好，今天有 4 条新声音` bounds `[48,451][1032,737]`，右边界 1032 < 1080，未截断；
  - 详情 Hero 标题 `AI 周报：端侧模型与轻量智能体` bounds `[48,538][1032,824]`，完整落在屏内；
  - 搜索入口 `[180,1578][960,1690]`、频道 Chip `[84,1746][240,1858]` 均 ≥48dp 高。
- 字体已恢复 `font_scale=1.0`。

**判定**：NFR-02 通过。

## 回归结果与缺陷处置

- 全量 `am instrument`：**37 tests，OK，Time 331.905s**。
- 修复过程中发现并闭环两个失败：
  1. `AcceptanceT06567Test#updatesCategoryFiltersCardsAndKeepsSelectedTab`：根因是 `MBCapsuleNav` 的 48dp 触控行用 `heightIn` 导致 Row 被 `fillMaxHeight` 子项撑满屏幕（语义树证据 `t06568-nav-header-bug-tree.txt`：导航高 2220px、`updates-screen` top=2340、零高度）。改为固定 48dp 后通过。
  2. `MorningOfflineWorkerTest#workerPreparesThreeBriefsAndThreeContinueItems`：模拟器只有蜂窝网络且 `wifiOnlyDownload` 默认 true，Worker 按设计返回 retry；测试断言关注离线包编排而非网络类型，fixture 显式 `setWifiOnlyDownload(false)` 后通过。该失败不是 App 离线包逻辑回归。
- 频道更新用例等待上限由 10s 调整为 30s，仅用于兼容慢速模拟器；根因修复后单跑 20.696s 通过。

## 构建、安装与产物

- debug 主包与测试包：`BUILD SUCCESSFUL in 1m41s`；安装到 `emulator-5590`。
- release：`:app:assembleRelease` `BUILD SUCCESSFUL in 7m35s`；产物先为 `app-release-unsigned.apk`，用 `zipalign` + `apksigner` + debug keystore 签名得到 `app-release.apk`，`apksigner verify` 证书 `CN=Android Debug`。
- release 安装信息：`versionName=1.0.0`，`lastUpdateTime=2026-11-28 20:15:58`，签名 `PackageSignatures{version:3}`。
- APK SHA256：`84ABE5DD82D2E2395D478C63B55A22710843068C9AE473D046FEBA3D58D39164`。
- release 首页为真实空态（`DemoContent` 仅 debug 注入），完成隐私/引导后显示“今天还没有更新的节目”，导航与触控布局正常。

## 证据索引

均在 `docs/design/android-ui-v2/evidence/`：

- `t06568-performance-cold-final.txt`：release 5 次冷启动原始输出
- `t06568-startup-final.txt`：`MorningBriefStartup` 两个首帧样本
- `t06568-gfxinfo.txt`：6 帧无效 jank 样本
- `t06568-accessibility-final.txt`：无障碍 4 测通过
- `t06568-alltests-final.txt`：全量 37 测通过
- `t06568-rerun-updates.txt`、`t06568-rerun-offline-worker.txt`：两个失败单测重跑通过
- `t06568-nav-header-bug-tree.txt`：导航撑满屏幕的语义树根因证据
- `t06568-build-debug-final.txt`、`t06568-build-release-final.txt`：最终构建日志
- `t06568-release-home3.png`：release 签名包安装后首页
- `t06568-font200-home-final.png`、`t06568-font200-home.xml`：200% 字体首页截图与边界
- `t06568-font200-detail-final.png`、`t06568-font200-detail.xml`：200% 字体详情 Hero 标题边界

## 限制与后续

- 无物理真机，NFR-01 的真机冷启动 P90、帧率/jank 不能在模拟器上形成有效结论；由 `T06382` 承接，不把模拟器数据外推为真机结论。
- release 空态导致 jank 采样无有效帧；后续真机基准需配合可复现的数据注入或 Macrobenchmark，不在本单扩范围。
- 未决产品问题（历史遗留，不属本单）：PRD “城市观察”示例频道无真实数据；退出登录/编辑资料仍为 Toast 演示。若最终验收要求真实账号行为，需另单处理。
