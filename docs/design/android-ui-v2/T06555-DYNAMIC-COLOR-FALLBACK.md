# T06555 动态色回退机制

## 根因

`MorningBriefTheme` 直接在 Composable 组合阶段调用 `dynamicLightColorScheme` / `dynamicDarkColorScheme`，没有异常边界：取色资源异常会中断组合；没有诊断事件；系统不支持动态色时只有版本分支，没有可测试的统一回退函数。

## 影响范围

- 全 App Material 主题：普通控件主色、动态取色开关。
- 不改变品牌色定义；Hero、页面底、卡片、Sunrise 继续使用品牌语义色。播放、下载、后端无改动。

## 修复

1. 新增 `core/designsystem/src/main/kotlin/com/morningbrief/core/designsystem/DynamicColorFallback.kt`
   - `resolveDynamicColorScheme`：关闭动态色或 SDK < 31 时直接返回 `LightColors`/`DarkColors`。
   - SDK ≥ 31 时在 `try/catch(Exception)` 内取系统动态色，仅复制 `primary`、`onPrimary`、`primaryContainer`、`onPrimaryContainer`、`secondary`、`onSecondary` 六个普通控件令牌；`background`、`surface` 与语义色保持品牌。
   - 取色抛异常时回调诊断并回退完整品牌 `ColorScheme`，不会中断组合。
2. 新增 `ThemeDiagnostics`
   - 记录 `event=dynamic_color_fallback type=<异常类> message=<截断信息>`。
   - 写 `Log.w("MorningBriefTheme", ...)`，内存保留最近 5 条，提供 `recent()` / `clear()`。
3. `MorningBriefTheme` 改为 `remember(context, darkTheme, dynamicColor)` 调用统一解析函数，避免每次重组重复取色或重复记录。
4. `LightColors` / `DarkColors` 从文件私有改为模块内可见，供回退解析复用；品牌色值本身未改。
5. 测试
   - `core/designsystem/src/test/.../DynamicColorFallbackTest.kt`：5 项单测。
   - `app/src/androidTest/.../ThemeDiagnosticsTest.kt`：在 Android 运行时记录 7 次事件，断言只保留最近 5 条且内容包含事件名和异常信息。

## 验证

### 单元测试

`:core:designsystem:testDebugUnitTest`：`tests=5 skipped=0 failures=0 errors=0`，`BUILD SUCCESSFUL in 26s`（`E:/t06555-unit-test2.log`）。

覆盖场景：

1. SDK 30（不支持动态色）不调用取色器，返回亮色品牌主色与品牌页面底。
2. 动态色开关关闭时不调用取色器，返回品牌主色。
3. 亮色取色抛 `IllegalStateException`：回退品牌主色与品牌页面底，诊断回调收到 1 个异常。
4. 暗色取色抛 `IllegalArgumentException`：回退暗色品牌主色 `0xFF9CC7E8` 与暗色页面底。
5. 取色成功：普通控件 `primary/onPrimary` 使用动态色，`background` 保持品牌页面底，`LightMorningBriefColors.heroEnd` 仍等于品牌深蓝 `0xFF24485F`。

### 仪器测试

`:app:connectedDebugAndroidTest`：12 tests、`0 skipped`、`0 failed`，`BUILD SUCCESSFUL in 1m 37s`（`E:/t06555-ui-test1.log`）。

- `ThemeDiagnosticsTest.fallbackEventsAreRecordedAndBounded` 已执行并通过。
- 日志实际出现 7 条 `event=dynamic_color_fallback type=IllegalStateException message=wallpaper palette unavailable #0..#6`（`docs/design/android-ui-v2/evidence/t06555-diagnostic-events.txt`）；内存列表按设计只保留最近 5 条。

### 设备正常路径回归

- `emulator-5554`、Android 14、1920×1080、`com.morningbrief.app.debug`。
- 设置页动态取色开启，主题「系统」：自动连播开关轨道像素仍为 `rgb(73,93,146)`，主题选中胶囊仍为品牌 `rgb(63,108,143)`，Hero 品牌渐变不变。
- 证据：`docs/design/android-ui-v2/evidence/t06555-dynamic-normal.png`。

构建：`:app:compileDebugKotlin`、`:app:assembleDebug` 均 `BUILD SUCCESSFUL in 2m 6s`（`E:/t06555-build1.log`）。

## 边界

- 当前仅有 Android 14 模拟器，无法在真机/API 30 设备上触发系统取色失败；失败分支由 5 项 JVM 单测和 Android 运行时诊断测试覆盖，正常路径由 Android 14 实机回归。未伪造异常截图。
- 动态色只影响普通 Material 控件，品牌 Hero 与页面底始终回退品牌色，符合 REQ-014。
