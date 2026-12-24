# MorningBrief 二期未验证任务复核（2026-12-24）

> 范围：MTask 项目「MorningBrief二期」（`3c5b7f96-7ac3-46ec-b4db-9a5908bde9d3`）当前未验证清单 19 条 = 12 条 `done + verified=false` + 7 条 `todo`（均带【缺环境】/【待确认】前缀）。
> 口径：只把本轮真实执行、可复现的证据写进结论；其余条目沿用 2026-12-16 / 12-18 复核结论，不重复造证据、不伪标 `verified`。
> 上轮报告：`docs/reviews/MorningBrief二期-未验证任务复核-20261218.md`。基线：`HEAD 8807919`（与 origin/main 同步）。本轮聚焦 `T06568`（NFR-01 / NFR-02）在 build7 上的真机最终复测。

## 一、范围与结论摘要

- 清单变化：并发会话于 17:58 完成 `T09272`（更新安卓后端地址并验证语音播放，`done + verified=true`，提交 `88079193`），未验证清单由 20 条降为 19 条。
- 本轮唯一具备真机复测条件的是 `T06568`：12-18 轮已落地代码优化提交 `3c4c678` 并构建 build7（`1.0.0-20261218-001` / `261218001`），当时真机 USB 脱落未完成最终复测；本轮在同一台 Samsung SM-G9980（`R5CR716VVEM`）同一 release 包上补测 NFR-01。
- 结论：**冷启动、缓存首帧通过；掉帧未通过**（场景 A 1080×2400@480 五轮合计 2.28%、场景 B 1440×3200@640 三轮合计 2.81%，全部 >1%）；`T06568` 维持 `done + verified=false`。其余 18 条无新增证据，状态不变。
- 剩余实现（更新页掉帧二轮优化 + 真机复测）已建派生单 `T09273`。

## 二、T06568 build7 真机最终复测

### 1. 环境与安装包

| 项 | 值 |
|---|---|
| 设备 | Samsung SM-G9980 `R5CR716VVEM`，Android 15 / API 35，120Hz（`mDisplayModeSpecs` primary 48–120；framestats `INTENDED_VSYNC` 间隔 8.3 ms） |
| 安装包 | `com.morningbrief.app` release `1.0.0-20261218-001` / versionCode `261218001`（build7，lastUpdateTime 2026-12-18 18:09:21，本轮未重装） |
| 场景 A 配置 | `wm size override 1080x2400` + `wm density override 480`（逻辑 360×800 dp，本轮初态） |
| 场景 B 配置 | `wm size reset` + `wm density 640` → 1440×3200@640（复刻 12-18 配置） |
| 数据 | 更新页「重置筛选：全部」后连续上滑到底：已展示 60/60 期 · 队列 5 期（6 频道 60 期，同 12-18 种子库） |

### 2. 冷启动与缓存首帧（场景 A，5 次 COLD）

方法：`am force-stop com.morningbrief.app` → 600 ms → `logcat -c` → `am start -W -n com.morningbrief.app/.MainActivity` → 等 1.5 s → `logcat -d -s MorningBriefStartup:I | grep home_content`。另单发 1 次预热（TotalTime 269 / WaitTime 271 / activity_ms 160 / process_ms 256）未计入。

| 轮次 | TotalTime (ms) | WaitTime (ms) | activity_ms | process_ms | LaunchState |
|---|---|---|---|---|---|
| 1 | 243 | 246 | 127 | 210 | COLD |
| 2 | 200 | 204 | 155 | 222 | COLD |
| 3 | 203 | 207 | 138 | 195 | COLD |
| 4 | 200 | 203 | 114 | 176 | COLD |
| 5 | 211 | 216 | 141 | 201 | COLD |
| 中位 | **203** | 207 | 138 | 201（最大 222） | — |

判定：冷启动 ≤1.5 s、缓存首帧 ≤0.5 s **通过**。

### 3. 更新页顶部 5-cycle 掉帧

方法：回顶 3 次 `input swipe 540 900 540 1750 120` → 预热 1 轮 5-cycle（每 cycle：`input swipe 540 1700 540 1000 200` + `input swipe 540 1000 540 1700 200`，连续 5 组）→ 回顶 → `dumpsys gfxinfo com.morningbrief.app reset` → 同 5-cycle 跑 1 轮 → 等 900 ms → `dumpsys gfxinfo com.morningbrief.app`，取「Profile data in ms」最后一组的 Total frames / Janky frames 等计数。

场景 A（1080×2400@480，120Hz，5 轮）：

