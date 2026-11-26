# Scripts 目录索引

本目录存放仓库级构建、启停、发布、压测与维护脚本；Android 专用脚本在 `apps/android/scripts/`，两者不混放。

## 仓库级脚本

| 分组 | 入口 | 用途 |
| --- | --- | --- |
| 启停 | `start.ps1`、`stop.ps1`、`启动服务.bat`、`停止服务.bat` | 启动/停止本地后端与前端服务 |
| 环境 | `setup-env.ps1`、`环境配置.bat` | 创建虚拟环境、安装依赖、初始化配置 |
| 前端 | `build-frontend.ps1`、`前端构建.bat` | 构建管理后台 SPA |
| 桌面打包 | `build-exe.ps1`、`prebuild-version.ps1`、`构建打包.bat`、`installer.iss`（仓库根） | PyInstaller + Inno Setup 打包 |
| 发布 | `publish-release.py`、`push_to_github.ps1`、`一键发布.bat` | GitHub Release / 版本发布 |
| 压测 | `jmeter_test/` | JMeter 脚本、回归门禁与报告 |
| 校验 | `tests/`、`verify_menu_dom.py`、`verify_menu_screenshot.py`、`diag-prod.ps1` | 启动脚本、编码、菜单与生产诊断 |
| 工具 | `field_audit/`、`canvas-design/`、`ebook_treasure.py`、`gen_stats_metric_meta.py`、`legal-docs.mjs`、`probe_*.py` | 字段审计、素材生成、书源探测、法务文档 |

## Android 专用脚本

- `apps/android/scripts/android/`：Gradle 构建、APK 校验、GitHub/COS 发布。
- `apps/android/scripts/guards/`：G9-G12 质量守卫及自测。
- `apps/android/branding/gen-branding.py`：品牌图标与商店图生成，不是 App 依赖。

## 约定

- 脚本不得写入 `docs/`；生成的日志、报告、APK/AAB 与版本序列分别落到 `runtime/logs/`、`release/`、`.build-state/`，均不入库。
- 新增脚本先在本索引登记分组与用途；删除或改名同步更新引用。
- 单测定位项目根统一使用 `apps/android/settings.gradle.kts`，不要依赖 `docs/README.md` 等可移动文档。
