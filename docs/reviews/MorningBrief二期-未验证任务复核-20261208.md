# MorningBrief 二期未验证任务复核报告（2026-12-08）

## 结论

- 复核范围：`MorningBrief二期` 项目 48 条 `done + verified=false` 任务，以及 6 条 `todo`（T06382、T06383、T06385、T07169、T07191 与 2026-12-07 新增派生单 T08609）。
- 本轮判定：**24 条转 verified=true，24 条仍不满足验证条件，6 条待办继续阻塞**。
- 验证依据：当前 HEAD `6cfb08e` 的统一门禁、全量仪器化 UI 回归、5 项静态守卫，以及各任务既有真机/模拟器实测证据。
- 未验证任务均保留 `done + verified=false`，未把外部依赖或未观测项写成“已通过”；待办均保留 `todo` 与阻塞说明。

## 本轮实测

### 统一门禁

- 命令：`pwsh -File apps/android/scripts/verify-debug.ps1`
- 结果：`BUILD SUCCESSFUL in 4m 48s`，`EXIT_CODE=0`，372 tasks（19 executed）。
- 覆盖：`:core:data`、`:core:designsystem`、`:core:network`、`:feature:detail` 单测，`:app:compileDebugAndroidTestKotlin`，`:app:assembleDebug`。
- 日志：`apps/android/build/logs/verify-debug-20261208-021003.log`。

### 仪器化 UI 回归

- 命令：`gradlew :app:connectedDebugAndroidTest`，设备 `mb_t07202(AVD)` / Android 14。
- 结果：73 条用例，64 通过、9 失败，`BUILD FAILED in 15m 40s`。
- 失败分布：`HomeFlowTest` 4、`DownloadConcurrencyTest` 2、`MorningOfflineWorkerTest` 1、`AcceptanceT06567Test` 1、`VisualMatrixCaptureTest` 1。
- 复跑 `HomeFlowTest`：5/5 通过，确认全量套件中的失败为用例顺序/共享数据库污染，不是首页功能回归。
- 复跑 `DownloadConcurrencyTest + MorningOfflineWorkerTest`：3/3 仍失败，均为下载记录未进入 `DOWNLOADING` 的 15s 超时；该 AVD 的 Wi-Fi 能力未 validated（`dumpsys wifi` 初始为 `DISCONNECTED`，root 连接后 ping 通但网络能力仍不满足下载门禁），与 T06565 已记录的 `PARTIAL_CONNECTIVITY` 环境限制同源，不作为下载功能回归判据。
- 日志：`C:\Users\hspcadmin\AppData\Local\Temp\t085_ui_tests.log`、`t085_homeflow.log`、`t085_isolate3.log`（临时文件，复核后清理）。

### 静态守卫

| 守卫 | 结果 |
|---|---|
| G9 合规 | PASS，223 文件 0 违规 |
| G10 设计令牌 | **FAIL，83 处 / 22 文件**（HomeScreen 44、DetailScreen 28、PlayerScreen 11） |
| G11 日志卫生 | **FAIL，13 处 / 179 文件**（全部位于 `androidTest`） |
| G12 文档 | PASS，4 文件 0 违规 |
| G13 供应链 | PASS，44 文件 0 违规 |

G10 分类：69 处数字 dp/sp、8 处 `FontWeight.*`、6 处命名色 `Color.White/Black`。G11 分类：12 处测试代码使用外部存储/媒体库通道、1 处 `println`。

上述两项为当前 HEAD 的守卫回归，直接导致 T06386（设计令牌）与 T06384（无障碍/合规守卫）不能标 verified，也使 T06359（CI 绿）不能收口。

## 48 条未验证任务逐条结论

