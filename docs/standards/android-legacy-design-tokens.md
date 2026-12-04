# MorningBrief Android 设计令牌

单一来源文件：`apps/android/core/designsystem/src/main/kotlin/com/morningbrief/core/designsystem/MorningBriefTheme.kt`。

## 令牌分组

| 分组 | 对象 | 用途 |
| --- | --- | --- |
| 颜色 | `MorningBriefColors` | 品牌色/语义色；页面只能通过 `MaterialTheme.colorScheme` 取色 |
| 间距 | `MorningBriefSpacing` | 4/8/16/24/32dp 间距，供 `padding/spacedBy` 使用 |
| 尺寸 | `MorningBriefDimensions` | 图标、封面、按钮、播放器封面、队列指示等固定尺寸 |
| 字体 | `MorningBriefTypography` | 全局 `Typography` 排版单一来源，注入 `MaterialTheme` |
| 字重 | `MorningBriefFontWeights` | normal/medium/semiBold/bold 四个语义字重 |

`MaterialTheme` 同时注入 `colorScheme`、`typography`，Feature 层通过 `MaterialTheme.typography.*` 取字号与行高。

## Feature 层约束

Feature 模块禁止：

- 直接写 `Color(0x...)`、`Color.Black/White` 等命名色；
- 直接写数字 `dp/sp`、`Dp(...)`、`TextUnit(...)`；
- 直接写 `FontWeight.*`、`FontFamily.*`、`TextStyle(...)` 或自建 `Typography(...)`；
- 本地复制颜色/字号常量；新增 token 必须回到 design system。

## 守卫

```bash
python apps/android/scripts/guards/verify_design_tokens.py --root apps/android
```

最近结果：`PASS：扫描 12 个文件，0 处违规`。新增 Feature 代码若绕过令牌，G10 会在 CI/本地检查中直接失败。
