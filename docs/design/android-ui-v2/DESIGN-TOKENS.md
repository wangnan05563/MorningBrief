# Android UI V2 设计令牌

> 来源：`docs/product/android-ui-v2/MorningBrief-Android-UI-V2-PRD-v2.0-20261127.md` 5.2–5.4；实现：`apps/android/core/designsystem/src/main/kotlin/com/morningbrief/core/designsystem/MorningBriefTheme.kt`。

## 语义色

| 语义 | 亮色 | 暗色 | Android 令牌 |
| --- | --- | --- | --- |
| 页面底 | `#EDEDED` | `#111213` | `MorningBriefSemanticColors.page` |
| 卡片 | `#FFFFFF` | `#1B1D1E` | `.card` |
| 品牌画布 | `#F7F5F0` | `#151718` | `.paper` |
| 主文字 | `#1A1A1A` | `#F2F3F4` | `.textPrimary` |
| 次文字 | `#6B6B6B` | `#9A9FA3` | `.textSecondary` |
| 分隔线 | `#E7E7E7` | `#2A2D2F` | `.divider` |
| 强边界 | `#DCDCDC` | `#363A3D` | `.dividerStrong` |
| 品牌主色 | `#3F6C8F` | `#9CC7E8` | `.brand` |
| 品牌深色 | `#24485F` | `#C7E2F5` | `.brandDeep` |
| 品牌浅底 | `#EAF1F5` | `#1C2A33` | `.brandSoft` |
| 晨光强调 | `#F5C16C` | `#F5C16C` | `.sunrise` |
| 晨光浅底 | `#FFF3DD` | `#3D3322` | `.sunriseSoft` |
| 成功/开关 | `#07C160` | `#34D399` | `.green` |
| 成功文字 | `#0B7A43` | `#6FD3A8` | `.greenInk` |
| 成功浅底 | `#E8F8EF` | `#123326` | `.greenSoft` |
| 危险 | `#C62828` | `#FFB4AB` | `.danger` |
| Hero 渐变起止 | `#16283A → #24485F` | `#0B1B29 → #16283A` | `.heroStart/.heroEnd` |
| 天际线柱 | `#2E4A63` | `#35536A` | `.skyline` |

动态取色只替换 `MaterialTheme.colorScheme` 的 primary/secondary 族；页面底、卡片、Hero、Sunrise 不跟随壁纸。无动态色或 API < 31 时回退固定品牌色。

## 字体阶梯

| 角色 | 字号/行高 | 字重 | MaterialTheme 映射 |
| --- | --- | --- | --- |
| Display | 28/34 | Bold | `displayLarge` |
| Headline | 24/32 | SemiBold | `headlineMedium` |
| Title | 20/28 | SemiBold | `titleLarge` |
| Body | 16/26 | Regular | `bodyLarge` |
| Label | 14/20 | Medium | `labelLarge` |
| Caption | 12/16 | Regular | `bodySmall` |

不使用打包外部字体；数字时长可直接使用系统等宽数字特性。

## 间距、圆角、尺寸

- 间距：4 / 8 / 12 / 16 / 24 / 32 / 40 dp；页面水平边距 16 dp；卡片内边距 12–16 dp。
- 圆角：8 dp 小封面、10–12 dp 列表卡、12 dp 主卡、999 dp 胶囊/进度环。
- 胶囊高度 32 dp、热区 48 dp；底部导航 68 dp；频道更新进度环 44 dp。
- 分隔线 1 dp，仅用于设置分组与列表边界。

## 守卫

- 页面不得出现 `Color(0x...)`、`FontWeight.*`、自定义 `RoundedCornerShape(数字)`；统一消费以上令牌。
- 新组件必须使用 `LocalMorningBriefColors.current` 与 `MaterialTheme.typography`。
