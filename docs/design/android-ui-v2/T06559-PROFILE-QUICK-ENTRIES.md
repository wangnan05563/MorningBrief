# T06559 我的页五快捷入口

## 目标与验收

- 关联需求：REQ-018（收听 / 收藏 / 频道 / 下载 / 偏爱）、REQ-008（收藏/最近/下载库入口与空态统一）。
- 范围：五宫格入口与路由，不接新数据源。

## 实现

1. `ProfileScreen` 的临时“快捷入口”卡片替换为 `ProfileQuickEntries`：
   - 五等分宫格，高 58dp，图标 19dp、文字 10sp，项间 1dp 分隔线。
   - 顺序固定：收听（Clock）、收藏（Heart）、频道（Refresh）、下载（Download）、偏爱（Star）。
   - 测试标签 `profile-quick`、`profile-quick-recent/favorites/channels/downloads/preferences`。
2. 路由：
   - 收听 → `library/recent`（最近收听）。
   - 收藏 → `library/favorites`（我的收藏）。
   - 频道 → `updates`（频道更新，默认“频道更新”视图）。
   - 下载 → `library/downloads`（下载管理）。
   - 偏爱 → `settings/playback`，设置页打开后自动滚动到“播放”分组。
3. `SettingsScreen` 增加 `focus: String? = null`，`LaunchedEffect(focus)` 在 `focus == "playback"` 时滚动到第 4 个 item（播放分组头部）。
4. `MainScaffold` 新增 `settings/playback` 路由，并同步隐藏该路由的迷你播放器；移除旧 `drive` 快捷回调。
5. `ProfileScreenTest` 新增 `quickEntriesShowFiveItemsInOrder`。

## 验证

### 构建

`:app:assembleDebug :app:compileDebugAndroidTestKotlin`：`BUILD SUCCESSFUL in 46s`（`E:/t06559-build1.log`）。

### 仪器测试

`ProfileScreenTest`：3 tests、0 skipped、0 failed，`BUILD SUCCESSFUL in 53s`（`E:/t06559-test1.log`）。
新增测试滚动到 `profile-quick`，断言五个入口标签按顺序可见。

### Android 14 模拟器实测

- `emulator-5554`、Android 14、1920×1080、`com.morningbrief.app.debug`。
- 我的页显示五个入口：收听 / 收藏 / 频道 / 下载 / 偏爱，顺序和分隔线正确。
- 路由实测：
  - 收听 → `最近收听` 空态；
  - 收藏 → `我的收藏` 空态；
  - 频道 → `频道更新`，默认频道更新视图与分类 Tab 可见；
  - 下载 → `下载管理`；
  - 偏爱 → `设置 → 播放`，首屏直接定位到“自动连播 / 仅 Wi-Fi 自动播放 / 跳过静音 / 音量增强”，未停在账户卡或外观分组。
- 证据：
  - `docs/design/android-ui-v2/evidence/t06559-profile-quick-grid.png`
  - `docs/design/android-ui-v2/evidence/t06559-preference-playback.png`
  - `docs/design/android-ui-v2/evidence/t06559-channel-route.png`
  - `docs/design/android-ui-v2/evidence/t06559-quick-hierarchy.xml`

## 边界

- 五个入口只做现有路由/页面复用，不新增数据源。
- 频道入口进入频道更新默认视图，未自动切换“全部”分类；分类状态由 T06561 联调继续核对。
- 偏爱定位依赖固定 item 索引 3（账户卡、外观标题、外观组、播放标题）；如后续设置页插入新分组需同步调整。

## 本次回写

- 独立 commit：见本次提交记录（MTask git link 回写）。
- 未新建派生子任务。