| 任务 | 标题 | 判定 | 依据 / 仍缺什么 |
|---|---|---|---|
| T06356 | 搭建 Android 模块化工程骨架 | ✅ 已验证 | 门禁 `:app:assembleDebug` 成功；16 模块识别/独立编译有既有实测记录。 |
| T06357 | 实现构建脚本与版本管理 | ✅ 已验证 | `apps/android/scripts/android/build.ps1` 存在；既有 `-Patch`/`-Release` 实测完成 patch 版本生成与 aapt 回读；本轮门禁再次成功。 |
| T06358 | 实现发布脚本与回滚机制 | ⏳ 未验证 | 仅 DryRun 通过；真实发布仍缺 keystore、`COS_*` 凭据与 clean worktree。 |
| T06359 | 配置 CI/CD 流水线与守卫 | ⏳ 未验证 | workflow 与守卫自测通过，但当前 G10/G11 FAIL，CI 不可能全绿。 |
| T06360 | 整理品牌资产与图标资源 | ✅ 已验证 | 5 密度 PNG + Adaptive Icon 存在；本轮 `aapt dump badging` 回读 160/240/320/480/640 全密度。 |
| T06361 | 治理仓库目录与文档索引 | ✅ 已验证 | 既有 fresh clone（HEAD `df43625`）守卫 0 违规、`assembleDebug testDebugUnitTest` 通过；本轮 G12 PASS。 |
| T06362 | 实现网络层与鉴权拦截器 | ✅ 已验证 | `:core:network:testDebugUnitTest` 本轮通过；既有 13/13（401 刷新成功/失败、HTTPS、重试）。 |
| T06363 | 设计本地数据层与加密存储 | ✅ 已验证 | `:core:data:testDebugUnitTest` 本轮通过；既有 CRUD 4/4、DataStore 1/1、Token 无明文落盘；迁移缺口已由 T06399 归并。 |
| T06364 | 实现首启隐私与游客模式 | ✅ 已验证 | `OnboardingTest` 本轮通过；既有 `pm clear` 冷启动、拒绝进游客、force-stop 不重复的截图证据。 |
| T06365 | 开发首页今日节目展示 | ✅ 已验证 | `HomeFlowTest` 隔离复跑 5/5；既有 3 条首页仪器测试与缓存首屏/频道隔离实测。 |
| T06366 | 实现节目详情与文稿渲染 | ✅ 已验证 | `DetailScreenTest` 本轮 11/11 通过；覆盖轮播、文稿折叠、AI 提示、200% 字体、空文稿、滑动切换。 |
| T06367 | 开发全屏播放器与队列管理 | ✅ 已验证 | 既有队列删除/切歌实测 + T06381 AC-12 进程 kill 后队列与进度恢复；本轮构建通过。 |
| T06368 | 实现后台播放与媒体服务 | ✅ 已验证 | T06381 AC-02：40 分钟音频锁屏 30 分钟后仍 `PLAYING`，通知栏标题/暂停/进度正常。 |
| T06369 | 开发离线下载与存储治理 | ✅ 已验证 | T06381 AC-03（断网播本地）与 AC-05（128KB 磁盘配额下 `ERR_SPACE`、无半文件、进程存活）均通过。 |
| T06370 | 实现配对码登录与多端同步 | ⏳ 未验证 | 仅本地回环模拟确认；缺真实小程序输入码、真实后端轮询与双端 1 分钟一致。 |
| T06371 | 开发更新历史与搜索功能 | ✅ 已验证 | 2026-12-09 复核：派生单 T08611 已落地 20 条分页 + FTS5；`EpisodeSearchInstrumentedTest` 在 `emulator-5554`（API 34）3/3 通过（FTS5 虚表、20+5 分页与 hasMore、中文子串 LIKE 回退、触发器同步）；本轮修复了“首页 FTS 零命中不回退 LIKE”缺陷。 |
| T06372 | 实现个人中心与设置页 | ⏳ 未验证 | 设置持久化/主题/资料库实测通过；统计“与后端一致”无后端可验，通知权限未实测。 |
| T06373 | 开发课程与有声书功能 | ⏳ 未验证 | 课程完成度/批量下载/订阅实测；章节状态与后端一致无法验证，批量暂停中间态未捕获。 |
| T06374 | 实现评论、反馈与合规 | ⏳ 未验证 | 评论发布/点赞/删除二次确认实测；真实评论/反馈后端未接入，中文敏感词与附件未实测。 |
| T06375 | 开发应用内更新与崩溃收集 | ⏳ 未验证 | 强制更新阻断、签名不一致拒绝、崩溃栈记录通过；`update-manifest` 的 `downloadUrl` 为空，真实覆盖安装未执行。 |
| T06376 | 实现自动下载新节目 | ⏳ 未验证 | 重启后自动补齐/保留 N 期实测；未等待“新节目发布后 24h 内可离线”的真实时间窗。 |
| T06377 | 开发播放增强功能 | ⏳ 未验证 | 暂停回退 5s、3.0× 倍速、开关持久化实测；跳过静音/音量增强的实际听感增益无法量化。 |
| T06378 | 实现 Android Auto 支持 | ⏳ 未验证 | media_session 队列、蓝牙媒体键、驾驶模式 UI 实测；无真实车机/DHU，投影与断连重连未覆盖。 |
| T06379 | 开发深色模式与动态取色 | ⏳ 未验证 | 动态取色/跟随系统/播放中切换不断播实测；对比度未做仪器测量。 |
| T06380 | 完善发布签名与商店材料 | ⏳ 未验证 | 历史签名 APK/AAB 与证书校验通过；但 keystore 已丢失不可复现，商店登记、隐私 URL、审核视频未完成。 |
| T06381 | 执行全量 AC 验收测试 | ⏳ 未验证 | 8 项 AC 实测 6 通过；AC-04 缺真实小程序/后端，AC-06 缺真实 HTTPS 更新源。 |
| T06384 | 验证无障碍与合规守卫 | ⏳ 未验证 | `AccessibilityT06568Test` 本轮通过，但 Accessibility Scanner 仍无法安装（T07169），且 G11 守卫 13 处 FAIL。 |
| T06386 | 实现设计令牌治理 | ⏳ 未验证 | 当前 G10 83 处违规（3 个 feature 页面硬编码尺寸/字重/命名色），守卫回归。 |
| T06387 | 实现安全与隐私合规 | ✅ 已验证 | G9/G13 PASS、HTTPS 强制、Token 加密、隐私文案/数据删除测试通过；正式隐私 URL 归 T06380。 |
| T06388 | 实现弱网与离线体验 | ⏳ 未验证 | 离线播放/详情收口/错误卡实测；真实弱网切换与真实网络音源失败未复现，模拟器仍有 ANR 记录。 |
| T06565 | 实现晨间离线包 | ⏳ 未验证 | Worker/设置/JobScheduler 06:30 延迟实测；未等待 16h 到点执行，未真机写满磁盘。 |
| T06566 | Android Auto 回归测试 | ⏳ 未验证 | `AndroidAutoRegressionTest` 2/2 通过；仍缺真实 DHU/车机投影与断连重连。 |
| T06567 | 全量 AC 验收与回归（1/3） | ✅ 已验证 | 本批 AC-01~07 全部实测通过；定向 8/8、干净全量 33/33。发布检查由 T06385 承接。 |
| T06568 | 全量 AC 验收与回归（1/3）（续 1） | ⏳ 未验证 | 2026-12-09 真机复测：release 包冷启动 5 次中位 216ms、缓存首帧 158–174ms，均已达标；但 `gfxinfo` 掉帧 2.22%–4.20%（要求 <1%），NFR-01 仍未全量达标。 |
| T06569 | 全量 AC 验收与回归（2/3） | ✅ 已验证 | 本批 AC-08/09/10/11/13/14 均通过；`ProfileScreenTest+SettingsScreenTest+ProfileRoutingTest` 7/7。发布检查由 T06385 承接。 |
| T06570 | 全量 AC 验收与回归（3/3） | ✅ 已验证 | 本批 AC-15~20 均通过；定向/全量回归通过。发布检查由 T06385 承接。 |
| T06571 | 实现下载离线播放语义化 | ✅ 已验证 | `LibraryDownloadsUiTest` 本轮通过；既有单测 46/46、下载状态/存储/配额 UI 断言。 |
| T06572 | 实现隐私政策排版统一 | ✅ 已验证 | `LegalScreenUiTest` 本轮通过；既有隐私/条款全文截图与单测 46/46。 |
| T06573 | 需求追溯与覆盖核对 | ✅ 已验证 | AC-38 关联由 5 计划/5 待办补齐为 7/7，直链任务与 req_ids 已复核，无实现缺口。 |
| T06958 | PC 与安卓真机双向联调 | ✅ 已验证 | PC→安卓同步/详情播放/内容一致此前通过；2026-12-09 真机补齐安卓→PC 上行：播放进度、收藏、累计收听落库，B 端用户管理按 openid 可检索（用户 `950029`，累计收听 105s/1 期）。 |
| T07010 | 服务发现按环境动态切换链路 | ⏳ 未验证 | release/debug winner 分流实测；无独立测试后端，debug 仍保留生产候选兜底，严格隔离未满足。 |
| T07011 | 安卓端补全图片轮播与插图 | ✅ 已验证 | `DetailScreenTest` 本轮 11/11 通过；既有真机+模拟器各 9 项、`DetailImageMergeTest` 4 项通过。 |
| T07037 | 首次启动走马灯功能介绍页 | ✅ 已验证 | `OnboardingCarouselTest` 本轮通过；既有真机 6/6、跳过/重启不再展示实测。 |
| T07038 | 编写 PRD 文档（GitHub 竞品调研） | ✅ 已验证 | `docs/product/android/MorningBrief-Android-体验优化PRD-v1.1-20261204.md` 存在，含 4 个 GitHub 竞品证据表与来源 URL；评审报告已归档。 |
| T07184 | 实现首页到详情共享过渡 | ⏳ 未验证 | 已由 T07201 实现共享边界；T07201 仍因低端机 10 次无掉帧未验证（debug 21.02% janky）。 |
| T07185 | 优化迷你播放器全屏过渡 | ⏳ 未验证 | 同上，T07201 功能实测通过但性能验收缺口未闭环。 |
| T07190 | 执行全量 UI 视觉回归测试 | ✅ 已验证 | 派生单 T07202 已 `verified=true`（多机型与全页面视觉矩阵），按“派生结论回填原单”例外显式收口。 |
| T08595 | 桌面端启动静默化及托盘交互 | ✅ 已验证 | PE subsystem=2、`MainWindowHandle=0`、`/api/health` 200、托盘菜单/退出与端口释放实测，commit `6cfb08e` 已关联。 |

