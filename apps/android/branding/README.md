# MorningBrief 品牌资源

> **2026-12-11 起**：Android 启动图标（含自适应）与应用内左上角品牌标已改用 `v2/3d/fur-render-primary-1536.png` 的毛发 3D 渲染，由 `v2/gen-fur-icons.py` 生成。本文件描述的 v1 矢量图标仅作历史资产与设计源；重跑 `gen-branding.py` 会把启动图标覆盖回旧版，慎用。

## 文件

| 文件 | 用途 |
| --- | --- |
| `logo.svg` | 矢量主标（512×512 viewBox，可直接编辑/缩放） |
| `logo-512.png` / `logo-192.png` / `logo-48.png` | 透明背景位图主标 |
| `store-icon-512.png` | Google Play 512×512 32-bit RGBA 商店图标（alpha 全 255） |
| `social-preview-1280x640.png` | GitHub 仓库 Social Preview |
| `app/src/main/res/mipmap-*/ic_launcher.png` | Android 旧式方形启动图标（mdpi 48 → xxxhdpi 192） |
| `app/src/main/res/mipmap-*/ic_launcher_round.png` | Android 旧式圆形启动图标 |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml` | Android 8+ 自适应图标（背景色 + 矢量前景 + Android 13 monochrome） |
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | 自适应图标前景；单色层单独生成 |

## 配色

- 品牌蓝 `#3F6C8F`（PRD 商务蓝，和 `core:designsystem` 的 primary 同源）
- 日出暖色 `#F5C16C`
- 书页白 `#FFFFFF`
- 辅助文字/标题深蓝 `#1F3C52`

## 构成与安全区

- 圆角方形底（圆角半径约 22%），中心是「日出 + 打开的书」：上方暖色太阳与五道短光，下方白色书页，中央蓝色书脊。
- 图形主体落在画布 20%~80% 区间； Adaptive 前景使用 108dp viewport，主体在 66dp 安全区内。
- 不依赖文字或字体；48px 下仍能分辨太阳、书页和书脊。深色底/单色主题图标退化为纯白剪影。

## 使用规范

- `AndroidManifest.xml` 的 `android:icon` 指向 `@mipmap/ic_launcher`，`android:roundIcon` 指向 `@mipmap/ic_launcher_round`；API 26+ 由系统优先使用 `mipmap-anydpi-v26` 的自适应图标。
- 社交预览图上传到 GitHub 仓库 Settings → Social preview。
- 禁止：拉伸变形、改配色、叠加文字、加外发光/阴影、把太阳和书页拆开单独使用。

## 重新生成

```powershell
cd apps/android
python branding/gen-branding.py
```

需要 Pillow（仅开发机依赖，不进 APK）。生成后会覆盖 `branding/*.png`、`app/src/main/res/mipmap-*/ic_launcher*.png`、adaptive XML 与 `values/colors.xml`。

## 验收

```powershell
# 构建后回读图标密度（Windows 本机路径示例）
E:\Android\sdk\build-tools\35.0.0\aapt2.exe dump badging <apk> | Select-String "application-icon"
```
