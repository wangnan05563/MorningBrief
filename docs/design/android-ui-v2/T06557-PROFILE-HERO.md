# T06557 我的页 Hero 重构

## 目标与验收

- 验收项：AC-09（我的页加载后显示 Hero、四项统计等；本单只交付 Hero 区）。
- 范围：夜空 Hero、居中头像、四项统计、城市天际线柱；使用本地示例数据并明确标注。
- 不接入真实用户数据；分类 Tab、五快捷入口、内容白卡由 T06558–T06560 继续交付。

## 实现

文件：`apps/android/app/src/main/kotlin/com/morningbrief/app/ProfileScreen.kt`

1. 顶栏改为 `MBCapsuleNav(title = "我的")`，右侧保留设置入口。
2. 新增私有 `ProfileHero`：
   - 252dp 夜空渐变（`heroStart → heroEnd`），底部 16dp 圆角。
   - Canvas 绘制 10 个确定性星点与三组同心圆轨道，坐标和透明度固定，不依赖随机数。
   - 82dp 外环 + 76dp 径向渐变头像，居中显示 “M”。
   - 昵称“早安听众”；非游客显示，游客为“游客听众”。
   - 副标题“本地优先 · 示例数据 · 已同步 11月27日 08:01”，明确标注示例数据。
   - 四项统计：`1450 收听分钟`、`42 收听频道`、`18 收藏`、`7 连续晨听`，数据为本单要求的本地示例值，未读取 `favorites/progress/downloads`。
   - 城市天际线 21 根柱，高度序列固定，使用 `heroInk` 渐变与 0.28 透明度，位于 Hero 底部。
3. 原三张真实统计卡（收藏/已听完/已下载）移除，避免与示例统计重复；快捷入口与隐私/离线入口保持不变。
4. 新增测试标签：`profile-hero`、`profile-avatar`、`profile-name`、`profile-sample-badge`、`profile-stat-minutes`、`profile-stat-channels`、`profile-stat-favorites`、`profile-stat-streak`、`profile-skyline`。

## 验证

### 构建

`:app:assembleDebug :app:compileDebugAndroidTestKotlin`：`BUILD SUCCESSFUL in 33s`（`E:/t06557-build2.log`）。

### 仪器测试

`ProfileScreenTest.heroRendersAvatarStatsAndSkyline`：`1/1 completed, 0 skipped, 0 failed`，`BUILD SUCCESSFUL in 48s`（`E:/t06557-test2.log`）。

断言内容：Hero、头像、昵称、“示例数据”可见；四项统计标签均显示；四个数值文本可见；天际线可见。

### Android 14 模拟器实测

- 设备：`emulator-5554`（`hud1080_small`，Android 14，1920×1080）。
- 安装 T06557 调试包，完成隐私同意与引导后进入“我的”。
- UI 层级可见：`我的 / M / 早安听众 / 本地优先 · 示例数据 · 已同步 11月27日 08:01 / 1450 收听分钟 / 42 收听频道 / 18 收藏 / 7 连续晨听`。
- 截图：`docs/design/android-ui-v2/evidence/t06557-profile-hero.png`。
- UI 层级：`docs/design/android-ui-v2/evidence/t06557-profile-hierarchy.xml`。

## 边界

- 本单只交付 Hero；分类 Tab、五快捷入口、内容白卡、统计图后续单实现。
- 四项统计为 PRD/DEMO 示例值，不接真实数据；副标题已显示“示例数据”。
- 未新增数据模型、网络请求或后端接口。
