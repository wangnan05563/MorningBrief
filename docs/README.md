# MorningBrief 文档索引

本目录存放产品、设计、工程、评审与合规文档；代码、脚本和构建产物不在此目录。新增文档必须在本索引登记，移动或删除文档时同步更新对应链接。

## 快速入口

- [Android PRD V1.2（当前稿）](MorningBrief-安卓App-PRD-v1.2-20261124.md)
- [系统架构设计文档](系统架构设计文档.md)
- [详细设计说明书](详细设计说明书.md)
- [部署说明](DEPLOY.md)
- [目录结构与清理记录](standards/directory-structure.md)
- [脚本目录索引](../scripts/README.md)
- [仓库根 README](../README.md)

## 产品与需求

- [MorningBrief 安卓 App PRD V1.2](MorningBrief-安卓App-PRD-v1.2-20261124.md)
- [MorningBrief 安卓 App PRD V1.1](MorningBrief-安卓App-PRD-v1.1-20261124.md)
- [MorningBrief 安卓 App PRD V1.1 评审报告](MorningBrief-安卓App-PRD-v1.1-评审报告-20261124.md)
- [MorningBrief 安卓 App PRD V1.0（历史稿）](MorningBrief-安卓App-PRD-v1.0-20261124.md)
- [需求规格说明书](需求规格说明书.md)
- [需求规格说明书 - 小程序多频道适配](需求规格说明书-小程序多频道适配.md)
- [需求规格说明书 - 小程序功能补充](需求规格说明书-小程序功能补充.md)
- [需求规格说明书 - UX 优化](需求规格说明书-UX优化.md)
- [运营端移动端适配 - 需求规格说明书](运营端移动端适配-需求规格说明书.md)
- [工作流队列管理系统需求规格说明书](工作流队列管理系统需求规格说明书.md)

## 设计与规范

- [系统架构设计文档](系统架构设计文档.md)
- [概要设计说明书](概要设计说明书.md)
- [详细设计说明书](详细设计说明书.md)
- [工作流队列管理系统概要设计说明书](工作流队列管理系统概要设计说明书.md)
- [三模块关系图谱（drawio）](三模块关系图谱.drawio)
- [每日听书频道专有流程规范](每日听书频道专有流程规范.md)
- [素材多输入渠道说明](素材多输入渠道说明.md)
- [目录结构与清理记录](standards/directory-structure.md)

## 工程、运维与数据

- [部署说明](DEPLOY.md)
- [请求字段对齐登记表](请求字段对齐登记表.md)
- [文档整理记录 2026-10-30](文档整理记录-2026-10-30.md)
- [Android 工程说明](../apps/android/README.md)
- [Android 品牌资源说明](../apps/android/branding/README.md)

## 评估与计划

- [业务范围扩展可行性评估](业务范围扩展可行性评估.md)
- [业务范围扩展实施计划](业务范围扩展实施计划.md)
- [重构实施计划](重构实施计划.md)
- [读容量天花板架构路线评估](读容量天花板架构路线评估.md)
- [闲鱼项目复用分析](闲鱼项目复用分析.md)

## 评审、排查与验收

- [排查 - T05753 课程生成链路与素材相关性 - 20261115](排查-T05753-课程生成链路与素材相关性-20261115.md)
- [验收报告 - 小程序多频道适配 M2](验收报告-小程序多频道适配M2.md)
- [小程序代码走查 2026-08-15](miniprogram-code-review-2026-08-15.md)
- [T00914 每日听书质量检查与改善](T00914_每日听书质量检查与改善.md)
- [T02909 审计读口权限裁决与类别登记](T02909_审计读口权限裁决与类别登记.md)

## 子目录

| 目录 | 内容 |
| --- | --- |
| [产品介绍/](产品介绍/) | 产品介绍文档与配图生成资产 |
| [assets/](assets/) | README 与产品介绍截图 |
| [assets-src/](assets-src/) | 截图源文件与可再生成素材 |
| [courses/](courses/) | 课程文稿与课程资源 |
| [evidence/](evidence/) | 任务证据与品牌资产取证 |
| [legal/](legal/) | [隐私政策](legal/隐私政策.md)、[用户协议](legal/用户协议.md) |
| [reviews/](reviews/) | 页面 UI 测试、质量评审与代码走查记录 |
| [sonar-reports/](sonar-reports/) | SonarQube 扫描结果归档 |
| [standards/](standards/) | 目录结构、工程规范与清理记录 |

## 路径与命名口径

- 文档放 `docs/`；构建、发布、启停脚本放 `scripts/` 或 `apps/android/scripts/`；构建产物放 `release/`，版本序列放 `.build-state/`，两者均不入库。
- 单测定位项目根统一使用 `apps/android/settings.gradle.kts` 作为稳定标记，不得依赖 `docs/README.md` 等可移动文档。
- 文档链接一律使用相对路径；新增、移动或重命名文档时同步更新本索引，保证文档链接 0 悬空。
