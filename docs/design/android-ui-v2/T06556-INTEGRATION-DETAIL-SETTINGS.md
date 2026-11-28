# T06556 详情与设置联调报告

日期：2026-11-28
范围：Android UI V2 详情页、设置页与跨页状态；对应 PRD §4.5、§7.3、§7.4，验收 AC-15（矩阵 AC-44），并复核旅程 C/E。

## 结论

- 旅程 E 可完整走通：我的 → 偏爱 → 设置播放分组 → 外观/播放/下载与存储/通知与隐私；主题与开关即时生效、重启保持。
- 旅程 C 沿用 T06561 已验证路径：默认听书、收听记录、频道更新、我的偏爱、统计面板均可达。
- AC-15 在最终包上复核通过：详情播放 0:18/0:20 → 自动切下一条 → 首页迷你播放器“已暂停 0:20/0:20” → 频道更新继续卡满进度与队列数 2 + 底部迷你播放器同步。
- 联调发现并修复 2 个问题：详情顶部下滑触发两次返回；首页缓存性能测试把 Room 首次打开计入 500ms 断言。

## 问题与修复

### 1. 详情顶部下滑连续返回两次

**现象**：从频道更新进入详情，在顶部下滑一次，落到首页而不是来源页“频道更新”；从首页进入时一次下滑也可能越过首页。

**根因**：`DetailScreen` 的下滑返回用 `downPull` 累计位移，达到 82dp 后清零并调用 `onBack()`，但没有锁定本次手势。手势继续下拉的剩余位移再次累计到 82dp，触发第二次 `popBackStack`，一次手势弹出两层。

**修复**：
- `feature/detail/.../DetailScreen.kt` 增加 `backTriggered` 一次性闩锁；达到阈值只回调一次，手势结束后在 `onPostFling` 复位，允许下一次手势再次返回。
- `DetailScreenTest.verticalSwipeDownAtTopGoesBack` 由布尔断言改为计数，断言恰好回调 1 次。

**验证**：修复前 `t06556-updates-back-before-fix.png` 落到首页；修复后 `t06556-updates-back-fixed.png` 回到频道更新，并保留“科技前沿 / 最新 / 队列 / 全部”筛选。

### 2. 首页缓存性能测试首次 Room 打开超时

**现象**：全量 17 项测试首跑 16/17，`HomeFlowTest.cachedHomeFlowIsReadyUnder500ms` 以 `cache read took 648ms` 失败。

**根因**：用例先播种再直接计时首次 `episodes().first()`。此时 Room 可能仍在建库/打开连接，冷启动成本被计入“缓存读取”断言，和用例名要验证的热缓存读取不是同一件事。

**修复**：`HomeFlowTest` 在计时前先完成一次 `episodes().first()` 预热，再测第二次读取；500ms 阈值与缓存语义保持不变。

**验证**：全量重跑 17/17，0 skipped、0 failed。

## 功能走查

### 详情手势

最终包、`emulator-5554`、Android 14、1920×1080：

1. 首页点击“开始收听”打开「AI 周报：端侧模型与轻量智能体」详情。
2. 封面区左滑切换到「产品观察：效率工具的下一站」，日期 11月27日、时长 18:20。
3. 右滑回到「AI 周报」，标题、日期、20:00 时长恢复。
4. 顶部下滑返回首页。
5. 频道更新筛选“科技前沿”后打开「AI 周报」，顶部下滑返回频道更新，筛选与排序保留。

### 旅程 E 设置

1. 我的页点击“偏爱”，直接进入设置页播放分组；自动连播、仅 Wi-Fi 自动播放、跳过静音、音量增强可见。
2. 上滑到外观：主题模式“亮/暗/系统”与动态取色（演示）。
3. 点“暗”即时切换全页深色；动态取色关闭后普通控件由动态蓝紫回到品牌蓝，Hero 仍保持品牌色。
4. 强制停止并重启：首页与设置仍为暗色，说明主题写入持久化。
5. 切回“系统”，动态取色恢复开启；关闭自动连播后再次重启，设置页仍为关闭，随后恢复开启。
6. 继续下滑可见下载与存储（仅 Wi-Fi 下载、自动下载新节目、存储配额）和通知与隐私（播放通知、隐私政策）。

