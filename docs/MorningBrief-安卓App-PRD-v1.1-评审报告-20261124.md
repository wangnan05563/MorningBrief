# MorningBrief 安卓 App PRD V1.1 全面评审报告

| 项 | 内容 |
| --- | --- |
| 评审对象 | `docs/MorningBrief-安卓App-PRD-v1.1-20261124.md`（117,874 字符 / 2,809 行，commit `49e3241`） |
| 评审日期 | 2026-11-24 |
| 评审方式 | 全文通读 + 代码基线交叉核对 + 跨项目证据复算 + 资产路径核验 + 竞品抽查 + 静态门禁复跑 |
| 评审结论 | **有条件通过**：架构选型、需求覆盖、复用边界与验收体系成立；存在 4 项事实性错误、8 项内部一致性问题，建议以 V1.2 修订后再冻结进 WBS |

---

## 1. 评审范围与方法

1. **全文通读**：0–11 章 + 附录 A–L + 变更记录，共 2,809 行。
2. **代码基线核对**（MorningBrief 仓库）：
   - `apps/miniprogram/app.json`：18 页、三 Tab、品牌色 `#3F6C8F`、`requiredBackgroundModes: audio`。
   - `backend/app/routers/api/*.py`：逐一核对 33 个路由装饰器与 PRD 复用/新增接口清单。
   - `backend/app/services/play_service.py`、`models/play_progress.py`、`routers/api/courses.py`、`comments.py`、`feedbacks.py`、`users.py`、`account.py`、`config.py`、`main.py`（FTS5）。
   - `apps/miniprogram/services/audio.js`（倍速）、`local-data.js` / `storage-keys.js`（偏爱频道存储）。
3. **AirMirror 资产核验**：`LICENSE`（Apache-2.0）、`NOTICE`、`scripts/build.ps1`、`release.ps1`、`build_launcher.ps1`、`app/build.gradle.kts`（versionCode 公式）、`branding/`、`scripts/gen-branding.py`。
4. **QuietSentry / EmoReply 资产路径核验**：附录 F/L 引用的脚本与文档逐一 Glob 验证。
5. **跨项目证据复算**：重跑 `count_tasks.mjs` / `count_results.mjs` / `check_task_ids.mjs`，复核 580/571/490 基线与 101 个引用任务号。
6. **竞品抽查**：AntennaPod（星数/许可/语言）、Podcini（停更时间与后继项目）。
7. **静态门禁复跑**：`node scripts/verify-t06335-prd.mjs` → `RESULT: PASS (33 checks)`。

---

## 2. 验证通过项（与代码/证据一致）

| # | PRD 声明 | 核对结果 | 依据 |
| --- | --- | --- | --- |
| 1 | 小程序 18 页、三 Tab、品牌色 `#3F6C8F` | ✅ 完全一致 | `app.json` pages/tabBar/selectedColor |
| 2 | C 端 33 个路由装饰器 | ✅ 恰好 33 个 | `backend/app/routers/api` 全量 grep |
| 3 | 附录 D 复用清单 22 个接口全部存在 | ✅ 路径、方法逐一命中 | episodes/playlogs/favorites/channels/subscriptions/courses/comments/users/feedbacks/account/client_report/cos/auth |
| 4 | 学完判定 `position/duration ≥ 0.95` | ✅ 前后端单一真相源 | `courses.py` `_COMPLETE_RATIO = 0.95`，注释指向小程序 `constants.js` |
| 5 | 小程序 JWT 7 天有效 | ✅ | `config.py` `JWT_EXPIRE_DAYS = 7` |
| 6 | 搜索 FTS5 优先、LIKE 降级 | ✅ | `main.py` `_migrate_fts5_index`，未启用 FTS5 时降级 LIKE |
| 7 | 反馈 10–500 字校验 | ✅ | `feedbacks.py` `MIN/MAX_CONTENT_LENGTH = 10/500` |
| 8 | 我的页四项统计 | ✅ | `users.py /stats` 返回 total_listen_seconds/total_listen_episodes/completed_episodes/favorite_count |
| 9 | 删除数据展示真实影响条数 | ✅ | `account.py GET /data` 返回 counts + retention |
| 10 | 偏爱频道小程序为本地存储（P1 新增跨端同步合理） | ✅ | `local-data.js` 按 openid 写 `wx.setStorageSync`，无后端接口 |
| 11 | 小程序倍速 0.75–2.0 | ✅ | `audio.js` rate 注释 0.75/1.0/1.25/1.5/2.0 |
| 12 | AirMirror Apache-2.0、脚本/品牌资产存在 | ✅ | LICENSE/NOTICE/build.ps1/release.ps1/build_launcher.ps1/branding/gen-branding.py 均在 |
| 13 | versionCode = 日期后 6 位 × 1000 + 序号 | ✅ 与 AirMirror Gradle 一致；`261124001 < 2^31`，跨年单调递增 | `app/build.gradle.kts` `date * 1000 + seq` |
| 14 | 证据基线 580 done / 571 verified / 490 有回写结论 | ✅ 复算一致（334+186+60；329+186+56；297+142+51） | MTask 原始返回落盘文件重算 |
| 15 | 引用任务号可追溯 | ✅ 101 个引用中 98 个在 done 列表；T03770/T03771/T06066 三个不在列表，但 PRD 已显式标「派生/实验」且声明不计入 580 | `check_task_ids.mjs` |
| 16 | AntennaPod 8.3k / GPL-3.0 / Java | ✅ 8,319 stars、GPL-3.0 | GitHub 页面（2026-11-24 抽查） |
| 17 | Podcini 原项目 2025-01 停更、后继 Podcini.X | ✅ 仓库最后更新 2025-01-15；Podcini.X 持续发版 | GitHub Topics / newreleases.io |
| 18 | 静态结构门禁 | ✅ 33 项 PASS | `verify-t06335-prd.mjs` |

