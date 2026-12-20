# MorningBrief SonarQube 扫描报告（修复前）

- 项目：`20_news`（MorningBrief 后端）
- 扫描实例：本地隔离 SonarQube Community Build 26.1.0.118079（`http://127.0.0.1:27100`，独立数据目录，未与同机其他 SonarQube 实例共用）
- 扫描时间：2026-12-17 02:28–02:42（scanner 提交 02:42:41，CE 任务 SUCCESS 03:13:16）
- 扫描提交：`250e19d51a8f37ce39c64d6416b5e6472c617cd2`（`main`，与 `origin/main` 同步）
- 版本：`1.0`
- CE 任务：`35c392ae-e510-467b-9304-a1919c176f03`（REPORT，SUCCESS）
- 扫描范围：`sonar.sources=backend/app`，`sonar.tests=backend/tests`，`sonar.python.version=3.12`；本次仅后端 Python（Node 24 与 SonarJS bridge 不兼容，前端暂未纳入 SonarQube 扫描）

## 结论

基线共发现 **1 个 OPEN 问题**：`python:S1192`（CRITICAL，CODE_SMELL，`backend/app/routers/api/comments.py:199`，字符串字面量 `"评论不存在"` 重复 3 次，预估修复 6min）。**没有 Bug、没有 Vulnerability、没有 Blocker/Major/Minor/Info 问题**；质量门禁 `Sonar way` 状态为 **OK**。

另有 **26 个安全热点**（Security Hotspot，非 issue，全部为 `TO_REVIEW`）需要人工复核，其中多数为历史存量项（2026-12-09 扫描中同样存在 26 个）。修复动作与复核说明见后续报告。

## 扫描指标

| 指标 | 数值 |
|---|---:|
| OPEN issue 总数 | **1** |
| Blocker / Critical / Major / Minor / Info | 0 / **1** / 0 / 0 / 0 |
| Bug / Vulnerability / Code Smell | 0 / 0 / **1** |
| 文件数 | 215 |
| 非注释代码行（ncloc） | 34,054 |
| 函数数 | 1,585 |
| 圈复杂度 | 5,969 |
| 认知复杂度 | 5,989 |
| 重复行数 / 重复率 | 299 行 / 0.6%（12 个重复块） |
| 注释行数 / 注释密度 | 12,412 / 26.7% |
| 覆盖率 | 0.0%（本次扫描沿用的 `backend/coverage.xml` 为 2026-12-09 旧文件，未反映当前测试；修复后复扫前已重跑测试覆盖率） |
| 技术债务（sqale_index） | 6 min |
| Maintainability / Reliability / Security Rating | A（1.0） / A（1.0） / A（1.0） |
| Security Review Rating | E（5.0，26 个热点未复核） |
| 安全热点 | 26（0% 已复核） |

## 质量门禁

- 质量门：`Sonar way`
- 状态：**OK**（`conditions=[]`，当前新代码周期无差异条件被评估）
- 说明：该 `OK` 仅代表门禁当前无失败条件，不代表覆盖率达标（覆盖率本次为 0.0%）。

## 问题明细（按严重度排序）

| # | 严重度 | 类型 | 规则 | 位置 | 描述 | 修复动作 |
|---:|---|---|---|---|---|---|
| 1 | CRITICAL | CODE_SMELL | `python:S1192` | `backend/app/routers/api/comments.py:199` | 字面量 `"评论不存在"` 重复 3 次（199/235/272 行），应提取为常量 | 在模块顶部定义 `COMMENT_NOT_FOUND = "评论不存在"` 并替换 3 处引用 |

## 五个扫描维度结论

| 维度 | 结论 | 证据 |
|---|---|---|
| 代码规范（风格/格式/命名） | 1 处重复字面量（`python:S1192`，CRITICAL），其余 violations=0 | violations=1（critical=1） |
| 潜在 Bug（逻辑/空指针/类型） | 0 | `bugs=0`，`reliability_rating=1.0` |
| 安全漏洞与安全热点 | 0 个 Vulnerability；26 个安全热点待复核 | `vulnerabilities=0`，`security_hotspots=26` |
| 性能与重复 | 重复率 0.6%、12 个重复块；无性能类 issue | `duplicated_lines_density=0.6` |
| 复杂度 | 圈复杂度 5,969；认知复杂度 5,989；无复杂度类 issue | measures |

## 安全热点清单（26 个，均为 `TO_REVIEW`）

| 类别 | 规则 | 数量 | 位置 |
|---|---|---:|---|
| DoS（正则回溯） | `python:S5852` | 13 | `app/routers/admin/about.py:138`；`app/services/document_ingest.py:154`；`app/services/ebook_source_service.py:39`；`app/services/quality_check_service.py:39`；`app/services/tunnel_providers.py:554`；`app/workflow/crawler/web_search.py:76/77/80/81/82`；`app/workflow/text_clean.py:44/79/83` |
| 明文 HTTP 协议 | `python:S5332` | 6 | `app/config.py:627`（2 处）；`app/services/content_service.py:619`；`app/services/document_ingest.py:311`；`app/services/rss_source_service.py:188`；`app/workflow/crawler/article_parser.py:112` |
| 弱伪随机数 | `python:S2245` | 1 | `app/services/ebook_index_service.py:250` |
| 硬编码 IP | `python:S1313` | 2 | `app/config.py:44`、`app/config.py:82`（`8.8.8.8`） |
| 非安全场景哈希 | `python:S4790` | 4 | `app/core/simhash.py:40`；`app/workflow/crawler/dedup.py:67/113`；`app/workflow/tts/synthesizer.py:300` |

## 扫描环境说明

- 用户提供的 SonarQube 令牌 `sqa_…`（已脱敏）在共享 9000 实例上校验返回 `valid:false`；共享 9000 实例多次被同机其他会话重启/切换数据目录，且 9000 实例数据库中原无 `20_news` 项目。
- 为保证扫描结论可复现，本次在同一台机器使用独立安装目录、独立端口（Web 27100 / ES 27201 / H2 27302）与独立数据目录启动隔离 SonarQube 实例，创建 `20_news` 项目并使用该实例签发的全局分析令牌完成扫描；报告中不记录任何令牌明文。
- 临时实例、数据盘及过程原始 JSON 在收尾时清理；指标与问题明细以本报告为准。

## 证据

- 扫描日志：`runtime/logs/sonar-baseline-20261217.log`（`EXECUTION SUCCESS`，`SCM revision ID '250e19d...'`）
- CE 任务：`35c392ae-e510-467b-9304-a1919c176f03`（SUCCESS）
- 原始结果（过程文件，已并入本报告，收尾清理）：`runtime/logs/sonar-baseline-20261217-{issues,measures,qg,hotspots}.json`