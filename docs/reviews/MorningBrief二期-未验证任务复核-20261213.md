# MorningBrief 二期待办与未验证任务复核（2026-12-13）

> 范围：MTask 项目「MorningBrief二期」（`3c5b7f96-7ac3-46ec-b4db-9a5908bde9d3`）当前清单 24 条（7 条 `todo`、17 条 `done + verified=false`）。
> 口径：只把本轮真实执行、可复现的证据写进结论；外部依赖未闭环的条目保持原状态，不伪标 `verified`。

## 本轮新增证据

1. **OTA 下载链路（T06358 / T06375）**
   - 新增 `apps/android/scripts/android/check_ota.py`：强制对清单中的 APK 发起**真实 GET** 并流式计算 SHA-256，专门拦截「HEAD 200、GET 403」的 COS 默认域名分发问题。
   - 生产执行：`python check_ota.py` → `PASS`，退出码 0。
   - 清单：`versionName=1.0.0-20261211-001`、`versionCode=261211001`、`minVersionCode=261210006`、`rolloutPercent=100`。
   - APK：`10,690,308` 字节；实测 SHA-256 `93f9a161d72e7b1c893026fe91a60ff53233ded917beea3e507bc2e4d2891813`，与清单一致。
2. **公网隐私政策（T06380）**
   - `https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/legal/android-privacy.html` 返回 HTTP 200、`text/html; charset=utf-8`、5,584 字节；内容与 `docs/legal/android-privacy.html` 一致（SHA-256 `42eaae4b…ad13`）。
3. **无障碍与设计守卫（T06384）**
   - G9 合规 PASS（230 文件）、G10 设计令牌 PASS（22 文件）、G11 日志卫生 PASS（106 文件）、G12 文档 PASS（4 文件）、G13 供应链 PASS（45 文件），均 `EXIT=0`。
   - `:feature:home:compileDebugKotlin` 与 `:feature:home:testDebugUnitTest` 均 BUILD SUCCESSFUL。
4. **模拟器 UI 取证（T08732 / T08746）**
   - Android 14 AVD（1080×1920，density 420）完成首启隐私页、引导页、主页离线态、重试态截图，存放于本地 `docs/verification/T08732/`（按 `.gitignore` 不入库）。
   - 主页可见底栏「今日 / 更新 / 我的」均为纯图标 + 文案结构；品牌毛发 3D 主视觉与四种启动图标形态已人工目检。
5. **应用内更新 AC-06 端到端（T06375 / T06381）**
   - 在 Android 14 模拟器安装 release `261210006 / 1.0.0-20261210-006`，把 App 内更新清单的最低支持版本设为 `261211001` 后重启：首屏直接进入「需要更新 MorningBrief」阻断页，正文为「当前版本 261210006 低于最低支持版本 261211001，请更新后继续使用。」，页面无跳过入口；代码层面 `BackHandler(enabled=true)` 拦截返回键。
   - 点击「下载并安装」后从 GitHub Release 实下 APK：`10,690,308` 字节，SHA-256 `93f9a161…1813` 与清单一致；签名证书指纹 `ef50fb32…e221d` 校验通过后拉起系统安装器。
   - 系统安装器显示「Do you want to update this app?」，确认后覆盖安装成功，`versionCode` 变为 `261211001`、`versionName` 变为 `1.0.0-20261211-001`；重新打开进入主页，阻断解除。
   - 截图存 `docs/verification/T06375/`（按 `.gitignore` 不入库）。未覆盖：签名指纹不一致的拒绝路径、崩溃收集三份栈/脱敏/清除验收。

## 24 条任务逐项结论

