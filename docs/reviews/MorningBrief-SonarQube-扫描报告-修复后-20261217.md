# MorningBrief SonarQube 扫描报告（修复后）

- 项目：`20_news`（MorningBrief 后端）
- 扫描实例：本地隔离 SonarQube Community Build 26.1.0.118079（`http://127.0.0.1:27100`，独立数据目录）
- 基线扫描：2026-12-17 02:28–03:13（版本 `1.0`，commit `250e19d`）
- 修复后复扫：
  - 第一次复扫：版本 `1.0.20261217`，CE 任务 `41058d04-f0cd-49db-968b-d32087a171cc`（SUCCESS）
  - 最新复扫（并入重跑测试生成的新鲜覆盖率报告）：版本 `1.0.20261217-cov`，CE 任务 `ddf1ad2c-4b13-422a-b0cc-57c3466c29be`（SUCCESS，2026-12-17 05:28）
- 扫描范围：`sonar.sources=backend/app`，`sonar.tests=backend/tests`，`sonar.python.version=3.12`（仅后端 Python；前端/小程序/Android 不在本项目 SonarQube 配置内）

## 结论

修复唯一 CRITICAL 问题并校正测试登记后重新扫描：**OPEN issue 为 0**，Blocker / Critical / Major / Minor / Info 全部为 0，Bug / Vulnerability / Code Smell 全部为 0；重复字面量问题已消除，技术债务 `sqale_index` 从 6 min 降为 **0 min**；质量门禁 `Sonar way` 状态为 **OK**。

26 个安全热点仍为 `TO_REVIEW`（历史存量、本轮未批量标记或修改），不计入 OPEN issue；详见下文。

## 修复前后指标对比

| 指标 | 修复前（基线 `1.0`） | 修复后（`1.0.20261217-cov`） |
|---|---:|---:|
| OPEN issue 总数 | **1** | **0** |
| Blocker / Critical / Major / Minor / Info | 0 / **1** / 0 / 0 / 0 | **0 / 0 / 0 / 0 / 0** |
| Bug / Vulnerability / Code Smell | 0 / 0 / **1** | **0 / 0 / 0** |
| violations | 1 | **0** |
| 文件数 | 215 | 215 |
| 非注释代码行（ncloc） | 34,054 | 34,055 |
| 函数数 | 1,585 | 1,585 |
| 圈复杂度 | 5,969 | 5,969 |
| 认知复杂度 | 5,989 | 5,989 |
| 重复行数 / 重复率 / 重复块 | 299 / 0.6% / 12 | 299 / 0.6% / 12 |
| 注释行数 / 注释密度 | 12,412 / 26.7% | 12,412 / 26.7% |
| 技术债务（sqale_index） | 6 min | **0 min** |
| Maintainability / Reliability / Security Rating | A（1.0） / A（1.0） / A（1.0） | A（1.0） / A（1.0） / A（1.0） |
| Security Review Rating | E（5.0） | E（5.0） |
| 安全热点（已复核率） | 26（0.0%） | 26（0.0%） |
| 覆盖率（Sonar 指标） | 0.0% | 0.0%（见下方说明） |
| 质量门禁 | OK | **OK** |

说明：ncloc +1 来自新增常量声明所在模块的可计行变化；`sqale_index` 归零来自 S1192 修复。

## 问题修复明细（按严重度）

| # | 严重度 | 类型 | 规则 | 位置 | 修复前描述 | 修复后 |
|---:|---|---|---|---|---|---|
| 1 | CRITICAL | CODE_SMELL | `python:S1192` | `backend/app/routers/api/comments.py` | 字面量 `"评论不存在"` 重复 3 次（原 199/235/272 行） | 模块顶部新增 `COMMENT_NOT_FOUND = "评论不存在"`，3 处 `raise NotFoundError(...)` 统一引用常量；复扫该规则问题清零 |

修复过程中同步处理了一处测试门禁存量缺口（非 Sonar issue，不改变运行逻辑）：`backend/tests/write_lock_callers.json` 补登记 `backend/app/routers/api/comments.py::delete_comment` 的 `write_lock` 调用，使 `test_every_call_site_is_registered` 通过；否则后端全量测试无法全绿。

