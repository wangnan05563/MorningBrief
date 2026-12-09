# MorningBrief SonarQube 扫描报告（修复后）

- 项目：`20_news`（MorningBrief 后端）
- 扫描实例：清理损坏库后重建的本地 SonarQube 26.1.0.118079（数据目录 `F:\sonar-data-20261209`）
- 基线扫描：2026-12-09 09:05:05（版本 `1.0`，commit `e1283b0`）
- 复扫：2026-12-09 09:10:08（版本 `1.0.20261209`，同一 commit）
- 扫描范围：`backend/app`（215 个 Python 文件，34,022 行非注释代码）；`backend/tests` 作为测试目录
- 最新 CE task：`8d33eafc-7b1d-4983-906c-b0f7e1ea4325`（SUCCESS，09:11:55→09:13:11）

## 结论

清理历史数据并重建 Sonar 实例后重新扫描：**OPEN issue 为 0**，所有严重级别、所有问题类型均为 0；覆盖率 **67.1%**，质量门禁状态为 **OK**。

需要注意：由于基线与复扫使用同一个 commit、没有新增代码行，门禁中只有 `new_violations=0` 被实际评估；`new_coverage`、`new_duplicated_lines_density`、`new_security_hotspots_reviewed` 因新代码为空而未参与判定。**这个 `OK` 不能等同于“新代码覆盖率达到 80%”。**

## 指标

| 指标 | 修复前（旧实例） | 重建后 |
|---|---|---|
| OPEN issue | 0 | 0 |
| Blocker / Critical / Major / Minor / Info | 0 / 0 / 0 / 0 / 0 | 0 / 0 / 0 / 0 / 0 |
| Bug / Vulnerability / Code Smell | 0 / 0 / 0 | 0 / 0 / 0 |
| 非注释代码行（ncloc） | 34,022 | 34,022 |
| 文件数 | 215 | 215 |
| 覆盖率 | 0.0%（XML 为空） | **67.1%** |
| 重复率 | 0.6% | 0.6% |
| 圈复杂度 | 5,963 | 5,963 |
| 认知复杂度 | 5,984 | 5,984 |
| 安全热点 | 26（无权限查看） | 26，全部 `TO_REVIEW` |
| 质量门禁 | ERROR | OK（仅 new_violations 参与） |

## 质量门禁

- 质量门：`Sonar way`
- 新代码周期：`PREVIOUS_VERSION`，基线版本 `1.0`，日期 2026-12-09 09:05:05
- 实际参与判定的条件：`new_violations = 0`，状态 `OK`
- 未参与判定：`new_coverage`、`new_duplicated_lines_density`、`new_security_hotspots_reviewed`

## 安全热点（26 个，全部待复核）

| 类型 | 数量 | 典型位置 |
|---|---|---|
| 正则回溯风险（ReDoS） | 13 | `workflow/crawler/web_search.py`、`workflow/text_clean.py`、`services/document_ingest.py` |
| 使用 HTTP 明文协议 | 6 | `config.py:627`、`services/content_service.py:619`、`services/rss_source_service.py:188` |
| 哈希用于非安全场景 | 4 | `core/simhash.py:40`、`workflow/crawler/dedup.py:67/113`、`workflow/tts/synthesizer.py:300` |
| 硬编码 IP `8.8.8.8` | 2 | `config.py:44/82` |
| 伪随机数用于安全场景 | 1 | `services/ebook_index_service.py:250` |

这些热点仍是 `TO_REVIEW`，没有批量标记为安全或已修复。

## 清理与恢复说明

- 旧 H2 主库损坏后，Sonar 数据目录已切到 `F:\sonar-data-20261209`，重建了干净数据库；`D:\tools\sonar\...\data` 已不再承载库文件。
- 旧损坏库备份、H2 恢复 SQL、恢复失败库均位于 `F:\sonar-recover-20261209`，本次按“清理历史数据”要求删除。
- 扫描范围仍只覆盖后端 Python，不含 admin-web、小程序、SCF 和 Android Kotlin。

## 证据

- 项目管理页：`http://127.0.0.1:9000/dashboard?id=20_news`
- CE 活动：`8d33eafc-7b1d-4983-906c-b0f7e1ea4325`、`4acb4129-531f-4dc8-843b-feec127b5cd5`
- 过程扫描日志已按临时文件要求清理，指标以本报告记录为准。