**总体评价**：需求覆盖完整（18 页不减项、P0/P1/P2 分层清晰）、验收标准基本可测、跨项目复用有证据分级与边界声明、工程化章节可直接落地。竞品调研品类纠偏（不照抄任务描述里的「投屏/远控」示例）处理正确。

---

## 3. 问题清单

分级：**A = 必须修正**（事实错误，误导排期/验收）；**B = 应修正**（内部一致性）；**C = 建议完善**（技术准确性/可执行性）。

### A 类：必须修正（4 项）

**A1. 进度接口「新增 updated_at」与代码事实不符，后端变更被高估**
- 位置：§6.9.1（`GET /playlogs/progress/{id}` 标「**新增 `updated_at`**」）、§6.9.3（「`play_logs.updated_at`（字段）现有表补列」）。
- 事实：
  - `models/play_progress.py` L35–37：`play_progress` 表**已有** `updated_at`（server_default + onupdate）。
  - `play_service.py get_progress`：COS 主路径（L115）与 SQLite 回退（L141）**均已返回** `updated_at`。
  - 表名是 `play_progress`，不是 `play_logs`（另有 `play_log` 播放计数表，语义不同）。
- 影响：冲突合并（§6.4.4）依赖的服务端字段已端到端存在；按 PRD 排期会凭空多出一项后端「补列 + 接口改造」工作，且表名错误会误导实现。
- 建议：§6.9.1 该行改为「无变更（`updated_at` 已返回）」；§6.9.3 删除补列行；表名更正。附带更新 NFR-CAP-01 测量条件：进度写入实际为「COS 主路径 + PlayWriteBuffer 批量落 SQLite」，§6.11 的「进度写入缓冲」缓解措施后端已实现，容量风险低于 PRD 表述。

**A2. FR-BASE-15 验收「敏感词拦截提示」无现有后端支撑**
- 位置：§4.2 FR-BASE-15 验收摘要；§6.9.1 评论接口标「变更：无」。
- 事实：`comments.py POST` 仅校验节目存在与头像昵称，**无敏感词过滤**；`sensitive_filter`（AC 自动机）只接在内容生产链路 `workflow/llm/rewriter.py`。
- 影响：按现清单实现，该 P0 验收项必然不通过；评论合规又与 O-08（审核责任）联动。
- 建议：二选一并与 O-08 一起定案——① §6.9.1 评论行增加变更「POST 复用 `sensitive_filter.contains`，命中返回明确错误码」；② 若法务确认 V1 只读评论（O-08 预案），同步降级 FR-BASE-15 的发布能力与验收。

**A3. 附录 F/L 的 QuietSentry 脚本路径失效**
- 位置：附录 F「`D:\code\otherProjects\QuietSentry\tools\build.ps1`、`tools\release.ps1`」；附录 L 同。
- 事实：QuietSentry 当前仓库脚本在 **`scripts/`**（`scripts/build.ps1`、`scripts/release.ps1`），`tools/` 下无此二文件；`docs/06-发布与商店提交清单.md`、`docs/04-合规与商店审核材料.md` 存在 ✅。
- 影响：按索引取资产会落空；正是 §10.12「证据时效」风险的实例。
- 建议：更正为 `scripts/` 路径，并在附录 L 加一句「路径以当前仓库为准，任务证据中的旧路径仅作历史参考」。