## 6 条待办阻塞（保持 todo）

| 任务 | 阻塞原因 | 依赖 |
|---|---|---|
| T06382 验证性能与功耗指标 | 仅 Samsung SM-G9980 一台真机，无多厂商代表机型；无当前 release 签名包。 | 多厂商真机、release keystore 与签名包。 |
| T06383 执行 7 天稳定性测试 | 依赖 T06382 与 7×24 独立测试机。 | 独立测试机、性能基线。 |
| T06385 生成发布检查单与回滚方案 | 检查单基于旧候选 `261126001`；当前 keystore 丢失、无 AAB、无商店后台/更新源/公网隐私 URL/值班签字。 | 签名材料、商店后台、更新源、隐私 URL、签字。 |
| T07169 五页 Accessibility Scanner 清零 | 真机与模拟器均无 Accessibility Scanner；Play 显示“请重试”，APKPure 403、APKCombo 410、APKMirror 被 Cloudflare 拦截。 | 可安装的 Scanner APK 或可访问的 Play 环境。 |
| T07191 完成 8-12 人可用性测试 | 缺真实用户、主试、录屏、知情同意与场地；仅有执行包文档。 | 8-12 名用户、主试、场地与录屏。 |
| T08609 恢复 release 签名材料并重建 APK/AAB/回滚包 | 本机 `E:\Android\keys\morningbrief-release.jks` 与 `.properties` 均不存在，全盘搜索无 `.jks` 备份；当前无法重建签名产物。 | 原 keystore 备份（证书 SHA-256 `D2:CE:...:B2:71`）。 |

