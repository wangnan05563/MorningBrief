# MorningBrief 文档索引

本目录保留**现行需求、架构、规范、决策、产品资料、发布合规材料**，以及**尚未闭环的评审与验收证据**。已闭环的一次性整理、实现、走查和验收报告不再单独留存，结论沉淀到[工程决策与质量治理记录](decisions/工程决策与质量治理记录.md)，明细保留在 Git 历史中。

## 快速入口

- [Android 体验优化 PRD V1.1（现行）](product/android/MorningBrief-Android-体验优化PRD-v1.1-20261204.md) · [评审报告](reviews/T07038-Android体验优化PRD-全面评审报告.md) · [交互 DEMO](product/android/demo/MorningBrief-Android-体验优化-Demo.html)
- [Android App 主 PRD V1.2](product/android/MorningBrief-Android-App-PRD-v1.2-20261124.md)
- [系统架构设计文档](architecture/系统架构设计文档.md)
- [小程序详细设计说明书 V1.2](architecture/小程序详细设计说明书-v1.2.md)
- [工程决策与质量治理记录](decisions/工程决策与质量治理记录.md)
- [部署说明](operations/部署说明.md)
- [脚本目录索引](../scripts/README.md)
- [仓库根 README](../README.md)

## 产品与需求

### 产品资料

- [Android App 产品需求文档 V1.2](product/android/MorningBrief-Android-App-PRD-v1.2-20261124.md)
- [Android 体验优化 PRD V1.1（现行）](product/android/MorningBrief-Android-体验优化PRD-v1.1-20261204.md)
- [Android 体验优化 PRD V1.0（历史稿）](product/android/MorningBrief-Android-体验优化PRD-v1.0-20261204.md)
- [对外产品介绍](product/introduction/MorningBrief-产品介绍.md)

### Android UI V2 设计交付

- [UI V2 PRD V2.0 Final（评审定稿）](product/android-ui-v2/MorningBrief-Android-UI-V2-PRD-v2.0-20261127.md)
- [UI V2 PRD V1.0（评审稿）](product/android-ui-v2/MorningBrief-Android-UI-V2-PRD-v1.0-20261127.md)
- [交互 DEMO V2.0](product/android-ui-v2/MorningBrief-Android-UI-V2-Demo-v2.0.html) · [交互 DEMO V1.0](product/android-ui-v2/MorningBrief-Android-UI-V2-Demo-v1.0.html) · [微信小程序风变体](product/android-ui-v2/MorningBrief-Android-UI-V2-Demo-WeChat.html)
- [微信变体说明](product/android-ui-v2/MorningBrief-Android-UI-V2-WeChat-Notes.md)

### 小程序需求

- [需求规格说明书 V1.2](requirements/miniprogram/需求规格说明书-v1.2.md)
- [需求规格说明书 - 功能补充 V1.3](requirements/miniprogram/需求规格说明书-功能补充-v1.3.md)
- [需求规格说明书 - 多频道适配 V1.4](requirements/miniprogram/需求规格说明书-多频道适配-v1.4.md)

### 管理端需求

- [需求规格说明书 - UX 优化 V1.0](requirements/admin/需求规格说明书-UX优化-v1.0.md)
- [需求规格说明书 - 移动端适配 V1.0](requirements/admin/需求规格说明书-移动端适配-v1.0.md)

### 工作流队列需求

- [需求规格说明书 V1.1](requirements/workflow-queue/需求规格说明书-v1.1.md)

## 架构与设计

- [系统架构设计文档](architecture/系统架构设计文档.md)
- [小程序概要设计说明书 V1.6](architecture/小程序概要设计说明书-v1.6.md)
- [小程序详细设计说明书 V1.2](architecture/小程序详细设计说明书-v1.2.md)
- [工作流队列概要设计说明书 V1.0](architecture/工作流队列概要设计说明书-v1.0.md)
- [三模块关系图谱（2026-07 历史快照）](architecture/diagrams/三模块关系图谱-历史-20260713.drawio)

## 规范与契约

- [每日听书频道专有流程规范](standards/每日听书频道专有流程规范.md)
- [素材多输入渠道说明](standards/素材多输入渠道说明.md)
- [请求字段对齐登记表](standards/请求字段对齐登记表.md)
- [Android 旧版设计令牌与兼容约束](standards/Android旧版设计令牌与兼容约束.md)
- [Android edge-to-edge 适配说明](standards/Android-edge-to-edge适配说明.md)
- [审计读口权限裁决与类别登记（T02909）](standards/T02909-审计读口权限裁决与类别登记.md)

## Android UI V2 设计规范