## 五个扫描维度结论（修复后）

| 维度 | 结论 | 证据 |
|---|---|---|
| 代码规范（风格/格式/命名） | 0 问题 | `violations=0`，`code_smells=0` |
| 潜在 Bug（逻辑/空指针/类型） | 0 问题 | `bugs=0`，`reliability_rating=1.0` |
| 安全漏洞与安全热点 | 0 个 Vulnerability；26 个安全热点待人工复核 | `vulnerabilities=0`，`security_hotspots=26`，`security_hotspots_reviewed=0.0` |
| 性能与重复 | 无性能类 issue；重复率 0.6%、12 个重复块（均为存量，未新增） | `duplicated_lines=299`，`duplicated_lines_density=0.6` |
| 复杂度 | 圈复杂度 5,969；认知复杂度 5,989；无复杂度类 issue | measures |

## 质量门禁

- 质量门：`Sonar way`
- 状态：**OK**
- 说明：本次基线与复扫在同一未提交工作区、同一 HEAD commit 上进行；门禁 `conditions=[]`，仅表示没有失败条件，不等同于新代码覆盖率达到 80%。

## 安全热点（26 个，均为 `TO_REVIEW`，与修复前一致）

| 类别 | 规则 | 数量 | 位置 |
|---|---|---:|---|
| DoS（正则回溯） | `python:S5852` | 13 | `app/routers/admin/about.py:138`；`app/services/document_ingest.py:154`；`app/services/ebook_source_service.py:39`；`app/services/quality_check_service.py:39`；`app/services/tunnel_providers.py:554`；`app/workflow/crawler/web_search.py:76/77/80/81/82`；`app/workflow/text_clean.py:44/79/83` |
| 明文 HTTP 协议 | `python:S5332` | 6 | `app/config.py:627`（2 处）；`app/services/content_service.py:619`；`app/services/document_ingest.py:311`；`app/services/rss_source_service.py:188`；`app/workflow/crawler/article_parser.py:112` |
| 弱伪随机数 | `python:S2245` | 1 | `app/services/ebook_index_service.py:250` |
| 硬编码 IP | `python:S1313` | 2 | `app/config.py:44`、`app/config.py:82`（`8.8.8.8`） |
| 非安全场景哈希 | `python:S4790` | 4 | `app/core/simhash.py:40`；`app/workflow/crawler/dedup.py:67/113`；`app/workflow/tts/synthesizer.py:300` |

这些热点为历史存量项（2026-12-09 扫描同样为 26 个），不是本轮修复引入；按技能约束未在未获确认情况下批量标记为安全或已解决。

## 覆盖率说明

- 后端全量测试已重新生成 `backend/coverage.xml`（2026-12-17 04:53，行覆盖率 **66.99%** = 14,077 / 21,013，XML 大小 814,231 bytes）。
- 但本次隔离 Sonar 扫描的 Cobertura 传感器读取报告时抛出 `NoSuchFileException: D:\Code\MorningBrief\apps\miniprogram\images\svg-src\node_modules`（仓库内该 `node_modules` 为指向已不存在目录 `D:\code\node_module\...` 的悬空 Junction），导致 Sonar 端覆盖率指标仍显示 0.0%。该告警与代码质量无关，不影响 issue/门禁结果；已在测试执行报告中以 pytest-cov 实际输出记录覆盖率 66.99%。

## 证据

- 修复前报告：`docs/reviews/MorningBrief-SonarQube-扫描报告-修复前-20261217.md`
- 基线 CE：`35c392ae-e510-467b-9304-a1919c176f03`（SUCCESS）
- 修复后 CE：`41058d04-f0cd-49db-968b-d32087a171cc`、`ddf1ad2c-4b13-422a-b0cc-57c3466c29be`（SUCCESS）
- 代码修复：`backend/app/routers/api/comments.py`（`git diff` 可复查）；测试登记：`backend/tests/write_lock_callers.json`
- 过程扫描日志/原始 JSON 为临时文件，收尾已清理；指标以本报告及修复前报告为准。