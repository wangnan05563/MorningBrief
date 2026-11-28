# T06558 我的页分类 Tab 与周收听图

## 目标与验收

- 验收项：AC-10（Given 在我的页 When 点击分类 Tab Then 内容面板切换，默认听书）。
- 关联需求：REQ-017（资讯 / 听书 / 课程 / 统计四分类 + 周收听）。
- 范围：四个分类 Tab、默认听书、面板切换、统计周收听柱状图；不改变数据模型。

## 实现

文件：`apps/android/app/src/main/kotlin/com/morningbrief/app/ProfileScreen.kt`

1. 新增 `ProfileTab`：`news / listen / course / stats`，对应资讯、听书、课程、统计与既有 `MBIcon`。
2. 新增 `ProfileTabs`：
   - 四等分横向 Tab，高 40dp，选中态使用 `brandSoft` 背景与 `brand` 文字/图标。
   - 使用 `Modifier.selectable(role = Role.Tab)`，提供选中语义。
   - 测试标签 `profile-tabs`、`profile-tab-news/listen/course/stats`。
3. 页面状态 `selectedTab` 使用 `rememberSaveable`，初始值 `ProfileTab.Listen`。
4. 新增 `ProfileTabPanel`，按当前 Tab 只组合对应面板：
   - 资讯：`今日 4 条新声音已就绪`（可点击到最近库）+ 频道更新说明。
   - 听书：暂无订阅的弱化说明（完整白卡操作行由 T06560 交付）。
   - 课程：`3 个晨间课程系列 · 继续学习`（可进入课程）+ 周更新说明。
   - 统计：`WeeklyChartPanel`。
5. `WeeklyChartPanel`：白卡、`3 小时 42 分`、`较上周 +18 分钟`、7 根柱（周一至周日），周日为品牌渐变强调；底部“连续晨听 7 天，平均每早 32 分钟”。
   - 测试标签 `profile-chart-card`、`profile-chart-bar-1..7`。
6. 所有面板外层标签 `profile-panel-{tab.key}`，切换时仅保留当前面板。

## 验证

### 构建

`:app:assembleDebug :app:compileDebugAndroidTestKotlin`：`BUILD SUCCESSFUL in 12s`（`E:/t06558-build2.log`）。

### 仪器测试

`ProfileScreenTest`：2 tests、0 skipped、0 failed，`BUILD SUCCESSFUL in 59s`（`E:/t06558-test1.log`）。

- `tabsSwitchPanelsAndListenIsDefault`：初始“听书”选中；滚动到 `profile-panel-listen`；点击“资讯”后资讯选中、资讯面板显示、听书面板不存在；点击“统计”后统计选中、`profile-chart-card` 与 7 根柱存在。
- `heroRendersAvatarStatsAndSkyline` 回归通过。

### Android 14 模拟器实测

- `emulator-5554`（`hud1080_small`，Android 14，1920×1080），包 `com.morningbrief.app.debug`。
- 默认进入我的页：听书 Tab 高亮，Hero 下方四 Tab 可见。
- 点击“资讯”，滚动后显示“今日 4 条新声音已就绪”“按频道浏览更新，去「更新」页查看全部内容”。
- 点击“统计”，显示“3 小时 42 分”“较上周 +18 分钟”与周一至周日柱状图。
- 证据：
  - `docs/design/android-ui-v2/evidence/t06558-profile-listen-default.png`
  - `docs/design/android-ui-v2/evidence/t06558-profile-news-panel.png`
  - `docs/design/android-ui-v2/evidence/t06558-profile-stats-panel.png`
  - `docs/design/android-ui-v2/evidence/t06558-profile-tabs-hierarchy.xml`

## 边界

- 听书面板当前只有弱化说明；完整“收听记录 / 未订阅 / 退出登录 / 编辑资料”白卡操作行由 T06560 交付。
- 五快捷入口仍为临时分组卡，由 T06559 替换为 PRD 五宫格。
- 统计图为 PRD/DEMO 示例值，不接真实收听数据，不改变数据模型。
- 未新增网络请求或后端接口。