- [设计令牌](design/android-ui-v2/DESIGN-TOKENS.md)
- [组件规范](design/android-ui-v2/COMPONENTS.md)
- [暗色调色板](design/android-ui-v2/DARK-PALETTE.md)
- [图标与封面规范](design/android-ui-v2/ICON-COVER-SPEC.md)
- [动效规范](design/android-ui-v2/MOTION-SPEC.md)

## 评估与决策

- [工程决策与质量治理记录](decisions/工程决策与质量治理记录.md)
- [业务范围扩展可行性评估](decisions/业务范围扩展可行性评估.md)
- [业务范围扩展实施计划](decisions/业务范围扩展实施计划.md)
- [读容量天花板架构路线评估](decisions/读容量天花板架构路线评估.md)

## 运维、发布与合规

- [部署说明](operations/部署说明.md)
- [Android 构建与联调环境 SOP](operations/Android构建与联调环境SOP.md)
- [Android 发布材料包](store/android/README.md)（含[发布检查单与回滚方案](store/android/release-checklist-261126001.md)）
- [Android 隐私政策](legal/android-privacy.md) · [Android 用户协议](legal/android-terms.md)
- [小程序隐私政策](legal/隐私政策.md) · [小程序用户协议](legal/用户协议.md)

## 内容资料

- [课程讲义、文稿与质量报告](content/courses/)
- [产品介绍 Word 与配图](product/introduction/)
- [微信朋友圈宣传文案与九宫格配图](marketing/wechat-moments/朋友圈文案.md)
- [社交预览图源稿](assets-src/)

## 视觉基线

- [多机型视觉矩阵基线（3 视口 × 2 主题 × 15 状态，90 张）](design/android-ui-v2/baselines/matrix/README.md)
- [视觉矩阵差异报告（PASS 90 / DIFF 0）](design/android-ui-v2/visual-matrix/visual-matrix-diff.md)

## 当前评审与验收证据

以下文档包含未决签收、发布阻塞或 `verified=false` 事项，在闭环前继续保留：

- [UX 建议评审报告](reviews/T02336-UX建议评审报告.md)
- [Android 体验优化 PRD 全面评审报告](reviews/T07038-Android体验优化PRD-全面评审报告.md)
- [Android UI V2 高保真评审](design/android-ui-v2/HIFI-REVIEW.md)
- [Android 真机性能基线](design/android-ui-v2/T06382-PERF-BASELINE.md)
- [Android 全量 AC 验收 3/3](design/android-ui-v2/T06570-AC-ACCEPTANCE-3.md)
- [Android AC-09 追溯核对](design/android-ui-v2/T06573-AC09-TRACEABILITY.md)
- [Android 最新代码走查](design/android-ui-v2/CODE-REVIEW-2026-11-29.md)
- [验收证据保留子集说明](design/android-ui-v2/evidence/README.md)

## 目录约定

| 目录 | 内容 |
| --- | --- |
| `requirements/` | 按小程序、管理端、工作流队列划分的现行需求 |
| `architecture/` | 系统架构、概要/详细设计与架构图 |
| `standards/` | 长期规范、契约、适配约定和登记表 |
| `decisions/` | 工程决策、可行性评估、实施计划与质量治理记录 |
| `operations/` | 部署、运维与环境 SOP |
| `product/` | 产品介绍、PRD 与交互 DEMO |
| `content/` | 课程讲义、文稿和质量报告 |
| `marketing/` | 对外宣传文案与配图（微信朋友圈等） |
| `design/` | UI V2 设计规范、视觉基线与现行验收证据 |
| `reviews/` | 尚未闭环的评审报告 |
| `legal/` | 小程序与 Android 法务正文 |
| `store/` | Android 商店上架与发布材料 |
| `assets-src/` | 可再生成素材源稿 |

## 文档治理约定

- 只新增现行需求、设计、规范、决策、产品资料和发布合规材料；已闭环的一次性任务记录不单独入库。
- 过程结论统一写入[工程决策与质量治理记录](decisions/工程决策与质量治理记录.md)；每次目录调整同步更新本索引。
- 同类文档统一命名：需求/设计/PRD 使用「主题-版本-日期」（如 `MorningBrief-Android-App-PRD-v1.2-20261124.md`）；一次性任务文档以 `T` 编号开头、短横线分隔（如 `T02909-审计读口权限裁决与类别登记.md`），不再使用下划线。
- 验收截图、UI XML、测试日志等过程证据不入库；仅保留现行文档仍在引用的证据子集，见[证据保留说明](design/android-ui-v2/evidence/README.md)。
- 文档链接一律使用相对路径；新增、移动或重命名文档时同步更新本索引、正文路径、代码注释、测试和 CI 引用。
- 构建、发布、启停脚本放 `scripts/` 或 `apps/android/scripts/`；构建产物放 `release/`，版本序列放 `.build-state/`，两者均不入库。
