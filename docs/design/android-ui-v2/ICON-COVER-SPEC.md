# 图标与封面规范（V2）

## 1. 线性图标

- 画布：24×24dp；描边 2dp，辅助细节 1.6dp；圆头端点，无填充（播放/暂停/下一集除外，用实心保证远距可辨）。
- 颜色只取 `MorningBriefSemanticColors`：默认 `textPrimary`，选中态 `brand`，危险态 `danger`，Hero 内 `heroInk`。
- 触控热区：图标视觉 24dp，按钮热区 48dp（`MBIconButton` 固定 `size(48.dp)`）。
- 语义：每个交互按钮必须有 `contentDescription`；纯装饰图标不设语义。
- 禁用外部图标库、emoji、字体 glyph；新增图标必须进 `MBVector` 枚举并补展厅项。

当前 23 枚：Play、Pause、Next、Sun、Refresh、Person、Search、Back、More、Close、Download、Heart、Comment、Queue、Chevron、Clock、Book、Chart、Grid、Star、Check、Plus、Settings。

## 2. 无封面占位

- 结构：圆角矩形（默认 12dp）+ 双色/三色品牌渐变 + 右上角同心圆描线（1dp，heroInk 16%/10%）+ 居中标签。
- 标签：中文取首字；纯 ASCII 取前两位（如 `AI`）；空输入回退 `M`。
- 色板：科技/默认用品牌蓝；城市 `#6B4C36→#D9A56F`；商业 `#3B4C3A→#A4B384`；科学 `#1F4A55→#6FB3B2`。
- 亮度：占位只在无真实封面时使用，不覆盖真实封面、不替换品牌 Logo。
- 尺寸：列表 44–56dp，Hero 按容器宽度铺满，圆角随容器令牌。

## 3. 复核

- 代码：`MorningBriefIcons.kt`、`MorningBriefComponents.kt` 的 `MBCoverPlaceholder`。
- 证据：`evidence/icons-and-cover.png`（qsui AVD 展厅实际渲染）。
