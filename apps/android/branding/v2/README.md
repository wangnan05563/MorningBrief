# MorningBrief 二期品牌标识（Logo v2）

> 关联任务：T08746（重设 MorningBrief 二期 Logo 及毛发 3D 渲染）
> 生成脚本：`gen-logo-v2.py`。同一套几何参数同时输出 SVG 与 PNG，改参数后重跑即可，避免两种格式走样。
> 说明：本目录为**新增方案**；`apps/android/branding/` 下 v1 矢量资产未改动，Android 应用图标与应用内品牌标已改用本目录的 3D 毛发渲染（见「九、Android 图标接入」）。

## 一、设计定位

- 产品语境：MorningBrief 二期延续「AI 起草 · 双人播报 · 每天早上听见世界」，关键词为**清晨 / 简报 / 信息聚合 / 便捷高效**。
- 视觉概念：**晨光落在展开的简报上**。太阳是「清晨」，书页是「简报与信息聚合」，书页上扬与内页简报行暗示「内容被翻开、被听见」。
- 与 v1 的关系：保留 v1「日出 + 打开的书」的识别资产，重构比例、留白与细节（太阳更大更近、书页更宽、内页增加简报行），不新增与产品无关的元素，不虚构业务。
- 全部标注为简体中文。

![三套方案与尺寸预览](preview/logo-v2-board.png)

## 二、方案与文件

### 主方案 A｜晨光声页（推荐）

- 结构：品牌蓝圆角方底（512×512，圆角 112 ≈ 22%）＋ 金色太阳（圆心 256,200，半径 56，五道放射光线）＋ 白色展开书页（书页外缘 x 108–404，y 282–396，书页外缘上扬）。
- 细节：左右两页各两条简报行（品牌蓝色），≥96px 时绘制；48px 自动简化，只保留太阳与书页剪影，保证小尺寸干净。
- 文件：
  - 矢量：`svg/morningbrief-logo-v2-primary.svg`
  - 透明位图：`png/primary-48.png`、`png/primary-192.png`、`png/primary-512.png`
  - 商店图标（满幅不透明）：`png/primary-store-512.png`
  - Android 密度：`png/android/ic_launcher_48/72/96/144/192.png`

### 备选 B｜M 晨光

- 书页折成 M 形字母标（笔画宽 60，圆头圆角），金色太阳落在字母凹口，形成「日出山坳」的意象。
- 结构最简、对比最强，48px 与通知栏小图标下辨识度最高。
- 文件：`svg/morningbrief-logo-v2-alt-m.svg`、`png/alt-m-48/192/512.png`

### 备选 C｜亮底版

- 与主方案同一图形的**无底色版本**：品牌蓝书页 + 金色太阳，用于浅色纸张（#F7F5F0）、文档、周边印刷等不能铺蓝底的场景。
- 不改变主辅色关系。
- 文件：`svg/morningbrief-logo-v2-alt-light.svg`、`png/alt-light-48/192/512.png`

## 三、网格与安全区

![主方案网格规范](preview/primary-grid.png)

- 画布 512×512，8px 网格；圆角 112（约 22%）。
- 主体（太阳 + 书页）落在 20%–80% 安全区内：书页外缘 108–404（含抗锯齿扩散约 105–407），上边界 ≥102，下边界 396。
- 最小使用尺寸 24px；48px 以下不绘制内页简报行；太阳与书页之间保留 ≥36px（512 画布）呼吸间距，不粘连。
- 图标外留白不小于图标边长的 1/8；不叠加描边、外发光或投影。

## 四、配色

| 用途 | 色值 | 说明 |
| --- | --- | --- |
| 品牌蓝（底/书脊/简报行） | `#3F6C8F` | 与设计令牌 `MorningBriefSemanticColors.brand` 同源 |
| 晨光金（太阳与光线） | `#F5C16C` | 与 `.sunrise` 同源，主辅色关系不变 |
| 书页白 | `#FFFFFF` | 书页主体 |
| 品牌深色 | `#24485F` | 亮底版书页、浅底文字场景 |

## 五、尺寸与使用场景

| 尺寸 | 场景 | 文件 |
| --- | --- | --- |
| 48×48 | Android mdpi 启动图标 / 通知栏小图标 | `png/android/ic_launcher_48.png`、`png/primary-48.png` |
| 72×72 | Android hdpi | `png/android/ic_launcher_72.png` |
| 96×96 | Android xhdpi | `png/android/ic_launcher_96.png` |
| 144×144 | Android xxhdpi | `png/android/ic_launcher_144.png` |
| 192×192 | Android xxxhdpi / 应用内大图标 | `png/android/ic_launcher_192.png`、`png/primary-192.png` |
| 512×512 | Google Play 商店图标 / 文档与 README | `png/primary-store-512.png`、`png/primary-512.png` |
| 任意 | 矢量排版、印刷、二次编辑 | `svg/*.svg` |