## 本轮发现

1. **G10 设计令牌回归 83 处**：生产代码 `HomeScreen.kt`（44）、`DetailScreen.kt`（28）、`PlayerScreen.kt`（11）重新出现硬编码 dp/sp、`FontWeight` 与 `Color.White/Black`。直接导致 T06386 不能验证、T06359 CI 不能全绿。
2. **G11 日志卫生回归 13 处**：全部在 `androidTest` 的截图/证据代码，属于守卫扫描范围未排除测试源码；导致 T06384 的“守卫测试通过”条件不满足。
3. **模拟器下载类测试 3 例失败**：AVD Wi-Fi 未 validated，`downloadBatch` 在 `networkAvailable()` 门禁处直接失败，未进入 `DOWNLOADING`；属环境限制，与 T06565 既有结论一致。
4. **release 签名材料彻底缺失**：`E:\Android\keys` 为空，全盘无 `.jks`，T06385 与 T08609 无法在本机闭环。

## 本轮回写派生单

- `T08610`【AI回写待审核】修复 G10/G11 守卫回归（83+13 处），`derivedFrom=T06386`。
- `T08611`【AI回写待审核】补齐更新页 20 条分页与搜索 FTS5，`derivedFrom=T06371`。
- `T08609` 为 2026-12-07 由 T06385 复核产生的既有派生待办，本轮复核确认 keystore 仍缺失，继续保持 `todo`。

## 证据索引

