# T06552 详情页手势交互报告

日期：2026-11-28
范围：`apps/android` 详情页（Android UI V2）
对应需求：PRD 7.3 详情页交互；AC-04、AC-05

## 1. 目标与验收

| 编号 | 要求 | 实现口径 |
| --- | --- | --- |
| AC-04 | 水平滑动超过 64dp，且水平位移大于垂直位移时，切换上一条/下一条；标题、封面、播放条同步 | 左滑进入 `nextEpisodeId`，右滑进入 `previousEpisodeId`；复用详情路由重新加载目标节目 |
| AC-05 | 详情滚动位于顶部时，向下滑动超过 82dp，且垂直位移大于水平位移时，返回来源页 | 顶部向下 overscroll 累计超过 82dp 调用 `onBack()`，由导航栈返回来源页 |

## 2. 实现

### 2.1 左右滑切换

文件：`D:/code/otherProjects/MorningBrief/apps/android/feature/detail/src/main/kotlin/com/morningbrief/feature/detail/DetailScreen.kt`

- `DetailContent` 新增 `previousEpisodeId`、`nextEpisodeId`、`onOpenEpisode`、`onBack` 参数，由 `DetailScreen` 从 `DetailUiState` 与路由回调透传。
- 根容器增加 `pointerInput`，使用 `detectHorizontalDragGestures` 累计水平位移；阈值 `64.dp`。
- 左滑（累计位移为负）调用 `onOpenEpisode(nextEpisodeId)`；右滑（累计位移为正）调用 `onOpenEpisode(previousEpisodeId)`。
- 明确进入水平拖动后调用 `change.consume()`，避免父层继续把同一次手势当作滚动处理；未达到阈值的短滑不切换。
- 相邻节目 id 来自 `DetailViewModel` 的同频道 sibling 计算（`date` 降序、`title` 升序，取 `siblingIndex ± 1`）。
- 不改变路由逻辑：仍由 `MainScaffold` 执行 `navigate("episode/<id>")` 并对当前详情 `popUpTo`，目标页重新加载标题、日期、时长、封面/占位与播放条。

### 2.2 顶部下滑返回

- 根容器叠加 `NestedScrollConnection`，在 `onPostScroll` 中只接收 `UserInput` 且 `scrollState.value == 0` 时剩余的向下位移。
- 向下位移累计到 `82.dp` 时调用 `onBack()`；向上滚动（`available.y < 0`）清零累计值，`onPostFling` 也清零，避免跨手势误累积。
- 使用嵌套滚动而不是并行 `detectVerticalDragGestures`：详情内容仍由 `verticalScroll` 优先消费，只有滚动到顶部后的剩余下拉才进入返回判定，减少与正文滚动抢手势。
- 水平手势与垂直手势按主方向分流：水平位移优先切换节目，顶部向下剩余位移优先返回。

### 2.3 冲突处理

- `Slider` 等自身消费水平事件的控件优先处理；父层只有在横向拖动达到识别条件后才消费事件。
- 正文滚动容器消费垂直位移后，`onPostScroll` 的 `available` 已扣除被消费部分，不会因为普通上滑/下滑误触发返回。
- 没有上一条/下一条时（`previousEpisodeId` 或 `nextEpisodeId` 为空）不执行跳转，不产生空路由。

## 3. 验证

### 3.1 构建

```powershell
.\gradlew.bat :app:compileDebugKotlin
.\gradlew.bat :app:compileDebugAndroidTestKotlin
```

结果：`BUILD SUCCESSFUL`（`E:/t06552-compile1.log`、`E:/t06552-compile2.log`）。

### 3.2 Compose UI 测试

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest `
  "-Pandroid.testInstrumentationRunnerArguments.class=com.morningbrief.app.DetailScreenTest"
```

结果：`hud1080_small(AVD) - 14` 上 `4/4` 通过，`0 skipped`、`0 failed`，`BUILD SUCCESSFUL in 1m 39s`（`E:/t06552-ui-test2.log`）。首次运行 `E:/t06552-ui-test1.log` 同样 4/4 通过（1m 26s）；最终改动仅调整 import 与 `Velocity` 引用。

新增用例：

- `horizontalSwipeSwitchesSibling`：左滑回调 `ep-next`，右滑回调 `ep-prev`。
- `verticalSwipeDownAtTopGoesBack`：根容器顶部下滑触发 `onBack`。
- 原有两个详情页用例继续通过（AI 提示完整、文稿展开、空文稿兜底）。

### 3.3 模拟器实机路径

设备：`emulator-5554`，AVD `hud1080_small`，Android 14，1920×1080；包名 `com.morningbrief.app.debug`。

1. 冷启动完成隐私政策与引导，首页显示 8 条节目。
2. 打开「AI 周报：端侧模型与轻量智能体」详情，初始为 11月28日、20:00。
3. 在封面区域左滑（1500→380，y=500）：切换到「产品观察：效率工具的下一站」，日期变为 11月27日、时长 18:20，播放条归零。
4. 右滑（380→1500，y=500）：回到「AI 周报：端侧模型与轻量智能体」，日期与时长恢复。
5. 在顶部向下滑（900,380→900,1000）：返回首页，首页节目与状态保持不变。

证据文件（已入仓）：

- `docs/design/android-ui-v2/evidence/t06552-home-entry.png`：进入详情前的首页。
- `docs/design/android-ui-v2/evidence/t06552-detail-before.png`：初始详情（AI 周报，11月28日，20:00）。
- `docs/design/android-ui-v2/evidence/t06552-detail-next.png`：左滑后的下一条（产品观察，11月27日，18:20）。
- `docs/design/android-ui-v2/evidence/t06552-detail-prev.png`：右滑回到上一条（AI 周报）。
- `docs/design/android-ui-v2/evidence/t06552-detail-back-home.png`：顶部下滑返回首页。

## 4. 边界与说明

- 相邻节目限定为同一频道内的 sibling；跨频道切换不在本任务范围。
- 演示数据多数集数没有独立 `coverUrl`，封面显示频道占位；标题、日期、时长与播放条已随目标节目刷新。未伪造不存在的独立封面。
- 手势阈值以 dp 计算，运行时按设备 density 转换为 px；测试设备与模拟器均为 1920×1080。