**A4. AirMirror 版本状态目录前后不一致（`build/` vs `.build-state/`）**
- 位置：§10.3.1（「状态写 `build/patch-sequence.json` 与 `build/patch.txt`」）、§10.3.4（「tag 从 `build/patch.txt` 自动生成」）、附录 J T04727/T05716 行；而 §6.10、附录 E 写 `.build-state/`。
- 事实：当前 `AirMirror/scripts/build.ps1` L44–69 状态目录为 **`.build-state/`**（git-ignored）；`build/` 是 T04727 时代的旧路径。
- 影响：同一文档两套路径，读者无法判断复用源；MorningBrief 目标口径（`.build-state/`）本身正确。
- 建议：统一为 `.build-state/`，在 §10.3.1 证据行注明「任务时期为 `build/`，现行仓库已迁移」。

### B 类：应修正（8 项）

**B1. 卡片圆角两套值：12dp vs 16dp**
- §7.2 令牌表 `radius.card = 12dp`；§7.2「令牌治理」与 §10.6.1 写「卡片 16dp、内嵌 12dp」；§7.4.4 播放器封面圆角 16dp。
- NFR-UI-01 要求令牌单一来源，PRD 自身先冲突。建议：令牌表改 `radius.card = 16dp`（与治理规则、原型一致），或明确「卡片 12dp、播放器封面 16dp」两个语义令牌，二选一后全文统一。

**B2. 令牌存储位置自相矛盾**
- §6.6 DataStore 键清单含 `access_token`、`refresh_token`、`token_expires_at`；§6.2 架构图 DataStore 标注「Settings / Tokens」。
- NFR-SEC-02/12 要求 token **只进** `EncryptedSharedPreferences`（Keystore）。
- 建议：从 DataStore 键清单移除三个 token 键，单列「EncryptedSharedPreferences 键」小节；架构图 DS 改为「Settings」，另加加密存储节点。

**B3. P1 需求被写成发布门槛**
- §8.10 发布检查清单含「首启三标记、后台重建恢复、ENOSPC 兜底、六类错误态通过」；其中「首启三标记」属 FR-APP-17（**P1**），与 §4.1「P1 不阻塞首发」冲突。
- 建议：将 FR-APP-17 升为 P0（三标记治理成本低、收益直接），或在清单中把该项标注「P1，首发可豁免但需记录」。

**B4. 留存指标名实不符**
- §0 KPI 表「7 日留存 ≥ 30%」口径列写「新增设备**次日**回访口径」。次日留存与 7 日留存是两个指标。
- 建议：改为「7 日留存：新增设备第 7 日回访」或把指标名改为「次日留存」，目标值随口径重定。

**B5. 编辑残留文字**
- §3 角色表游客行「反馈（需登录？见下）」——疑问句残留，权限矩阵已明确「需登录」。
- §8.8 运营回滚条「必要时服务端 `min_version_code` 强制回退不可逆？强制更新只能前进……」——自问自答残留，且与 §6.9.4「把 `min_version_code` 调回旧版本」表述需对齐（调低门槛=允许旧版本继续使用，不是强制降级）。
- 建议：清理两处文字；把回滚语义写成一句陈述：「回滚 = `latest.json` 指回上一版本 + Release 标 pre-release + 必要时调低 `min_version_code` 放行旧版本；已装新包的用户无法强制降级，只能引导重装」。G12 文档守卫建议增加「问号残留/自问自答」检查项。

**B6. 睡眠定时 P0/P1 边界模糊**
- §4.2.4（FR-BASE-06，P0）规格含「本章结束」与「最后 30 秒音量渐弱」；§6.5 睡眠定时行同样含淡出；FR-EXT-04（P1）又列「本章结束、渐弱淡出」。
- 建议：明确 P0 = 固定时长 + 渐弱淡出（§6.5 已按 P0 设计），P1 = 本章结束 + 摇一摇重置 + 定时结束不连播；或反向裁剪，两处同步。

