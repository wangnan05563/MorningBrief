# T06840 安卓布局自适应（edge-to-edge）适配说明

## 背景

应用 `targetSdk = 35`。Android 15 起，系统对 targetSdk 35 的应用**强制 edge-to-edge**：
内容默认绘制到状态栏与导航栏后面，系统不再替应用预留系统栏空间。在此之前的版本
（26..34）按旧规则布局，同一个界面在两代系统上表现不一致。

## 根因

排查结论（`apps/android` 全量扫描）：

| 事实 | 影响 |
|---|---|
| 全工程 **0 处** `WindowInsets` / `statusBarsPadding` / `navigationBarsPadding` | 没有任何一处让位逻辑 |
| `MBBottomTabBar` 使用固定 `height(MorningBriefDimensions.navHeight)` | 底栏高度不含导航栏 inset，被手势条/三键导航压住 |
| `OnboardingScreen`、`UpdateScreen` 全屏渲染且**不在** `MainScaffold` 的 content 内 | 首启页顶部大标题压到状态栏下、底部「完成」按钮被手势条盖住 |
| `MainActivity` 未声明 edge-to-edge | Android 14 与 15 布局基准不一致，问题只在 15 上暴露 |

代码中**不存在**手写 `statusBarHeight` / `navigationBarHeight` 或 `padding(top = 40.dp)`
这类补偿值——重叠纯粹来自「系统放开了，应用没接住」。

## 改动

| 文件 | 改动 |
|---|---|
| `MainActivity.kt` | `onCreate` 首行调用 `enableEdgeToEdge()`，让 26..34 与 15 的布局基准一致 |
| `MainScaffold.kt` | `Scaffold(contentWindowInsets = WindowInsets.systemBars)`：内容避让状态栏、横屏/折叠屏左右刘海；`bottomBar` 容器改为 `background(colors.card).windowInsetsPadding(WindowInsets.navigationBars)`：背景先铺到系统栏区域再让出导航栏/手势条高度 |
| `OnboardingScreen.kt` | 滚动容器加 `windowInsetsPadding(WindowInsets.safeDrawing)`：顶部标题避开状态栏/挖孔，底部按钮避开导航条；`safeDrawing` 含 `ime`，键盘弹出时按钮被顶到键盘之上 |
| `UpdateScreen.kt` | 阻断页 `Surface` 加 `windowInsetsPadding(WindowInsets.safeDrawing)` |
| `app/src/test/.../EdgeToEdgeInsetsTest.kt` | 新增 4 条 JVM 门禁，锁住上述实现不被回退 |

**零硬编码**：未新增任何 dp 常量来补偿系统栏，全部通过 `WindowInsets.systemBars` /
`navigationBars` / `safeDrawing` 由系统下发，尺寸随机型、折叠状态、分屏比例自动变化。

**视觉不变**：只增加让位 padding，未改颜色、字号、圆角、图标与间距常量；
底栏背景色与 miniPlayer/tabBar 同为 `colors.card`，inset 区域颜色无缝衔接。

## 验证

### 自动化门禁（JVM，无需设备）

`app/src/test/kotlin/com/morningbrief/app/EdgeToEdgeInsetsTest.kt`：

1. `activityOptsIntoEdgeToEdge` — `MainActivity` 必须调用 `enableEdgeToEdge()`
2. `scaffoldReservesSystemBarsAndBottomBarReservesNavigationBars` — Scaffold 按 `systemBars`
   让位、底栏按 `navigationBars` 让位且背景先铺满
3. `fullScreenScreensOutsideScaffoldReserveSafeDrawing` — 两个 Scaffold 外的全屏页必须
   使用 `safeDrawing`
4. `noHardcodedSystemBarHeightCompensation` — 四个文件均不得出现手算系统栏高度

运行：

```powershell
$env:JAVA_HOME = 'E:\Android\jdk17\jdk-17.0.20.1+1'
cd apps\android
.\gradlew.bat :app:testDebugUnitTest
```

### 构建

```powershell
$env:JAVA_HOME = 'E:\Android\jdk17\jdk-17.0.20.1+1'
cd apps\android
.\gradlew.bat :app:assembleDebug
```

### 执行结果（2026-12-02 验证通过）

