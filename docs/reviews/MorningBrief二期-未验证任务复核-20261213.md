# MorningBrief 二期待办与未验证任务复核（2026-12-13）

> 范围：MTask 项目「MorningBrief二期」（`3c5b7f96-7ac3-46ec-b4db-9a5908bde9d3`）当前清单 24 条（7 条 `todo`、16 条 `done + verified=false`，T06358 本轮转 `verified=true`）。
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
   - 发现并修复底部 Tab 语义回归：`MBBottomTabBar` 的 Text 被 `clearAndSetSemantics` 清空文本，导致 `bottomTabsExposeSelectedState` 失败；删除该修饰符后 `AccessibilityT06568Test` 9/9 通过（`failures=0 errors=0 skipped=0`，134.286s）。
   - TalkBack 在 `emulator-5554` 开启成功，首页「今日」Tab 与详情页返回键可见绿色焦点高亮，Tab 文本恢复可读；截图存 `docs/verification/T06384/`（按 `.gitignore` 不入库）。播放/暂停/切集完整人工路径与 Scanner 清零仍未完成，T06384 保持 `verified=false`。
4. **模拟器 UI 取证（T08732 / T08746）**
   - Android 14 AVD（1080×1920，density 420）完成首启隐私页、引导页、主页离线态、重试态截图，存放于本地 `docs/verification/T08732/`（按 `.gitignore` 不入库）。
   - 主页可见底栏「今日 / 更新 / 我的」均为纯图标 + 文案结构；品牌毛发 3D 主视觉与四种启动图标形态已人工目检。
5. **应用内更新 AC-06 端到端（T06375 / T06381）**
   - 在 Android 14 模拟器安装 release `261210006 / 1.0.0-20261210-006`，把 App 内更新清单的最低支持版本设为 `261211001` 后重启：首屏直接进入「需要更新 MorningBrief」阻断页，正文为「当前版本 261210006 低于最低支持版本 261211001，请更新后继续使用。」，页面无跳过入口；代码层面 `BackHandler(enabled=true)` 拦截返回键。
   - 点击「下载并安装」后从 GitHub Release 实下 APK：`10,690,308` 字节，SHA-256 `93f9a161…1813` 与清单一致；签名证书指纹 `ef50fb32…e221d` 校验通过后拉起系统安装器。
   - 系统安装器显示「Do you want to update this app?」，确认后覆盖安装成功，`versionCode` 变为 `261211001`、`versionName` 变为 `1.0.0-20261211-001`；重新打开进入主页，阻断解除。
   - 截图存 `docs/verification/T06375/`（按 `.gitignore` 不入库）。
6. **应用内更新反向与崩溃本地留存（T06375）**
   - 签名反向：在 011 包上把最低支持版本设为 `261211002`、`expectedSignatureSha256` 置零后启动，阻断页正常出现；点击下载后实下 `10,690,308` 字节，客户端返回「更新失败：更新包签名指纹不匹配，已拒绝安装」，`cache/updates` 清空，未拉起系统安装器。
   - 崩溃留存：连续 4 次 `am crash com.morningbrief.app` 后 `crash_store.xml` 仅保留 3 条；崩溃记录页显示 3 张栈卡片。
   - 清除：点击「清除全部崩溃记录」后 prefs 变为 `<map />`，页面显示「暂无崩溃记录。」。
   - 未覆盖：脱敏正则未用含真实路径/邮箱/token 的栈样本做运行时验证；反馈附件上传未实现（`FeedbackScreen` 明确为 P1 边界）。
7. **发布失败回滚演练（T06358）**
   - 从 `release.ps1` 解析并加载真实函数 `Invoke-Rollback` / `FailRelease`，未复制实现；在真实 GitHub prerelease + 远端 annotated Tag 与 COS 测试对象上注入失败。
   - `FailRelease` 退出码 1；`release_id=480115862` 与远端/本地 Tag 均被删除（API 404、`git ls-remote` 为空），COS 测试对象被删除，`android/latest.json` 恢复为演练前字节（SHA-256 `D3E27865…166`）。
   - 单独调用 `Invoke-Rollback` 的 prerelease 演练同样 PASS（`release_id=480108695`，HTTP 204 删除 Tag）。
   - 演练后生产清单未变：`versionCode=261211001`、`minVersionCode=261210006`、APK SHA-256 `93f9a161…1813`。
   - 限制：触发点为函数层故障注入，未在完整 publish 中途拔网；清理逻辑与生产同一实现。记录见 `docs/verification/T06358/rollback-drill-20261213.txt`（不入库）。