**B7. 版本切片与接口表的小错位**
- §4.5 M0 与 M3 均列 FR-ENG-13（重复）；§6.9.2「新增接口（P0）」表内含 unbind（标注 P1）。
- 建议：FR-ENG-13 保留 M0（守卫应在底座期建立），M3 删除；unbind 移入附录 D 的 P1 清单并在 §6.9.2 删除该行。

**B8. 包体阈值重复且单位未定义**
- NFR-PERF-09 与 NFR-PERF-12 都写 universal ≤ 35MB / arm64 ≤ 25MB；§10.7.1 要求「单位明确 MiB/MB」，但 §5.1 未声明 35/25 是 MB 还是 MiB。
- 建议：NFR-PERF-09 改为引用 NFR-PERF-12（单一来源）；在 §5.1 明确「本 PRD 包体阈值为 MiB（1 MiB = 1,048,576 B），`verify-apk.ps1` 按此换算」，与 EmoReply 证据的 MiB 口径对齐。

### C 类：建议完善（8 项）

**C1. Android 15 对 dataSync 前台服务的限制未提及**
- §6.8 批量下载用 `FOREGROUND_SERVICE_DATA_SYNC`；§5.3 `RECEIVE_BOOT_COMPLETED`（P1）用于「重启后恢复下载」。
- targetSdk 35 下：dataSync 型 FGS 每 24 小时累计约 6 小时超时（`Service.onTimeout` 必须停服务）；`BOOT_COMPLETED` 广播不允许启动 dataSync 型 FGS。
- 建议：§6.8 增加「onTimeout 保存断点并转 WorkManager 非 expedited 续传」；§5.3 开机恢复条注明「仅恢复提醒/入队，不直接起 dataSync FGS」。mediaPlayback 型不受此限，播放主链路无影响。

**C2. 字体栈与语法是 Web 口径**
- §7.2 字体族「system-ui, "PingFang SC", …」：PingFang 是 Apple 字体，Android 不存在；`font-feature-settings: "tnum"` 是 CSS 属性。
- 建议：改为「系统默认（Roboto / Noto Sans CJK SC，厂商 ROM 字体跟随系统）」；等宽数字写「Compose `TextStyle.fontFeatureSettings = "tnum"`」。

**C3. verify-apk 包名校验与 debug 后缀冲突**
- §6.10 脚本契约校验包名 `com.morningbrief.app`；§8.1 debug 有 `applicationIdSuffix = ".debug"`；§8.5 CI 对 debug 包跑 verify-apk。
- 建议：契约注明「debug variant 允许 `.debug` 后缀」，否则 CI 首跑即红。

**C4. crash-free / ANR 指标的数据源未闭环**
- §0 与 §9.4 要求 crash-free ≥ 99.5%（灰度 3 天）、ANR ≤ 0.3%；§5.6 V1 无崩溃平台（本地保存 + 反馈附件，P1 才接 Sentry）。
- 建议：明确两指标由 `POST /client/report` 的匿名崩溃/ANR 计数 + 启动事件分母计算，并把该上报并入 FR-BASE-20（P0）；FR-APP-11 的「本地崩溃栈」保持 P1 不影响指标。

**C5. App 令牌 TTL 与配对码限流参数未定**
- §6.9.2 只写 `expires_in` 字段，未给 access/refresh 默认有效期；pair/create 标「限流」无具体阈值。
- 建议：给出默认值（如 access 2 小时、refresh 30 天轮换、单设备 pair/create ≤ 5 次/10 分钟、单 IP ≤ 30 次/小时），进入接口契约冻结。

**C6. V1.1 增补后工作量未复核**
- §8.9 仍为 58 人日；V1.1 新增 18 项（多为 P0 工程约束）并入 M0–M3 但未重估。
- 建议：至少补一行「V1.1 增补主要为验收补强，预估增量 X 人日（守卫脚本/真机矩阵/7 天稳定性）」；7 天稳定性与 5 品牌矩阵的 QA 成本最容易被低估。

**C7. 原型日期星期错误**
- §4.2.1 与 §7.4.2 示例「11 月 24 日 · 周一」：2026-11-24 为周二。纯示例问题，顺手修正。

**C8. Android 8 验收载体口径**
- §9.3 C 级允许「Android 8.0 模拟器/低端真机」；§9.4 要求「5 品牌 + Android 8/12/15/16 矩阵」。
- 建议：注明「Android 8 兼容项可用模拟器；性能/后台/耗电项必须真机（与 §10.7.4 一致）」，避免验收争议。

---

## 4. 风险与未决项（维持跟踪）

