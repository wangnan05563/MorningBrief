# MorningBrief SonarQube 扫描报告（修复后）

- 项目：`20_news`（MorningBrief 后端）
- 扫描时间：2026-12-09 05:48–05:57（UTC+8）
- 扫描版本：`1.0.20261209`
- 代码版本：`e675a50441f7b04323873e688a6907fc6607e2ad`
- 扫描范围：`backend/app`（215 个 Python 文件，34,022 行非注释代码）；`backend/tests` 作为测试目录
- 扫描方式：`sonar-scanner` CLI 上传至本地 SonarQube 26.1.0.118079，CE task `272ae3d3-13ee-4b20-8116-1126eaefb324`

## 结论

复扫后 **OPEN issue 仍为 0**，所有严重级别、所有问题类型均为 0；后端覆盖率从 0.0% 恢复到 **67.1%**。代码质量问题已清零。

**质量门禁未能完成最终在线核验。** 最后一次成功读取（CE 处理完成前）仍为 `ERROR`，`new_coverage` 为旧的 0.0；CE 在 06:04 写入了覆盖率与新指标，但随后磁盘写满导致 H2 数据库损坏、服务宕机，未再取得最终门禁状态。因此本报告不将门禁记为 `OK`。

## 指标

| 指标 | 修复前 | 修复后 |
|---|---|---|
| OPEN issue | 0 | 0 |
| Blocker / Critical / Major / Minor / Info | 0 / 0 / 0 / 0 / 0 | 0 / 0 / 0 / 0 / 0 |
| Bug / Vulnerability / Code Smell | 0 / 0 / 0 | 0 / 0 / 0 |
| 非注释代码行（ncloc） | 34,022 | 34,022 |
| 文件数 | 215 | 215 |
| 覆盖率 | 0.0% | **67.1%** |
| 新代码覆盖率 | 0.0% | 未取得（CE 完成后服务不可用） |
| 重复率 | 0.6% | 0.6% |
| 圈复杂度 | 5,963 | 5,963 |
| 认知复杂度 | 5,984 | 5,984 |
| 安全热点 | 26 | 26（未复核） |
| 质量门禁 | ERROR | 未完成最终核验 |

## 质量门禁与 CE 状态

- CE 任务：`272ae3d3-13ee-4b20-8116-1126eaefb324`
- `ce.log` 显示 06:02 完成指标持久化，06:04 完成源码持久化与 `Enable analysis`，各步骤均为 `SUCCESS`。
- 服务在 CE 完成后的 06:15 前后因磁盘空间耗尽停止；最后一次可用的 `project_status` 响应仍是 CE 完成前的旧门禁值（`new_coverage=0.0`，`ERROR`）。
- 因此“覆盖率 67.1% 已写入”有日志与 API 证据；“门禁已通过”没有可靠证据，不能作为交付结论。

## 本轮实际修复内容

代码级 Sonar issue 为 0，没有需要处理的 Blocker/Critical/Major/Minor。真正修复的是覆盖率数据链路与字段审计产物：

1. 用后端全量 pytest 重新生成非空的 `backend/coverage.xml`，修复 Sonar 覆盖率读取为 0 的问题。
2. 重新生成字段审计四份事实产物，并同步 `unresolved_whitelist.json` 中漂移的行号，修复 admin-web `field-alignment` 单测失败。
3. 复跑测试与生产构建，确认没有引入新的规范或安全问题。

## 范围与残余风险

1. 扫描范围仍只覆盖后端 Python，不含 admin-web、小程序、SCF 和 Android Kotlin。
2. 26 个安全热点未复核：Token 对热点查询接口返回 403，无法获取明细。
3. SonarQube 当前不可用，H2 主库损坏，恢复副本未能恢复出核心表；原始损坏库与备份均已保留，未覆盖原始数据。

## 证据

- 扫描日志：`sonar-final-20261209.log`
- CE 日志：`D:\tools\sonar\sonarqube-26.1.0.118079\logs\ce.log`
- CE task：`272ae3d3-13ee-4b20-8116-1126eaefb324`
- 扫描结果：`http://127.0.0.1:9000/dashboard?id=20_news`（当前服务不可用）
