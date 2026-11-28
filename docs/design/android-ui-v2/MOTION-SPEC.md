# 动效与过渡规范（V2）

> 只使用 Compose 自带 `animate*AsState`、`AnimatedVisibility`、`animateContentSize`、`Animatable`；不新增动效库。

## 时长与曲线

| 场景 | 时长 | 曲线 | 说明 |
| --- | --- | --- | --- |
| 页面进入/返回 | 240ms / 200ms | `CubicBezier(0.2, 0, 0, 1)` | 只做淡入+8dp 位移，不做整页缩放 |
| 迷你播放器 ↔ 全屏播放器 | 280ms / 220ms | FastOutSlowIn | 高度与圆角同步；不改变播放状态 |
| 底部 Tab 切换 | 180ms | LinearOutSlowIn | 图标/文字颜色交叉淡化 |
| 开关 thumb / track | 180ms | FastOutSlowIn | 同帧启动，避免抖动 |
| 进度条 | 100ms | Linear | 播放进度按 1s 采样，禁止回弹 |
| 卡片按压 | 90ms | Linear | 缩放 0.97，松手 120ms 回弹 |
| Toast 进出 | 160ms / 120ms | FastOutSlowIn | 仅透明度+6dp 位移 |
| 列表展开/收起 | 220ms | FastOutSlowIn | 不改变滚动位置 |

## 减少动态效果

- 用 `ValueAnimator.areAnimatorsEnabled()` 判断系统动画开关（API 26+），不直接读 `Settings.Global`，避免权限与刷新问题。
- 开启后：位移/缩放改为 0，保留 120ms 透明度切换；不使用 spring/overshoot；进度环直接跳到目标值。
- 禁止用动画阻塞输入：所有点击在动画期间保持可响应。

## 约束

- 同一时刻只允许一个主过渡（页面切换或播放器展开），不做叠层动画。
- 列表项入场不做逐项延迟；首屏只允许一次 200ms 淡入。
- 动画不改变布局尺寸（除 `animateContentSize`），避免下方内容跳动。
- 低端机/省电模式下沿用减少动态效果口径。

## 复核

实现接入时按上表取常量；若新增场景，先补本表再写代码。当前组件库未引入任何第三方动画依赖。