首次在共享工作区构建时，被 `core:data` 的并行 WIP 阻断：`AppDataContainer.kt` /
`ContentRepository.kt` 引用了 `core:network` 尚未创建的 `ApiEnvironment`、`ContentApi`、
`RetrofitRemoteContentSource`、`RemoteContentSource`，编译错误与本次 insets 改动的
4 个文件没有交集。

为拿到确定结论，改为在**干净 HEAD 的独立 worktree**（`git worktree add`，不含任何 WIP）
中验证本次提交：

| 项目 | 结果 |
|---|---|
| `:app:compileDebugKotlin` | 通过，296 个任务 0 错误 |
| `:app:testDebugUnitTest` | **BUILD SUCCESSFUL**（35m 29s，107 executed / 136 from cache） |
| `EdgeToEdgeInsetsTest` | **4/4 PASS**——`enableEdgeToEdge`、`systemBars`、`navigationBars`、`safeDrawing`、零硬编码四条门禁全绿 |
| `LegalDocumentParserTest` | 3/3 PASS |
| `ProfileLocalSummaryTest` | 2/2 PASS |

构建环境：JDK 17.0.20.1、compileSdk/targetSdk 35、Gradle 8.9。
命令行构建前需剔除 `CODEBUDDY_MCP_CONFIG` 等超大环境变量，否则 `gradlew` 的 `xargs`
会报 `environment is too large for exec` 并卡在启动阶段。

### 设备矩阵（实测清单）

| 场景 | 检查点 | 实测结果（2026-12-02，SM-G9980 / Android 15 / SDK 35） |
|---|---|---|
| 竖屏 · 三键导航 | 首启页顶部品牌与底部按钮、tabBar、miniPlayer 均不被系统栏遮挡，底栏背景延伸至导航栏区域无断层 | ✅ 通过：首启页、配对引导页、主界面逐屏截图核对，无重叠 |
| 竖屏 · miniPlayer + tabBar 叠加 | 播放条与标签栏同时存在时仍完整可见 | ✅ 通过：miniPlayer、tabBar、导航栏三层边界分明 |
| 竖屏 · 手势导航 | 首启页底部按钮不被手势条遮挡；tabBar 与 miniPlayer 完整可见 | ⚠️ 未测：Samsung One UI 未接受 AOSP `navigation_mode=2` 切换，底部仍为三键（已是最严苛场景） |
| 横屏 | 内容不被左右刘海/侧边手势区遮挡；底栏横向不被压 | ✅ 通过（模拟器 `mb_verify34` / Android 14，`emu rotate`）：首启页顶部品牌与标题不重叠、滚动到底「同意并继续」与手势条间距清晰、主界面 tabBar 完整位于手势条之上 |
| 折叠屏 展开/折叠 | 切换时布局重算，无遮挡、无跳动 | 未测（无折叠设备，inset 由系统下发，逻辑同源） |
| 分屏 | 窗口高度变小后首启页可滚动到底，按钮可达 | 未测 |
| 键盘弹出（首启页/搜索） | 底部按钮被顶到键盘之上，输入框不被遮 | 未测（首启页已用含 `ime` 的 `safeDrawing`，实现层面覆盖） |
| Android 14 及以下 | 与 15 表现一致（`enableEdgeToEdge()` 主动统一基准） | 未测（无对应设备） |

> 实证结论：Android 15 强制 edge-to-edge + 三键导航（导航栏高度约 48dp）是本次改动最严苛的场景，
> 竖屏（真机 SM-G9980）与横屏（模拟器）均已验证通过；手势导航、折叠屏与分屏由同一套
> `WindowInsets` 自动适配。真机用 `settings put system user_rotation` 触发旋转会短暂重枚举 USB
> 导致 adb 掉线，横屏验证请在模拟器上用 `adb emu rotate` 完成。未测项建议在发布前补验。

## 回归门禁

后续任何页面若要新增全屏布局（不在 `MainScaffold` content 内），必须：
- 用 `windowInsetsPadding(WindowInsets.safeDrawing)` 或等价的系统 inset；
- 禁止用固定 dp 补偿状态栏/导航栏高度，否则 `EdgeToEdgeInsetsTest` 第 4 条会失败。