8. **011 发布检查单复核（T06385）**
   - 新增 `docs/store/android/release-checklist-261211001.md`，按 011 实测重写 15 项门禁。
   - 011 APK：`10,690,308` B、SHA-256 `93f9a161…1813`、证书 `ef50fb32…e221d`、16 KB 对齐通过、非 debuggable；生产 OTA 清单 `261211001 / min 261210006 / rollout 100`，URL 指向 GitHub。
   - 发现三项实质缺口：011 实际 9 项权限（新增 `REQUEST_INSTALL_PACKAGES`），但 APK 内置隐私正文与公网 HTML 仍是旧版 8 项口径；011 专用回滚包在 G10 缺失，`261208002` 低于 011 不能作为正常回滚；`check_ota.py` 本轮 GitHub APK GET 连接重置，未复现 PASS。
   - 已在仓库补齐 `data-safety.md`、两份隐私正文与公网 HTML；本地 HTML `5,839` B / `445138b1…75fa`，但本机无 COS 凭据，尚未上传。T06385 保持 `todo + verified=false`。

## 24 条任务逐项结论

| 任务 | 状态 | 本轮结论 | 未闭环缺口 |
|---|---|---|---|
| T06358 发布脚本与回滚 | done + verified | DryRun `EXIT=0`；生产 011 资产完整；`FailRelease` 真机演练 PASS：GitHub Release/Tag、COS 对象全删，`latest.json` 恢复字节一致 | 完整 publish 中途拔网未演练；降级回滚基线仍低于线上；值班签字转 T06385 |
| T06375 应用内更新与崩溃收集 | done | AC-06 正向与签名反向均实测通过；崩溃三份上限、记录页展示、一键清除均通过 | 脱敏未用敏感样本实测；反馈附件上传未实现（P1）；离线首次启动仍依赖内置 006 清单 |
| T06380 发布签名与商店材料 | done | 公网隐私 URL 已上线且可访问；签名身份与新证书一致 | 审核视频未录；商店后台证书登记/上传密钥重置（T08633）、keystore 离线备份（T08634）未完成 |
| T06384 无障碍与合规守卫 | done | G9–G13 全绿；首页 3 处硬编码尺寸已收敛；修复底部 Tab 语义回归，`AccessibilityT06568Test` 9/9 通过；TalkBack 焦点高亮与顺序 spot check 完成 | 播放/暂停/切集完整 TalkBack 路径、Accessibility Scanner 清零（T07169）仍缺 |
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
| T06385 发布检查单与回滚方案 | todo | 已新增 011 检查单并核验 APK/签名/对齐/生产 OTA 清单；补齐仓库内 9 项权限披露与公网 HTML | 011 内置正文/公网页仍旧版（公网页未上传）；011 专用回滚包缺失；商店后台、值班签字未完成 |

## Git 与忽略规则

- 本轮新增 `apps/android/scripts/android/check_ota.py` 与本报文；`.gitignore` 补充 OTA 校验 JSON 输出的本机忽略规则。
- 无障碍修复提交 `863d609`（`fix(designsystem): 恢复底部 Tab 文本语义并闭合无障碍回归 (T06384)`），已推 `origin/main`（`6c8bf77..863d609`）。
- 发布检查单提交 `9f3dcad`（`docs(release): 生成 011 发布检查单并补齐安装权限披露 (T06385)`），已推 `origin/main`（`567e174..9f3dcad`）。
- 代码与文档提交后推送 `origin/main`；提交号见 MTask 各任务「本次回写」。

## 下一步建议

- **T06358**：DryRun、真实发布、`FailRelease` 回滚清理均已实测；剩余仅完整 publish 中途失败未演练，值班签字由 T06385 承接。
- **T06375**：AC-06 正向与签名反向已完成；剩余脱敏运行时样本与反馈附件上传（P1），补齐后再考虑 `verified`。
- **T06381**：AC-06 已转通过，当前仅剩 AC-04 真实小程序/后端；补齐后重跑 8 项 AC。
- **T06384/T07169**：T06384 已完成自动化 9/9 与 TalkBack 焦点顺序 spot check；仍需在可联网设备补完播放/暂停/切集三条人工路径，并安装 Accessibility Scanner 完成五页清零后再转 `verified`。
- **T06385**：011 检查单已生成；下一步用 `261211002` 重打包内置隐私正文、上传公网 HTML、重建同证书回滚包并做覆盖安装演练，最后补商店后台与值班签字。
- **T07184/T07185/T08732**：在低端真机补录过渡与按压动效，附 jank 指标；再更新验收结论。