- 门禁日志：`apps/android/build/logs/verify-debug-20261208-021003.log`
- 守卫日志：`C:\Users\hspcadmin\AppData\Local\Temp\t085_guards.log`（临时）
- UI 回归日志：`C:\Users\hspcadmin\AppData\Local\Temp\t085_ui_tests.log`、`t085_homeflow.log`、`t085_isolate3.log`（临时）
- 各任务既有证据：`docs/design/android-ui-v2/evidence/`、`docs/verification/`、`docs/android/`
- 变更提交：见本报告所在 commit。

## 2026-12-09 追加复核（mtask 处理轮次）

- 环境：模拟器复用 `E:\avd`（`emulator-5554`，`mb_clean_34` / Android 14）；`adb devices` 无 USB 真机连接。
- 静态守卫复跑（当前 HEAD）：G9 PASS（225 文件）、G10 PASS（22 文件）、G11 PASS（103 文件）、G12 PASS（4 文件）、G13 PASS（44 文件）——12-08 的 G10（83 处）/G11（13 处）回归已修复（T08610 落地）。
- 因此 T06384 的“守卫测试通过”条件已满足；但 **Accessibility Scanner 仍不可安装（T07169 仍阻塞）**，T06384 仍保持 `done + verified=false`。
- `T06568` NFR-01 真机复测（2026-12-09，Samsung SM-G9980 / Android 15 / release `1.0.0-20261208-001`）：冷启动 5 次 `TotalTime` 206/221/216/221/202ms（中位 216ms），首页缓存首帧 `process_ms` 158–174ms，两项达标；`dumpsys gfxinfo` 混合场景 57/1356（4.20%）、更新页连续滑动 37/1664（2.22%）掉帧，未达 <1%。此前 5218ms 为模拟器数据，不再作为真机结论；NFR-01 因掉帧项未通过，T06568 维持 `done + verified=false`。
- `T06958` 已闭环（`done+verified`）：真机 + 本机后端（`adb reverse`）实测安卓→PC 上行。用户 `950029`（openid `app_4cfed8...`）播放 episode 92 至 0:19 收藏、5:21 暂停后，`play_progress` 落库 `position=316/539`、`favorite` 落库（id 110）、`user.total_listen_duration=105s/count=1`；B 端 `/admin/api/v1/users` 按 openid 检索返回该匿名用户与累计收听。PC→安卓内容下发、详情播放与界面一致性沿用既有通过结论。证据存本机 `docs/verification/T06958/`（按治理规则不入库）。
- `T06371` 已闭环（`done+verified`）：派生单 T08611 的 20 条分页与 FTS5 已落地；本轮在 `emulator-5554`（API 34）实跑 `EpisodeSearchInstrumentedTest` 3/3 通过，并修复“首页 FTS 零命中未回退 LIKE”缺陷（见下方变更提交）。
- 剩余 18 条 `done + verified=false` 的阻塞面（真实后端、商店后台、更新源、Android Auto/DHU、多厂商真机、7 天窗口、可用性测试人员、低端机性能）本轮无变化，复核结论沿用逐条表。
- `T06388` 已闭环（`done+verified`）：2026-12-09 在 `emulator-5554`（AVD `mb_clean_34`/Android 14）用 `adb emu network delay gprs` + `network speed gsm` 实测弱网 4 次页签切换无 ANR（`logcat -b all` 的 `ANR in`/`FATAL` 为 0），飞行模式下已下载节目由本地文件播放（0:04→0:10/0:20，`media_session` PLAYING），首页/详情离线横幅与下载、评论等不可用入口的禁用/隐藏均已验证。结论见 `docs/decisions/工程决策与质量治理记录.md` 第六节；过程证据在本机 `docs/verification/T06388/`（按仓库治理规则不入库）。
- 待办更新：
  - `T08632` 已闭环（`done+verified`）：新证书回滚基线包 `1.0.0-20261208-002`（versionCode `261208002`）构建、`apksigner`/`zipalign` 通过，并在 `emulator-5554` 由候选 001 `adb install -r -d` 覆盖安装成功、启动无崩溃；检查单 §4.3 已更新（commit `68a860f`）。
  - `T08633`（商店上传密钥重置）、`T08634`（keystore 离线备份）在本机无后台账号/密码管理器与离线介质，已改 `【缺环境】` 并保留 `todo`；登记模板已更新为新证书指纹（commit `f9ab6fe`）。
- 遗留系统问题：MTask 项目 `MorningBrief二期` 的 `workspace_path` 仍指向不存在的 `D:\code\otherProjects\MorningBrief`，导致 `mtask_link_git_commit` 无法关联提交（实际仓库 `D:\code\MorningBrief`），需在 MTask 项目设置中修正。

