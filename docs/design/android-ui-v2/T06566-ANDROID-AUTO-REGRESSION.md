# T06566 Android Auto 回归测试

- MTask：`T06566` · `[PRD] Android Auto回归测试`
- 需求：REQ-013 → REQ-128
- 结论：新增仪器回归，锁定 `MorningBriefPlaybackService` 的浏览器契约、播放控制命令与媒体通知；生产服务代码零改动。

## 背景与边界

本任务要求在 Android Auto 场景回归媒体浏览、通知和播放控制，验证既有契约不被破坏，不修改 `MediaBrowserService`，不含 P2/P3。

当前没有真实 Android Auto 车机或 Desktop Head Unit，模拟器只能验证：

- `androidx.media3.session.MediaSessionService` 与 `android.media.browse.MediaBrowserService` 两套服务声明；
- `MediaBrowser` 的根节点与子项契约；
- `MediaController` 的可用命令与播放、暂停、切歌行为；
- 媒体通知的 `CATEGORY_TRANSPORT`、控制 action 与点击入口。

真实车机投影、车机焦点与断连重连不在本环境可测范围，报告末尾如实列为未覆盖边界。

## 实现

新增 `apps/android/app/src/androidTest/kotlin/com/morningbrief/app/AndroidAutoRegressionTest.kt`，两个用例：

1. `browserContractAndPlaybackControlsRemainStable`
   - 校验 Manifest 同时解析到 `androidx.media3.session.MediaSessionService` 和 `android.media.browse.MediaBrowserService`；
   - 连接 `MediaBrowser`，断言根 ID 为 `morningbrief_root`、根节点可浏览；
   - 断言根下 2 条子项且全部可播放；
   - 连接 `MediaController`，断言存在 `COMMAND_PLAY_PAUSE` 与首条的 `COMMAND_SEEK_TO_NEXT_MEDIA_ITEM`；
   - 执行暂停、播放，等 `playWhenReady` 与命令一致后执行下一首；
   - 切到第二条后断言出现 `COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM`，覆盖“首条无上一首”的真实能力边界。
2. `mediaNotificationExposesTransportActions`
   - 授予 `POST_NOTIFICATIONS`；
   - 建立两期演示队列并播放；
   - 轮询 `NotificationManager.activeNotifications`，断言通知分类为 `CATEGORY_TRANSPORT`、存在控制 action、存在 `contentIntent`。

所有 `MediaController` 实例方法与属性读取均通过 `runOnMainSync` 包装，避免跨线程调用。

## 过程中修正

1. 首轮在测试线程直接读 `controller.availableCommands`，抛 `MediaController method is called from a wrong thread`。Media3 要求 controller 的所有方法在创建它的 application main thread 调用，已把 `availableCommands`、`playWhenReady`、`currentMediaItemIndex` 等全部移到 `onMain`。
2. 第二轮发现首条播放项没有 `COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM`。这不是契约回归，而是 Media3 按当前位置裁剪命令；测试改为先断言下一首可用，切到第二条后再断言上一首出现。

## 验证

| 项目 | 结果 | 证据 |
| --- | --- | --- |
| `:app:assembleDebugAndroidTest` 首轮 | `BUILD SUCCESSFUL in 2m 47s` | `E:\t06566-build1.log` |
| 首轮仪器测试 | `Tests run: 2, Failures: 1`，通知用例通过，浏览用例在 `availableCommands` 处线程错误 | `AndroidAutoRegressionTest.kt:58` 栈 |
| 修正线程后构建 | `BUILD SUCCESSFUL in 5m 17s` | `E:\t06566-build2.log` |
| 第二轮仪器测试 | `Tests run: 2, Failures: 1`，缺少上一首命令 | `AndroidAutoRegressionTest` 断言 |
| 最终构建 | `BUILD SUCCESSFUL in 1m 59s` | `evidence/t06566-build.txt` |
| 最终仪器测试 | `OK (2 tests)`，`Time: 4.114` | `evidence/t06566-android-auto.txt` |

复现命令：

```powershell
cd D:\code\otherProjects\MorningBrief\apps\android
.\gradlew.bat --offline :app:assembleDebugAndroidTest
adb install -r app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
adb shell am instrument -w -e class com.morningbrief.app.AndroidAutoRegressionTest com.morningbrief.app.debug.test/androidx.test.runner.AndroidJUnitRunner
```

## 未覆盖与边界

1. **无真实车机/DHU。** 本次未连接 Android Auto 车机或 Desktop Head Unit，不能证明真实投影、焦点抢占、车机断连重连；模拟器只证明 MediaBrowserService 契约、MediaController 命令与媒体通知。
2. **通知只验证存在性。** 断言了 `CATEGORY_TRANSPORT`、action 与 `contentIntent`，没有逐枚验证 action 图标、文案和车机样式。
3. **未改生产代码。** 本任务按要求只补回归，不调整 `MorningBriefPlaybackService` 的队列、根节点或通知实现；如后续需要增强车机体验，应另立任务。
