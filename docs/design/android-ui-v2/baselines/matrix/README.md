# T07202 多机型视觉矩阵基线

本目录是 MorningBrief Android 的多机型、全页面、双主题视觉回归基线，共 **90 张 PNG**：
3 档视口 × 2 套主题 × 15 个页面/状态。

## 矩阵范围

| 视口（逻辑） | 采集分辨率 / 密度 | 主题 | 页面/状态 |
| --- | --- | --- | --- |
| 1080×2340 | 1080×2340 @ 440dpi | light / dark | 15 |
| 390×844 | 1073×2321 @ 440dpi | light / dark | 15 |
| 360×800 | 1080×2400 @ 480dpi | light / dark | 15 |

15 个页面/状态：

- 页面：`01-home`、`02-updates`、`03-profile`、`04-settings`、`05-detail`
- 首页状态：`06-home-empty`、`07-home-error`、`08-home-offline`
- 详情状态：`09-detail-loading`、`10-detail-error`、`11-detail-offline`、`12-focus`
- 播放器状态：`13-player`、`14-player-error`、`15-player-queue-empty`

## 截图约定

- 测试 Activity 在 `setContent` 前隐藏系统栏，并按实际状态栏高度裁掉顶部，因此基线尺寸为：
  - 1080×2340 → 1080×2204
  - 390×844 → 1073×2186
  - 360×800 → 1080×2264
- 页面截图使用 `MainScaffold` 承载，包含底部 Tab；播放器与专注阅读单独渲染全屏页。
- 固定数据：4 个频道、5 期节目、2 条进度、2 条收藏、1 条下载、2 条队列；首页强制在线，离线状态单独通过 `08-home-offline` 验证。
- 主题分别强制 `light` / `dark`，关闭系统动画与动态取色，避免时钟、电量和过渡中间帧造成假差异。

## 一键采集与对比

前置：`emulator-5554` 在线，已安装 debug APK 与 androidTest APK（脚本默认会构建并安装）；Python 3.10+，并安装 `Pillow`、`NumPy`。

```powershell
.\scripts\visual-regression\run_visual_matrix.ps1
```

只采集、不比较：

```powershell
.\scripts\visual-regression\capture_visual_matrix.ps1 -Profiles 1080x2340 -Build -Install
```

只比较已有截图：

```powershell
python .\scripts\visual-regression\compare_visual_matrix.py `
  --baseline .\docs\design\android-ui-v2\baselines\matrix `
  --actual .\docs\verification\T07202\actual `
  --config .\docs\design\android-ui-v2\baselines\matrix\tolerance.json `
  --report-md .\docs\verification\T07202\visual-matrix-diff.md `
  --report-json .\docs\verification\T07202\visual-matrix-diff.json `
  --fail-on-diff
```

报告输出到 `docs/design/android-ui-v2/visual-matrix/visual-matrix-diff.md` 与 `.json`；`--fail-on-diff` 时存在差异会以非零退出码结束。

## 验收产出

- `docs/design/android-ui-v2/visual-matrix/visual-matrix-diff.md` / `.json`：本次全量对比结果，`PASS 90 / DIFF 0 / 总计 90`。
- `docs/design/android-ui-v2/visual-matrix/visual-matrix-overview.png`：六组 profile × theme 的关键页总览，便于快速目检。
- 实际截图目录 `docs/design/android-ui-v2/visual-matrix/actual` 由一键脚本重建，已在 `.gitignore` 中忽略，不随仓库提交。

## 容差与处置

`tolerance.json`：

- `pixel_threshold = 10`：单通道差值超过 10 才计为差异像素
- `max_diff_ratio = 0.0015`：差异像素占比不得超过 0.15%
- `max_mae = 1.0`：全图平均绝对误差不得超过 1.0
- `owner = @android-ui`

出现 DIFF 时：

1. 先判断是否为预期视觉变更；
2. P0 页面差异必须由产品确认，并在任务记录中留审批结论；
3. 确认后重采集并替换对应基线，报告中保留 owner 与处置结论；
4. 非预期差异回到页面 owner 修复，不直接改基线。

## 已知边界

- 当前基线来自 `mb_t07202`（Pixel 5 / Android 14 / x86_64）模拟器；真机三星 SM-G9980 已在线，但三星/小米抽检仍需在发布前补做。
- 旧 14 张 1080×2340 全屏基线保留在上一级目录，不与本矩阵混用。
