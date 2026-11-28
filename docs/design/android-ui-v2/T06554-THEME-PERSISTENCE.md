# T06554 主题切换与持久化

## 结论

设置页亮/暗/系统三档主题与动态取色开关均已接入 `SettingsDataStore`，切换后全页即时生效，强制停止并重启后保持。新增所有设置项统一写入失败提示：写入异常时不产生新值，开关回到操作前状态并 Toast「设置保存失败，已恢复原状态」。

## 代码

- `apps/android/app/src/main/kotlin/com/morningbrief/app/SettingsScreen.kt`
  - 抽出 `persistSetting` 统一包装九处 DataStore 写入（主题、动态色、播放、下载、通知）。
  - `runCatching` 捕获写入异常；DataStore 不发出新值时 UI 自动保持原状态，并提示失败。
  - 主题分段增加稳定语义标签 `setting-theme-light/dark/system`，供仪器测试定位。
- `apps/android/app/src/androidTest/kotlin/com/morningbrief/app/SettingsScreenTest.kt`
  - 新增 `themeModeWritesThroughToDataStore`：点击「暗」后轮询 DataStore 直至 `themeMode=dark`，断言写穿成功，再恢复「系统」。
- `MainActivity.kt` 保持既有实现：`themeMode` 映射为 `darkTheme`，`dynamicColor` 传入 `MorningBriefTheme`；主题选择由 DataStore Flow 驱动，不需要额外本地状态。

## 验收对照

- AC-12：亮/暗/系统三档切换全页即时生效并持久化，重启后保持。
  - 亮色：`t06554-theme-light.png`
  - 暗色：`t06554-theme-dark.png`
  - 暗色重启后设置页仍为暗色且「暗」选中：`t06554-theme-dark-persist.png`；重启后首页同为暗色。
  - 系统模式重启后「系统」选中且跟随系统亮色：`t06554-theme-system-persist.png`。
- AC-13：动态取色开关改变普通控件颜色，Hero 保持品牌色。
  - 关闭动态色：`t06554-dynamic-color-off.png`；开启动态色：`t06554-theme-system-dynamic-on.png`。
  - 同一「自动连播」开启状态像素采样：动态色开启轨道为 `rgb(73,93,146)`，关闭为品牌 `rgb(63,108,143)`，说明普通控件主色随动态色变化。
  - 主题选中胶囊在两种状态下均为 `rgb(63,108,143)`，Hero 渐变保持品牌深蓝，未被打散。
- AC-14：任意开关重启后与操作前一致。
  - 关闭「自动连播」：`t06554-autoplay-off.png`；强制停止并重启后仍关闭：`t06554-autoplay-restart-off.png`。
  - 验证后已恢复开启。

## 构建与测试

- `:app:compileDebugKotlin`、`:app:compileDebugAndroidTestKotlin`、`:app:assembleDebug`：`BUILD SUCCESSFUL in 1m 27s`（`E:/t06554-build1.log`）。
- `:app:connectedDebugAndroidTest`：11 tests，`0 skipped`、`0 failed`，`BUILD SUCCESSFUL in 1m 26s`（`E:/t06554-ui-test1.log`）。包含既有详情/设置用例与新增 DataStore 写穿用例。
- 实机：`emulator-5554`、Android 14、1920×1080、包 `com.morningbrief.app.debug`。

## 边界

- 动态取色依赖 Android 12+ 系统取色；Android 11 及以下的品牌色回退与取色异常诊断属于 T06555，本任务未提前收口。
- 设置页视觉与分组属于 T06553；本任务只补状态写入失败提示与持久化验证，不改数据模型。