| 轮次 | Total | Janky | Janky % | legacy janky | p50 / p90 / p99 (ms) | Slow UI | Slow draw |
|---|---|---|---|---|---|---|---|
| 1 | 317 | 5 | 1.58% | 3 | 6 / 7 / 8 | 2 | 1 |
| 2 | 317 | 10 | 3.15% | 4 | — / 7 / 9 | 4 | 1 |
| 3 | 313 | 6 | 1.92% | 4 | 6 / 7 / 8 | 1 | 1 |
| 4 | 312 | 7 | 2.24% | 6 | 6 / 7 / 9 | 5 | 2 |
| 5 | 319 | 8 | 2.51% | 1 | 6 / 7 / 8 | 4 | 1 |
| 合计 | 1578 | 36 | **2.28%** | 18（1.14%） | — | 16 | 6 |

- 中位 2.24%（区间 1.58%–3.15%）；第 2 轮 p50 未单独记录。
- 期间 Thermal Status 2（LIGHT）、AP 45.0–46.0°C；`dumpsys cpuinfo` 近 5 分钟窗口 rimet 10%、bluetooth 10%、tencent.mm 4.2%（设备非独占）。
- framestats 抽样：2-cycle 120 帧 total p50 6.08 / p90 7.7 / max 10.23 ms，vsync 间隔 116×8.3 ms + 4×16.7 ms；另一 5-cycle 120 帧样本 2/120 超 FrameDeadline（8.59 / 8.61 ms），total 4.29–9.60 ms、均值 6.24 ms。

场景 B（1440×3200@640，复刻 12-18 配置，3 轮）：

| 轮次 | Total | Janky | Janky % | legacy janky | p50 / p90 / p99 (ms) | Slow UI | Slow draw |
|---|---|---|---|---|---|---|---|
| 1 | 316 | 9 | 2.85% | 7 | 6 / 8 / 10 | 6 | 1 |
| 2 | 326 | 9 | 2.76% | 10 | 6 / 7 / 10 | 9 | 1 |
| 3 | 320 | 9 | 2.81% | 11 | 6 / 8 / 11 | 5 | 2 |
| 合计 | 962 | 27 | **2.81%** | 28（2.91%） | — | 20 | 4 |

测后 Thermal Status 3（SEVERE）、AP 50.1°C。

### 4. 与 12-09 / 12-18 对比

| 日期 | 安装包 | 配置 | 场景 | 结果 |
|---|---|---|---|---|
| 12-09 | `1.0.0-20261208-001`（261208001） | 1080×2400 | 更新页连续滑动 1664 帧 | 37 jank，2.22% |
| 12-09 | 同上 | 同上 | 混合场景 1356 帧 | 57 jank，4.20% |
| 12-18 | build4 | 1440×3200@640 | 更新页顶部 5-cycle，合计 1415 帧 | 12 jank，0.85%（Thermal 3、54.4°C） |
| 12-24 | build7 `1.0.0-20261218-001` | 1080×2400@480，120Hz | 更新页顶部 5-cycle ×5，1578 帧 | 36 jank，2.28%（中位 2.24%） |
| 12-24 | 同上 | 1440×3200@640 | 更新页顶部 5-cycle ×3，962 帧 | 27 jank，2.81% |

- 12-18 build4 的 0.85% **本轮未复现**（同配置场景 B 为 2.81%），不作为达标依据，以 12-24 复测为准。
- 冷启动与缓存首帧在 build7 上稳定达标（TotalTime 中位 203 ms；process_ms 中位 201 ms、最大 222 ms）。

### 5. 判定

- NFR-01：冷启动通过、缓存首帧通过、**掉帧未通过**（两套配置 2.28% / 2.81%，场景 A 五轮全部 >1%）。
- NFR-02：沿用 12-18 AVD 仪器测试结论（`AccessibilityT06568Test` 9/9、`AcceptanceT06567Test#updatesCategoryFiltersCardsAndKeepsSelectedTab` 1/1）。
- **T06568 维持 `done + verified=false`**；剩余实现（更新页掉帧二轮优化与真机复测）已建派生单 `T09273`（`derivedFrom=T06568`）。

## 三、其余 18 条未闭环任务

本轮无新增证据，全部沿用 12-16 报告第三节缺口表与 12-18 报告结论；`77450cd`（版本号 1.0.20261222.002）、`8807919`（T09272 守卫单测与语音播放证据）两个提交不触及下列缺口。