1. **外部阻塞仍是发布关键路径**：Q-09 生产域名/证书、Q-10 App 备案/软著（O-01/O-02）未决；GitHub 主通道 + COS 镜像的内测分发可先行，但公开分发被此两项卡死。建议与开发并行启动。
2. **评论合规**（O-08）与 A2 联动，上线前必须定案。
3. **证据缺口已如实标注**（T03745 离线摘要链路 B 级、模拟器冷启动不作达标依据、临时密钥不可上架），处理正确；落地后需按 §10.8.3 补真机复测，本报告不重复列为问题。
4. **跨项目引用的时效性**：A3/A4 是 §10.12「证据时效」风险的两个实例，建议把「引用资产路径在落地前 Glob 核验」写进 FR-ENG-10 的验收。

---

## 5. 评审决定与建议

**结论：有条件通过（Approve with conditions）。**

- 技术路线（原生 Kotlin + Compose + Media3）、账号方案（配对码）、工程复用边界（只复用脚本/范式/验收方法）、证据分级纪律均成立，**不需要推翻任何架构级决策**。
- 进入 WBS 冻结前，完成 **A1–A4**（均为文档修正，预计 0.5 人日内）与 **B1–B8**；C 类可随 V1.2 一并处理或转为实现期注意事项。
- 建议版本策略：修订后出 **V1.2（评审通过稿）**，变更记录注明「评审修正：接口变更清单对齐代码事实、令牌存储/圆角/优先级一致性修复」；V1.0/V1.1 保留为历史基线。
- 修订后复跑 `verify-t06335-prd.mjs`，并建议给 G12 守卫追加两条检查：① 附录引用路径存在性；② 编辑残留（问号自问自答）。

**问题统计**：A 类 4 项 / B 类 8 项 / C 类 8 项，共 20 项；无架构级缺陷。

---

## 附：本次评审的核对证据索引

| 核对点 | 文件/命令 |
| --- | --- |
| 18 页/三 Tab/品牌色 | `apps/miniprogram/app.json` |
| 33 路由 | `backend/app/routers/api/*.py`（grep `@router.(get|post|put|delete)`） |
| updated_at 已存在 | `backend/app/models/play_progress.py` L35–37；`backend/app/services/play_service.py` L115、L141 |
| 进度 COS 主路径 + 写缓冲 | `backend/app/services/play_service.py` L34–99（PlayWriteBuffer） |
| 0.95 阈值 | `backend/app/routers/api/courses.py` L34 |
| 评论无敏感词过滤 | `backend/app/routers/api/comments.py` L125–173；`sensitive_filter` 仅见于 `workflow/llm/` |
| 反馈 10–500 | `backend/app/routers/api/feedbacks.py` L29–37 |
| JWT 7 天 | `backend/app/config.py` L205 |
| FTS5/LIKE | `backend/app/main.py` L739–799 |
| 四项统计 | `backend/app/routers/api/users.py` L46–98 |
| 删除影响条数 | `backend/app/routers/api/account.py` L33–45 |
| 偏爱频道本地存储 | `apps/miniprogram/services/local-data.js` L446–519 |
| 倍速 0.75–2.0 | `apps/miniprogram/services/audio.js` L299 |
| AirMirror 许可/资产 | `LICENSE`（Apache-2.0）、`NOTICE`、`scripts/*.ps1`、`branding/*`、`scripts/gen-branding.py` |
| AirMirror 状态目录 | `scripts/build.ps1` L40–69（`.build-state/`） |
| versionCode 公式 | `app/build.gradle.kts` L17–51（`date * 1000 + seq`） |
| QuietSentry 实际路径 | `scripts/build.ps1`、`scripts/release.ps1`（`tools/` 不存在）；`docs/04`、`docs/06` 存在 |
| EmoReply 资产 | `scripts/Gen-PatchVersion.ps1`、`setup-and-build-android.ps1`、`config.json`、`docs/T06065/T06066/端侧LLM*.md` 均存在 |
| 证据计数 | `count_tasks.mjs` / `count_results.mjs`（580/571/490 复算一致） |
| 引用任务号 | `check_task_ids.mjs`（101 引用，98 命中，3 个已标派生/实验） |
| 竞品抽查 | AntennaPod GitHub（8,319 stars，GPL-3.0）；Podcini 最后更新 2025-01-15，Podcini.X 活跃 |
| 静态门禁 | `node scripts/verify-t06335-prd.mjs` → PASS (33 checks) |
