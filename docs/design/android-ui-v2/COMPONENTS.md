# Android UI V2 核心组件库

> 实现：`apps/android/core/designsystem/src/main/kotlin/com/morningbrief/core/designsystem/MorningBriefComponents.kt` 与 `MorningBriefIcons.kt`。
> 展厅（仅 debug）：`apps/android/app/src/debug/kotlin/com/morningbrief/app/ComponentGalleryActivity.kt`。

| # | 组件 | 状态/用途 | 关键约束 |
| --- | --- | --- | --- |
| 1 | `MBCapsuleNav` | 首页/频道更新/详情/设置顶栏 | 标题居中、胶囊 32dp、热区 48dp |
| 2 | `MBBottomTabBar` | 今日/频道更新/我的 | 3 等宽，选中品牌色+图标 |
| 3 | `MBChip` | 频道/分类筛选 | 选中品牌浅底，未选中透明 |
| 4 | `MBSectionHeader` | 分组标题 | 可选右侧动作 |
| 5 | `MBHeroCard` | 首页焦点/详情头图 | 品牌渐变固定，不随动态色 |
| 6 | `MBContinueCard` | 继续收听/频道更新继续卡 | 进度条 + 剩余时间 + 继续按钮 |
| 7 | `MBStoryRow` | 首页精选/搜索结果 | 44–56dp 封面、标题 1 行 |
| 8 | `MBUpdateCard` | 频道更新卡 | 日期·频道、播放量·时长、进度环 |
| 9 | `MBProgressRing` | 0–100% 进度环 | 44dp、3dp 描边、品牌色 |
| 10 | `MBProgressBar` | 播放/下载进度 | Sunrise 进度、圆头 |
| 11 | `MBSettingRow` | 开关/跳转/危险 | 56dp 行高、危险色 |
| 12 | `MBStatCard` | 我的四项统计 | 数字+标签，可点击 |
| 13 | `MBMiniPlayer` | 全局播放条 | 播放/暂停、下一集、进度 |
| 14 | `MBToast` | 轻反馈 | 深色胶囊，1.8s 由调用方控制 |
| 15 | `MBEmptyState` | 空态 | 标题/说明/可选动作，不造假卡片 |
| 16 | `MBCoverPlaceholder` | 无封面占位 | 频道渐变+首字/双字母+同心圆 |
| 17 | `MBIconVector` / `MBIconButton` | 线性图标 | 24dp、2dp 描边、语义标签 |

## 图标

`MBIcon` 覆盖 Play/Pause/Next/Sun/Refresh/Person/Search/Back/More/Close/Download/Heart/Comment/Queue/Chevron/Clock/Book/Chart/Grid/Star/Check/Plus/Settings，共 23 枚；不使用 emoji 或字体 glyph。

## 验证入口

```
adb shell am start -n com.morningbrief.app.debug/com.morningbrief.app.ComponentGalleryActivity
```

展厅可滚动渲染上述全部组件；深色/亮色由系统主题决定，动态色关闭以固定品牌色做基线。