| 任务 | 状态 | 未闭环缺口（沿用 12-16 / 12-18） |
|---|---|---|
| T08746 Logo 与毛发 3D 渲染 | done | 品牌方最终视觉签字 |
| T08732 全按钮图标化与点击动画 | done | 按压动效录屏、深浅色/多分辨率矩阵 |
| T07185 迷你播放器全屏过渡 | done | 低端机掉帧复测、过渡录屏 |
| T07184 首页到详情共享过渡 | done | 同上 |
| T06566 Android Auto 回归 | done | 无真实 DHU/车机 |
| T06565 晨间离线包 | done | 未等真实 06:30 触发、未压磁盘 <500MB |
| T06384 无障碍与合规守卫 | done | 播放/暂停/切集 TalkBack 路径、Scanner 清零（T07169） |
| T06380 发布签名与商店材料 | done | AAB、审核视频、证书登记（T08633）、keystore 备份（T08634） |
| T06378 Android Auto 支持 | done | 无真实车机 |
| T06376 自动下载新节目 | done | 未等 24h 真实时间窗 |
| T06375 应用内更新与崩溃收集 | done | 12-18 已落地脱敏 8 类正则与反馈附件上传；生产 OTA 清单仍指向 261214001 之前版本（COS 写权限 403），完整下载/校验/安装器唤起未走通 |
| T08634 keystore 离线备份 | todo | 密码管理器与离线介质需人工 |
| T08633 上传密钥重置 | todo | 商店开发者后台权限 |
| T07191 8–12 人可用性测试 | todo | 用户、主试、场地、知情同意 |
| T07169 Accessibility Scanner 清零 | todo | 可安装 Scanner 的设备 |
| T06385 发布检查单与回滚方案 | todo | 公网隐私页、AAB、261214002 回滚包、`check_ota` PASS、值班签字 |
| T06383 7 天稳定性 | todo | 独立测试机与 7×24 时间窗 |
| T06382 性能与功耗 | todo | 多厂商真机 + 功耗仪 |

并发说明：`T09272`（更新安卓后端地址并验证语音播放）由另一会话处理，已于 17:58 回写 `done + verified=true`（提交 `88079193`，证据 `docs/design/evidence/T09272/`），不再出现在未验证清单。

**本轮没有任何任务转为 `verified=true`**；`T06568` 因掉帧仍未达标维持未验证，其余 18 条缺口无变化。

## 四、Git、证据与收尾

- 本轮变更（仅文档，无业务代码）：
  - `docs/design/evidence/T06568/verification.txt`：追加「五、2026-12-24 build7 真机最终复测」。
  - `docs/reviews/MorningBrief二期-未验证任务复核-20261224.md`：本报告（新建）。
  - `docs/decisions/工程决策与质量治理记录.md`：第七节追加「### 2026-12-24 build7 真机最终复测（T06568）」。
- `.gitignore` 复核：`docs/verification/` 已忽略；本轮无临时文件落入仓库。
- 环境：N204（DESKTOP-N204S3J）在文档收尾阶段离线（约 18:05 起，工具均返回「执行环境无法确认或尚未就绪」），剩余文档落盘、提交推送与 MTask 回写在 G10（DESKTOP-G10O4NL，同目录 `D:\Code\MorningBrief`，`HEAD 8807919` 与 origin/main 同步）完成。N204 工作区留有同内容的未提交改动（`verification.txt` 修改，及可能未落盘的报告草稿），回连后执行 `git checkout -- .` 再 `git pull` 即可与远端一致。
- 设备收尾：测后手机 USB 脱落（`adb` 报 `device 'R5CR716VVEM' not found`，重启 adb server 后 `adb devices` 仍为空，`Get-PnpDevice -PresentOnly` 无 `VID_04E8`）。显示覆写停在 1440×3200（无 size override）+ density override 640，`/sdcard/t06568_ui.xml` 未删。回连后需执行：`adb shell wm size 1080x2400`、`adb shell wm density 480`、`adb shell rm -f /sdcard/t06568_ui.xml`。

## 五、MTask 回写状态

| 任务 | 回写动作 |
|---|---|
| T06568 | `running` + `progress start`（开工）→ 复测 → `handle_result` 追加 2026-12-18 / 2026-12-24 结论（整文保留 12-09 原文）→ `mtask_link_git_commit` 关联本轮文档提交 → `progress done` → 标注 `done`（`verified=false`，服务端自动置 `unread`） |
| T09273 | 新建派生单「【AI回写待审核】T06568 NFR-01 更新页掉帧二轮优化与真机复测（<1%）」（`derivedFrom=T06568`，`todo`），承接掉帧二轮优化与真机复测 |
| 其余 18 条 | 无新增证据，记录不改 |

状态：T06568 维持 `done + verified=false`；7 条 `todo` 维持原状；新增派生单 T09273 为 `todo`。