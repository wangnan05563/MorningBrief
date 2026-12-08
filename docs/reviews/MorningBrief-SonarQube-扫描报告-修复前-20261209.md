# MorningBrief SonarQube 扫描报告（修复前）

- 项目：`20_news`（MorningBrief 后端）
- 扫描时间：2026-12-09 05:02–05:11（UTC+8）
- 扫描版本：`1.0.20261209`
- 代码版本：`0875fe53b8bc8445e372036ca108a30cda2f3e2f`
- 扫描范围：`backend/app`（215 个 Python 文件，34,022 行非注释代码）；`backend/tests` 作为测试目录
- 扫描方式：`sonar-scanner` CLI 上传至本地 SonarQube 26.1.0.118079，CE task `d8a77b2d-bca8-4c28-a70c-55296aa4a13f`

## 结论

代码级问题为 **0**。本轮阻塞质量门禁的不是代码缺陷，而是覆盖率报告缺失：`backend/coverage.xml` 为 0 字节，Sonar 读到覆盖率 0.0，导致 `new_coverage` 门禁失败。

## 指标

| 指标 | 数值 |
|---|---|
| OPEN issue 总数 | 0 |
| Blocker / Critical / Major / Minor / Info | 0 / 0 / 0 / 0 / 0 |
| Bug / Vulnerability / Code Smell | 0 / 0 / 0 |
| 非注释代码行（ncloc） | 34,022 |
| 文件数 | 215 |
| 覆盖率 | 0.0% |
| 新代码覆盖率 | 0.0%（门槛 80%） |
| 重复率 | 0.6% |
| 圈复杂度 | 5,963 |
| 认知复杂度 | 5,984 |
| 安全热点 | 26（未复核） |

## 质量门禁

状态：**ERROR**。

- `new_coverage = 0.0 < 80`
- 历史初始状态下还存在 `new_security_hotspots_reviewed = 0 < 100`；本轮将 `projectVersion` 提升到 `1.0.20261209` 后，新代码周期切换到上一版本 `1.0`，该条件不再出现在当前门禁中。

## 范围与权限说明

1. 仓库 `sonar-project.properties` 只声明了后端 Python 源码，**未覆盖** `apps/admin-web`、`apps/miniprogram`、`apps/scf` 和 Android Kotlin。
2. 用户提供的 Token 可调用 `issues/search`、`measures/component`、`qualitygates/project_status` 等接口，但对 `projects/search`、`components/show`、`hotspots/search` 返回 403，因此 26 个安全热点只能确认数量，无法拉取明细或在 API 侧复核。

## 证据

- 扫描 CE task：`d8a77b2d-bca8-4c28-a70c-55296aa4a13f`
- 扫描结果：`http://127.0.0.1:9000/dashboard?id=20_news`（当前服务不可用）
- 过程扫描日志已按临时文件要求清理，指标以本报告记录为准。