### AC-15 四页同步

1. 首页“开始收听”进入详情，播放卡显示“正在播放 0:18/0:20”。
2. 顶部下滑回首页，迷你播放器已随自动连播切到「产品观察」，显示“已暂停 · 0:20/0:20”。
3. 切到频道更新，继续播放卡显示同一节目且进度条走满；队列标记为 2；底部迷你播放器仍为同一节目和 0:20/0:20。
4. 详情播放条、首页继续收听/迷你播放器、频道更新进度环均来自同一播放状态，未出现各页进度分叉。

### 对比度

新增 `ThemeContrastTest`，按 WCAG 相对亮度公式校验 15 组语义色组合，断言普通文本对比度 ≥ 4.5:1。关键结果：

| 组合 | 对比度 |
| --- | --- |
| 亮色 textPrimary / page | 14.87 |
| 亮色 textSecondary / page | 4.55 |
| 亮色 brand / card | 5.60 |
| 亮色 brand / brandSoft | 4.90 |
| 亮色 heroInk / heroEnd | 8.85 |
| 亮色 danger / card | 5.62 |
| 暗色 textPrimary / card | 15.23 |
| 暗色 textSecondary / card | 6.33 |
| 暗色 brand / card | 9.47 |
| 暗色 brand / brandSoft | 8.22 |
| 暗色 heroInk / heroEnd | 13.71 |
| 暗色 danger / card | 9.97 |

全部组合 ≥ 4.5，最低为亮色次要文字在页面灰底上的 4.55。动态取色只替换普通 Material 控件的主色令牌，页面底、卡片、Hero 与危险色仍走品牌语义色，因此上述品牌组合仍适用于动态色开启态。

## 构建与测试

- 构建：`:app:assembleDebug :app:compileDebugAndroidTestKotlin`，`BUILD SUCCESSFUL in 2m 20s`（`E:/t06556-build1.log`）。
- 详情定向：4/4，0 skipped、0 failed，`BUILD SUCCESSFUL in 2m 15s`（`E:/t06556-test-detail.log`）。
- 全量仪器：17/17，0 skipped、0 failed，`BUILD SUCCESSFUL in 3m 58s`（`E:/t06556-test-full2.log`）；首跑 16/17 的冷启动失败见 `E:/t06556-test-full.log`，修复后重跑通过。
- 设计系统单测：6/6（`ThemeContrastTest` 1 + `DynamicColorFallbackTest` 5），0 failures（`E:/t06556-unit-all.log`、`E:/t06556-unit-test.log`）。

## 证据

- 详情：`evidence/t06556-detail-before.png`、`detail-next.png`、`detail-prev.png`、`detail-back-home.png`
- 来源返回缺陷：`evidence/t06556-updates-tech.png`、`updates-back-before-fix.png`、`updates-back-fixed.png`
- 设置：`evidence/t06556-settings-playback.png`、`settings-top.png`、`settings-dark.png`、`settings-dynamic-off.png`、`theme-dark-persist.png`、`autoplay-off.png`、`autoplay-restart-off.png`、`settings-download.png`、`settings-privacy.png`
- AC-15：`evidence/t06556-ac15-detail-playing.png`、`ac15-home-mini.png`、`ac15-updates-progress.png`

## 边界

- 动态取色失败回退仍只有 JVM 单测与 Android 运行时诊断测试覆盖，模拟器为 Android 14，未在 API 30 或取色异常设备做 UI 截图。
- 对比度验证的是品牌语义色常量；系统动态取色由平台生成，未逐台设备采样。
- AC-15 的 0:20 为演示音频实际长度；节目元信息 20:00/18:20 为夹具差异，未伪造真实时长。
- 未新增设置项、详情功能或业务接口；退出登录/编辑资料仍为演示 Toast。