Android 自适应图标（API 26+）：前景画布 108dp，主体需落在中间 66dp 安全区。实际的 Android 接入以毛发渲染为准，见「九、Android 图标接入」；上表 `png/android/` 为矢量方案的尺寸参考稿。

## 六、毛发 3D 渲染

- 建模依据：主方案 A 的核心图形（去底），参考图见 `3d/primary-mark-reference-1024.png`。
- 交付：
  - `3d/fur-render-primary-1536.png`：原生渲染，1536×1536（入库）。
  - `3d/fur-render-primary-3072.png`：大幅面用，3072×3072（Lanczos 插值 + 轻锐化，不新增细节）；由脚本从 1536 原生稿重采样生成，文件较大不入库，需要时本地重跑即可。
- 画面设定：
  - 全毛发覆盖：金色绒毛太阳（五道绒毛光线）、白色绒毛书页、深蓝绒毛书脊与浅蓝绒毛简报行，无光滑/塑料外露材质。
  - 保留原配色与主辅色关系（金 / 白 / 蓝），不改变标志基础造型与元素位置。
  - 干净浅灰（#EDEDED）无缝背景，物体居中轻柔悬浮，正下方柔和接触阴影。
  - 摄影棚三点布光（主光、补光、轮廓光），毛发边缘有逆光绒毛光，高光与阴影柔和，超写实毛发纤维。
  - 画面无文字、水印与额外装饰。
- 说明：渲染由图像模型基于参考图形生成，属于视觉稿而非几何精确重建；如需与矢量轮廓逐像素对齐，可按参考图在 3D 软件中重建。

## 七、使用规范

- 禁止：拉伸变形、改配色、叠加文字、加外发光/阴影、把太阳与书页拆开单独使用、在 48px 以下手工缩放高清稿。
- 小尺寸统一使用脚本导出的 48px 版本（已按尺寸简化细节）。
- 单色/主题图标场景可将太阳与书页合并为纯白剪影，书页间隙保持透明。

## 八、重新生成

```powershell
python apps/android/branding/v2/gen-logo-v2.py
```

依赖 Pillow（仅设计机依赖，不进 APK）。脚本会重写 `svg/`、`png/`、`png/android/`、`preview/`，并重新导出 `3d/primary-mark-reference-1024.png`；`3d/fur-render-*` 为模型产物，不会被脚本覆盖。

## 九、Android 图标接入

2026-12-11 起，Android 端所有 logo 位已改用 `3d/fur-render-primary-1536.png`，由 `gen-fur-icons.py` 统一导出：

| 位置 | 文件 | 说明 |
| --- | --- | --- |
| 传统方形启动图标 | `app/src/main/res/mipmap-{mdpi…xxxhdpi}/ic_launcher.png` | 48/72/96/144/192，主体约占画面 86% |
| 传统圆形启动图标 | 同目录 `ic_launcher_round.png` | 圆形裁切；minSdk 26，实际由自适应图标接管 |
| 自适应图标底层 | 同目录 `ic_launcher_fur.png` | 108/162/216/324/432；主体缩到画布 63%，完整落在 72dp 可视区 |
| 自适应图标配置 | `mipmap-anydpi-v26/ic_launcher{,_round}.xml` | background 指向 `@mipmap/ic_launcher_fur`，foreground 透明 |
| 应用内左上角 | `core/designsystem/src/main/res/drawable-nodpi/brand_mark_fur.png` | 256px；首页 40dp 圆角方块、引导页 40dp 圆形 |
| Play 商店 | `docs/store/android/assets/icon-512.png` | 512×512 不透明 |

- 为什么整图做背景层：3D 渲染是照片质感，带浅灰无缝背景与接触阴影，直接作为自适应背景可保留完整光影；`foreground` 用透明层，避免系统对前景再做一次安全区缩放。
- Android 13 主题图标：照片无法压成单色剪影，故移除 `monochrome` 层；主题图标模式下显示原彩色图标。
- 重新生成：`python apps/android/branding/v2/gen-fur-icons.py`，会覆盖上述全部位图。自适应 XML 与 Compose 引用为一次性改动，不由脚本写入。

![Android 图标预览](preview/launcher-fur-preview.png)

## 十、验收对照

| 要求 | 结果 |
| --- | --- |
| 至少 1 个主 Logo + 1–2 个备选 | 主方案 A + 备选 B、C |
| 矢量源文件 + PNG 透明底 | 3 套 SVG + 各尺寸透明 PNG |
| 标注 Android 常用尺寸（48/192/512 等） | 见「五、尺寸与使用场景」与 `preview/logo-v2-board.png` |
| 3D：毛发全覆盖、原配色、浅灰背景、悬浮、摄影棚布光、高分辨率 | 见 `3d/fur-render-primary-1536.png` / `3072` |
| 简体中文描述与标注 | 本文件与预览图均为简体中文 |
| Android 全量替换 | 启动图标 10 张、自适应底层 5 张、自适应 XML 2 份、应用内品牌图、商店 512 图标均已替换，`assembleDebug` 通过 |