| 任务 | 状态 | 本轮结论 | 未闭环缺口 |
|---|---|---|---|
| T06358 发布脚本与回滚 | done | OTA 生产清单 + APK 真实 GET 校验 PASS；`release.ps1` 已改为优先 GitHub 资产，规避 COS 403 | 失败自动回滚未实测；回滚基线 `261208002` 低于线上 `261211001`；值班人未签字 |
| T06375 应用内更新与崩溃收集 | done | 生产清单/SHA 校验通过；release 包 AC-06 已端到端实跑：阻断→下载→签名/SHA 校验→系统安装→版本 261211001→阻断解除 | 签名指纹不一致拒绝路径未实测；崩溃收集三份栈/脱敏/清除未验收 |
| T06380 发布签名与商店材料 | done | 公网隐私 URL 已上线且可访问；签名身份与新证书一致 | 审核视频未录；商店后台证书登记/上传密钥重置（T08633）、keystore 离线备份（T08634）未完成 |
| T06384 无障碍与合规守卫 | done | G9–G13 全绿，首页 3 处硬编码尺寸已收敛到设计令牌并编译/单测通过 | TalkBack 真机走查、Accessibility Scanner 清零（T07169）仍缺 |
| T06381 全量 AC 验收 | done | 8 项 AC 通过 7 项；AC-06 本轮完成 release 实装闭环 | AC-04 缺真实小程序/后端；仍不能标 verified |
| T06568 全量 AC 验收（续1） | done | 真机冷启动中位 216ms、缓存首帧 158–174ms 已达标 | NFR-01 掉帧 4.20%/2.22% > 1% 门槛，未达标 |
| T06566 Android Auto 回归 | done | `AndroidAutoRegressionTest` 2/2 通过 | 无真实 DHU/车机投影、焦点与断连重连 |
| T06565 晨间离线包 | done | 选片/排期/门槛/退避/配额单测全部通过 | 未等真实 06:30 触发；未把磁盘写满到 <500MB |
| T06378 Android Auto 支持 | done | media_session 队列、蓝牙媒体键、驾驶模式 UI 已验证 | 无真实车机或 DHU |
| T06377 播放增强 | done | 暂停回退、3.0×、持久化已实测 | 跳过静音/音量增强的实际听感增益无法量化 |
| T06376 自动下载新节目 | done | 重启后自动补齐、保留 N 期已验证 | 未等待「新节目发布后 24h 内可离线」真实时间窗 |
| T06373 课程与有声书 | done | 课程/有声书主流程可用 | 章节状态与后端一致缺真实后端；批量下载暂停中间态未捕获 |
| T06370 配对码登录与多端同步 | done | 本地回环模拟通过 | 缺真实后端与真实小程序；真实轮询、双端 1 分钟一致未验证 |
| T07184 首页到详情共享过渡 | done | 共享过渡已实现 | 低端机连续 10 次无掉帧未复测；过渡录屏未产出 |
| T07185 迷你播放器全屏过渡 | done | 过渡已实现 | 同 T07184，性能与录屏证据未闭环 |
| T08732 全按钮图标化与点击动画 | done | 55 处按钮已图标化；主页纯图标底栏截图已取证 | 按压动效录屏、深浅色/多分辨率矩阵未全部产出 |
| T08746 Logo 与毛发 3D 渲染 | done | 1536 主视觉、四形态启动图标、mipmap 接入均已核对 | 品牌方/所有者最终视觉签字未完成 |
| T06382 性能与功耗 | todo | 仅一台真机，当前 release 签名包可构建但仍缺多厂商样本 | 多厂商真机 + 功耗仪；保持 todo |
| T06383 7 天稳定性 | todo | 依赖 T06382 与独立测试机 | 7×24 独立测试机与时间窗；保持 todo |
| T07191 8–12 人可用性 | todo | 仅有执行包，无用户/主试/场地 | 8–12 名用户、主试、录屏、知情同意；保持 todo |
| T07169 Accessibility Scanner 清零 | todo | 仍无可用 Scanner APK，Play 环境不可用 | 可安装 Scanner 或可访问 Play 的设备；保持 todo |
| T08633 商店上传密钥重置 | todo | 需商店开发者后台权限 | 后台登录态与重置审批；保持 todo |
| T08634 keystore 离线备份 | todo | 本机 keystore 可读、证书指纹一致 | 密码管理器与离线介质由人工执行；保持 todo |
| T06385 发布检查单与回滚方案 | todo | 检查单仍基于旧候选，缺值班签字 | 新候选检查单、回滚演练、值班人签字；保持 todo |

## Git 与忽略规则

- 本轮新增 `apps/android/scripts/android/check_ota.py` 与本报文；`.gitignore` 补充 OTA 校验 JSON 输出的本机忽略规则。
- 代码与文档提交后推送 `origin/main`；提交号见 MTask 各任务「本次回写」。

## 下一步建议

- **T06358**：在测试环境用旧包 `261210006` 走一次失败注入 + 自动回滚，补齐回滚演练证据；值班人签字后再考虑 `verified`。
- **T06375**：AC-06 正向链路已完成；剩余补签名指纹不一致的拒绝用例，以及崩溃三份栈/脱敏/清除验收后再考虑 `verified`。
- **T06381**：AC-06 已转通过，当前仅剩 AC-04 真实小程序/后端；补齐后重跑 8 项 AC。
- **T06384/T07169**：安装可用的 Accessibility Scanner，完成五页清零；TalkBack 真机走查同步补录。
- **T07184/T07185/T08732**：在低端真机补录过渡与按压动效，附 jank 指标；再更新验收结论。
