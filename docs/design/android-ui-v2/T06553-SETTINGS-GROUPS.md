# T06553 设置页分组报告

日期：2026-11-28
范围：`apps/android` 设置页（Android UI V2）
对应需求：PRD 7.4；AC-11

## 1. 目标

把原先散落在“我的”页长列表中的设置项收口为独立设置页，按 PRD 7.4 分为外观、播放、下载与存储、通知与隐私、关于、危险操作六组，并接入账号卡、存储配额与设置入口。验收标准为设置页分组清晰、可渲染。

## 2. 实现

### 2.1 新增设置页

文件：`D:/code/otherProjects/MorningBrief/apps/android/app/src/main/kotlin/com/morningbrief/app/SettingsScreen.kt`

- 顶部使用 `MBCapsuleNav`：返回、标题“设置”、右侧胶囊“更多”；更多菜单提供下载管理、隐私政策、检查更新。
- 账号卡：头像、昵称（早安听众/游客）、设备短 ID、最近同步、同步/离线/本地徽标；在线点击进入配对登录。
- 外观：主题模式分段（亮/暗/系统）、动态取色开关。
- 播放：自动连播、仅 Wi-Fi 自动播放、跳过静音、音量增强。
- 下载与存储：仅 Wi-Fi 下载、自动下载新节目、晨间离线包（R2，标注“待接入”）、存储配额条（已用/配额，点击进入下载管理）。
- 通知与隐私：播放通知、崩溃记录入口、隐私政策、用户协议。
- 关于：检查更新、意见反馈、版本号。
- 危险操作：独立白色分组 + `danger` 红色“清除缓存”；点击二次确认，确认后清理 `cacheDir`/`externalCacheDir` 并提示“缓存已清除”，不删除下载、收藏、收听记录。
- 所有分组使用 `MBSectionHeader`、`MBSettingRow`、`MBShortArrow` 与语义色令牌；分组白卡在 `colors.page` 灰底上渲染，危险操作单独成组。

### 2.2 路由与“我的”页收口

- `MainScaffold.kt` 新增 `settings` 路由；`ProfileScreen` 增加“设置”齿轮入口。
- 设置页不显示底部 Tab 与全局迷你播放器，保持独立二级页形态。
- 原“我的”页中的播放/下载/通知/外观/账号合规长列表已移出，避免设置入口重复；当前“我的”页保留概览、统计、快捷入口与驾驶模式，后续 T06557-T06561 再重构 Hero。

### 2.3 交互边界

- 主题模式、动态取色和开关均复用现有 `SettingsRepository`，不修改设置数据模型。
- AC-11 只要求分组渲染；主题即时生效、刷新保持、失败回滚由 T06554 验证，动态色失败回退由 T06555 验证。本任务未提前宣称这两项已完成。

## 3. 验证

### 3.1 构建

```powershell
.\gradlew.bat :app:compileDebugKotlin
.\gradlew.bat :app:assembleDebug
```

结果：`BUILD SUCCESSFUL`（`E:/t06553-compile2.log`、`E:/t06553-build1.log`）。

### 3.2 UI 测试

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest `
  "-Pandroid.testInstrumentationRunnerArguments.class=com.morningbrief.app.SettingsScreenTest"
```

结果：`hud1080_small(AVD) - 14` 上 `1/1` 通过，`0 skipped`、`0 failed`，`BUILD SUCCESSFUL in 2m 1s`（`E:/t06553-ui-test1.log`）。用例依次滚动并断言账号卡、外观、播放、下载与存储、通知与隐私、关于、危险操作六组及“清除缓存”行均可见。

### 3.3 模拟器实测

设备：`emulator-5554`，AVD `hud1080_small`，Android 14，1920×1080；包名 `com.morningbrief.app.debug`。

1. 首页进入“我的”，右上角“设置”齿轮可见。
2. 进入设置页，首屏显示账号卡、外观（主题模式/动态取色）、播放分组。
3. 下滑显示下载与存储分组：仅 Wi-Fi 下载、自动下载、晨间离线包（待接入）、存储配额 `已用 0KB / 2.0GB`。
4. 继续下滑显示通知与隐私（播放通知、崩溃记录、隐私政策、用户协议）、关于（检查更新、意见反馈）。
5. 底部独立危险分组显示红色“清除缓存”；点击弹出“清除缓存？”确认框，确认后 Toast“缓存已清除”。

证据（已入仓）：

- `docs/design/android-ui-v2/evidence/t06553-profile-settings-entry.png`
- `docs/design/android-ui-v2/evidence/t06553-settings-top.png`
- `docs/design/android-ui-v2/evidence/t06553-settings-download.png`
- `docs/design/android-ui-v2/evidence/t06553-settings-privacy.png`
- `docs/design/android-ui-v2/evidence/t06553-settings-danger.png`
- `docs/design/android-ui-v2/evidence/t06553-clear-cache-dialog.png`

## 4. 说明

- 存储配额上限当前只读展示，点击进入下载管理；配额调整入口沿用现有下载管理，不在本任务扩张。
- 晨间离线包为 T06565 范围，本页先以“待接入”占位，不伪造开关能力。
- 账号卡使用本地示例昵称“早安听众/游客”，未伪造真实登录用户资料。
