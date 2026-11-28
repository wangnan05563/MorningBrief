# 暗色模式色板（V2）

> 实现：`apps/android/core/designsystem/.../MorningBriefTheme.kt` 的 `DarkMorningBriefColors`；与亮色共用 20 个语义槽位，不改变品牌色逻辑。

| 语义 | 暗色 | 亮色映射/用途 |
| --- | --- | --- |
| page | `#111213` | 页面底 |
| card | `#1B1D1E` | 卡片/设置组 |
| paper | `#151718` | 次级面板 |
| textPrimary | `#F2F3F4` | 主文字 |
| textSecondary | `#9A9FA3` | 说明文字 |
| divider / strong | `#2A2D2F` / `#363A3D` | 分隔线 |
| brand | `#9CC7E8` | 选中、链接、进度 |
| brandDeep | `#C7E2F5` | 高亮文字 |
| brandSoft | `#1C2A33` | 选中底 |
| sunrise | `#F5C16C` | 晨光强调（暗色不压暗） |
| sunriseSoft | `#3D3322` | 标签底 |
| green / greenInk / greenSoft | `#34D399` / `#6FD3A8` / `#123326` | 成功状态 |
| danger | `#FFB4AB` | 危险文字/图标 |
| heroStart / heroEnd | `#0B1B29` / `#16283A` | 夜空 Hero |
| heroInk | `#F2F5F7` | Hero 文字 |
| skyline | `#35536A` | 天际线装饰 |

## 对比度（WCAG 2.x，实测计算）

| 组合 | 对比度 | 结论 |
| --- | --- | --- |
| textPrimary / page | 16.88:1 | AAA |
| textPrimary / card | 15.23:1 | AAA |
| textSecondary / card | 6.33:1 | AA |
| brand / page | 10.49:1 | AAA |
| danger / card | 9.97:1 | AAA |
| greenInk / card | 9.31:1 | AAA |

亮色基线：textPrimary/card 17.40、textSecondary/card 5.33、brand/card 5.60、greenInk/card 5.41、danger/card 5.62，均 ≥ AA。

## 规则

- 暗色不做简单反相：品牌蓝提亮为 `#9CC7E8`，Hero 保持深蓝夜空。
- 动态取色只替换 Material primary/secondary 族；页面底、卡片、Hero、Sunrise 仍取本表语义色。
- 新增语义色必须同时补亮/暗两值，并在此表登记对比度。

## 证据

`evidence/dark-gallery.png`：qsui AVD Android 34 深色模式下组件展厅实际渲染。
