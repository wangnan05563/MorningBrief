# MorningBrief SonarQube 代码质量治理总结（2026-12-09）

## 结论摘要

- SonarQube 代码问题：修复前 OPEN issue **0**，修复后 OPEN issue **0**；Blocker/Critical/Major/Minor/Info 与 Bug/Vulnerability/Code Smell 均为 0。
- 覆盖率：修复前 0.0%（`coverage.xml` 为空），修复后 **67.1%**。
- 质量门禁：清理损坏历史库并重建 Sonar 后，基线 `1.0` 与复扫 `1.0.20261209` 使用同一 commit，门禁状态 **OK**；但新代码为空，只有 `new_violations=0` 参与判定，`new_coverage` 等条件未评估。这个 OK 不能等同于“新代码覆盖率达 80%”。
- 测试：后端 1802 passed / 2 skipped；admin-web lint 通过；单测 741/741；导航 51/51；E2E 首轮 659 passed / 4 failed，4 个失败用例串行复跑 4/4 通过。全量 E2E 用 4 worker 复跑至 362/676 时，被一个并发任务新增的未提交用例中断，未取得完整全绿结果。
- 生产构建：Windows 免安装目录构建成功，`release\MorningBrief` 490.1 MB，`MorningBrief.exe` 19,339,072 bytes，version `1.0.20261204.002`，git_sha `e675a50`。

## 扫描范围

仓库 `sonar-project.properties` 只覆盖后端 Python：`backend/app` 215 个文件、34,022 行 ncloc，`backend/tests` 作为测试目录。**未覆盖** `apps/admin-web`、`apps/miniprogram`、`apps/scf` 和 Android Kotlin。

## 实际修复

代码级 Sonar issue 为 0，没有可修的 Blocker/Critical/Major。实际处理的是质量数据链路：

1. `backend/coverage.xml` 原为 0 字节，导致 Sonar 覆盖率 0.0。重跑后端全量 pytest 生成非空 XML，覆盖率达到 67.1%。
2. admin-web `field-alignment` 单测因源码行号漂移失败。重新生成四份字段审计事实产物，并同步 `unresolved_whitelist.json` 的三处行号（`DatabaseAdmin.vue` 961→972、1075→1086；`KnowledgeQA.vue` 433→437）。
3. 重新执行 lint、单测、导航门禁、E2E 与生产构建，确认没有引入新的代码规范或安全问题。

## 测试结果

| 测试 | 结果 |
|---|---|
| 后端 pytest | 1802 passed，2 skipped，耗时 1495.98s，覆盖率 67% |
| admin-web lint | 通过，退出码 0 |
| admin-web 单测 | 741/741 passed |
| 导航门禁 | 51/51 passed |
| E2E 首轮 | 659 passed / 4 failed |
| 4 个失败用例串行复跑 | 4/4 passed（`ad-materials` 整套 8/8 也通过） |
| E2E 全量 4-worker 复跑 | 中断于 362/676；1 个并发任务新增用例失败 |

E2E 首轮 4 个失败均为并行资源竞争下的超时或页面被关闭（`ad-materials-ux` 两例在 `waitForTimeout` 时页面关闭，`draft-restored-notice` 字段为空，`workflow` 删除确认框未出现）；串行复跑全部通过，未见代码回归。

全量 4-worker 复跑期间，仓库里出现了其他并发任务尚未提交的 `feed-capabilities.spec.js` 改动，新增用例 `非法 ?size=999 钳到上限 100` 因请求记录尚未落位报 `Cannot read properties of undefined (reading 'size')`；该失败不属于本轮改动。为保证不在并发改动上继续耗时，复跑在 362/676 处停止，未取得 676/676 全绿。

## 生产构建

- 命令：`powershell -NoProfile -ExecutionPolicy Bypass -File scripts\build-exe.ps1 -SkipSPA -SkipDeps -SkipInstaller`
- 产物：`release\MorningBrief\MorningBrief.exe`
- 目录大小：490.1 MB
- EXE 大小：19,339,072 bytes
- 元信息：version `1.0.20261204.002`，build_date 2026-12-09，git_sha `e675a50`
- 构建使用现有 `apps/admin-web/dist`（`-SkipSPA`），未生成安装包（`-SkipInstaller`）；EXE 未做启动冒烟。

## 重建后的扫描结果

- 新实例项目：`20_news`，数据目录 `F:\sonar-data-20261209`。
- 基线分析 09:05:05（版本 `1.0`），复扫 09:10:08（版本 `1.0.20261209`），两者 commit 均为 `e1283b0`。
- OPEN issue 0；覆盖率 67.1%；ncloc 34,022；文件 215；重复率 0.6%；复杂度 5,963 / 认知复杂度 5,984。
- 质量门 `Sonar way` 状态 `OK`，但仅 `new_violations=0` 有值；`new_coverage`、`new_duplicated_lines_density`、`new_security_hotspots_reviewed` 因无新代码未参与。
- 26 个安全热点现在可读取，全部为 `TO_REVIEW`：13 个 ReDoS 正则、6 个 HTTP 明文、4 个哈希用于非安全场景、2 个硬编码 `8.8.8.8`、1 个伪随机数。

## 重大事故与限制

1. E2E 截图、PyInstaller 构建与 Sonar 同时写盘，D 盘多次逼近 0 可用空间，出现 `ENOSPC`。
2. 旧 SonarQube 的 H2 主库在 06:15 前后损坏（`File corrupted while reading record`），Web Server 无法读取后整体停止。
3. 已按“清理历史数据”要求删除旧损坏库、恢复 SQL 与恢复失败库，Sonar 使用 `F:\sonar-data-20261209` 的全新数据库；旧实例的项目历史与旧 Token 均已失效。
4. 26 个安全热点已可读取，但全部待复核，未批量标记为安全或已修复。
5. 扫描结论是“代码问题清零、覆盖率恢复、门禁在无新代码前提下为 OK”；不能等同“新代码覆盖率达标”。

## 交付物

- `docs/reviews/MorningBrief-SonarQube-扫描报告-修复前-20261209.md`
- `docs/reviews/MorningBrief-SonarQube-扫描报告-修复后-20261209.md`
- `docs/reviews/MorningBrief-SonarQube-代码质量治理总结-20261209.md`
- `release\MorningBrief\MorningBrief.exe`
