# MorningBrief 文档索引

本目录只保留三类内容：**现行规范与设计**、**未实现的产品方案（PRD + DEMO）**、**可直接复用的发布与合规材料**。带日期的一次性排查、验收、评审、扫描日志不再单独留存，结论统一沉淀到[工程决策与质量治理记录](工程决策与质量治理记录.md)。

## 快速入口

- [Android App PRD V1.2（当前实现基线）](MorningBrief-安卓App-PRD-v1.2-20261124.md)
- [Android UI V2 PRD（未实现，Final 定稿）](prd/android-ui-v2/MorningBrief-Android-UI-V2-Final-PRD.md) · [交互 DEMO](prd/android-ui-v2/MorningBrief-Android-UI-V2-Final-Demo.html)
- [系统架构设计文档](系统架构设计文档.md)
- [详细设计说明书](详细设计说明书.md)
- [工程决策与质量治理记录](工程决策与质量治理记录.md)
- [部署说明](DEPLOY.md)
- [文档整理记录 2026-11-27](文档整理记录-20261127.md)
- [脚本目录索引](../scripts/README.md)
- [仓库根 README](../README.md)

## 产品与需求

- [Android App PRD V1.2](MorningBrief-安卓App-PRD-v1.2-20261124.md)
- [Android UI V2 PRD（未实现，Final 定稿）](prd/android-ui-v2/MorningBrief-Android-UI-V2-Final-PRD.md)
- [Android UI V2 PRD V1.0（评审基线稿）](prd/android-ui-v2/MorningBrief-Android-UI-V2-PRD.md)
- [需求规格说明书](需求规格说明书.md)
- [需求规格说明书 - 小程序多频道适配](需求规格说明书-小程序多频道适配.md)
- [需求规格说明书 - 小程序功能补充](需求规格说明书-小程序功能补充.md)
- [需求规格说明书 - UX 优化](需求规格说明书-UX优化.md)
- [运营端移动端适配 - 需求规格说明书](运营端移动端适配-需求规格说明书.md)
- [工作流队列管理系统需求规格说明书](工作流队列管理系统需求规格说明书.md)

## 架构与设计

- [系统架构设计文档](系统架构设计文档.md)
- [概要设计说明书](概要设计说明书.md)
- [详细设计说明书](详细设计说明书.md)
- [审计读口权限裁决与类别登记（T02909）](T02909_审计读口权限裁决与类别登记.md)
- [工作流队列管理系统概要设计说明书](工作流队列管理系统概要设计说明书.md)
- [三模块关系图谱（drawio）](三模块关系图谱.drawio)

## 频道与流程规范

- [每日听书频道专有流程规范](每日听书频道专有流程规范.md)
- [素材多输入渠道说明](素材多输入渠道说明.md)
- [请求字段对齐登记表](请求字段对齐登记表.md)

## 评估与规划

- [业务范围扩展可行性评估](业务范围扩展可行性评估.md)
- [业务范围扩展实施计划](业务范围扩展实施计划.md)
- [读容量天花板架构路线评估](读容量天花板架构路线评估.md)

## 发布与合规

- [Android 发布材料包](store/android/README.md)（含[发布检查单与回滚方案](store/android/release-checklist-261126001.md)）
- [Android 隐私政策](legal/android-privacy.md) · [Android 用户协议](legal/android-terms.md)
- [小程序隐私政策](legal/隐私政策.md) · [小程序用户协议](legal/用户协议.md)
- [Android 设计令牌](standards/design-tokens.md)
- [目录结构与清理规范](standards/directory-structure.md)

## 子目录

| 目录 | 内容 | 保留理由 |
| --- | --- | --- |
| [产品介绍/](产品介绍/) | 产品介绍 Markdown / Word 与配图 | 对外交付物 |
| [assets-src/](assets-src/) | 社交预览图源稿（SVG） | 可再生成素材 |
| [courses/](courses/) | 课程频道样例：讲义、文稿、音频与质量报告 | 内容质量基线 |
| [legal/](legal/) | 小程序与 Android 隐私政策、用户协议 | 合规必备 |
| [prd/](prd/) | 未实现的 Android UI V2 PRD 与单文件 DEMO | 待开发方案 |
| [reviews/](reviews/) | UX 建议评审、最新会话代码走查（风险清单） | 仍有待办价值 |
| [standards/](standards/) | 设计令牌与目录结构规范 | 工程规范 |
| [store/](store/) | Android 商店上架文案、数据安全表、截图与发布检查单 | 发布必备 |

## 文档治理约定

- 只新增**现行**规范、设计、未实现方案和发布合规材料；一次性任务记录、逐页评审、扫描日志不单独入库。
- 过程结论统一写入[工程决策与质量治理记录](工程决策与质量治理记录.md)；每次目录调整同步更新本索引与[文档整理记录](文档整理记录-20261127.md)。
- 文档链接一律使用相对路径；新增、移动或重命名文档时同步更新本索引，保证文档链接 0 悬空。
- 构建、发布、启停脚本放 `scripts/` 或 `apps/android/scripts/`；构建产物放 `release/`，版本序列放 `.build-state/`，两者均不入库。
