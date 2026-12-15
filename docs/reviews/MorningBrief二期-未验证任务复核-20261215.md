# MorningBrief 二期待办与未验证任务复核（2026-12-15）

> 范围：MTask 项目「MorningBrief二期」（`3c5b7f96-7ac3-46ec-b4db-9a5908bde9d3`）当前清单 23 条 = 7 条 `todo` + 16 条 `done + verified=false`。
> 口径：只把本轮真实执行、可复现的证据写进结论。没有新增证据的条目沿用 2026-12-13 复核结论，不重复造证据、不伪标 `verified`。
> 上轮报告：`docs/reviews/MorningBrief二期-未验证任务复核-20261213.md`。

## 一、本轮实际执行的门禁

| # | 门禁 | 命令 | 结果 |
|---|---|---|---|
| 1 | Python 语法 | `python -m py_compile check_ota.py render_privacy.py` | 退出码 0 |
| 2 | 隐私页一致性 | `render_privacy.py --check`（临时 `pip --target` 安装 Markdown） | `OK: docs/legal/android-privacy.html is up to date` |
| 3 | Kotlin 编译 | `:core:designsystem:compileDebugKotlin`、`:feature:home:compileDebugKotlin`、`:app:compileDebugAndroidTestKotlin` | 退出码 0 |
| 4 | 单测 | `:core:designsystem:testDebugUnitTest`、`:feature:home:testDebugUnitTest` | 退出码 0 |
| 5 | PowerShell 语法 | `build.ps1` / `release.ps1` / `verify-apk.ps1` AST 解析 | 三个文件 `PARSE OK` |
| 6 | 发布脚本 DryRun | `release.ps1 -DryRun -Channel both`（Windows PowerShell 5.1 与 pwsh 7） | 修复后两条路径均退出码 0 |
| 7 | APK 完整性 | `verify-apk.ps1`（PS 5.1 与 pwsh 7） | `package=com.morningbrief.app versionName=1.0.0-20261214-001 versionCode=261214001 size=10.68 MiB align=16KB signature=verified` |
| 8 | OTA 真实下载 | `check_ota.py`（生产 COS 清单 / GitHub Release 清单） | 均退出码 2：清单可拉取，APK 下载连续 3 次失败（`WinError 10060/10054`）；按设计重试后收敛为 `CheckError`，无 traceback |
| 9 | 设备侧 | N204：`adb devices` 空、无 emulator 二进制；G10：`adb devices` 空 | 无可用真机/模拟器，仪器测试与 UI 取证本轮无法执行 |

## 二、本轮修复的代码缺陷

两个缺陷都是「在 Windows PowerShell 5.1 下把原生命令的 stderr 升级成终止错误」，属于上一轮 PS 5.1 兼容修复的漏网项：

1. **`release.ps1`（`gh auth status 2>$null`）** —— `gh auth status` 的状态行固定写 stderr，在 `$ErrorActionPreference='Stop'` 下直接终止。复现：`release.ps1 -DryRun -Channel both` 在 PS 5.1 退出码 1，报 `NativeCommandError: github.com`。修复：局部把 EAP 降为 `Continue`，用 `*> $null` 吞掉全部流，只取退出码，随后恢复原 EAP。
2. **`verify-apk.ps1`（apksigner / zipalign / aapt / jar）** —— `apksigner` 的 JDK 提示（`WARNING: A restricted method in java.lang.System has been called`）走 stderr，同样触发终止。复现：`verify-apk.ps1 -Apk …` 在 PS 5.1 退出码 1，且未输出任何校验结论。修复：新增 `Invoke-Native` 辅助函数，统一「局部放宽 EAP + 合并 stderr + 返回输出与退出码」，四个工具调用改为显式 `-Arguments` 数组传参（避免 pwsh 7.4+ 的 `-P` 与 `-ProgressAction`/`-PipelineVariable` 前缀歧义）。

修复后两脚本在 PS 5.1 与 pwsh 7 下均退出码 0，且 `verify-apk.ps1` 对 20261214-001 给出完整通过结论。

## 三、新版本 20261214-001 的取证结论

| 项 | 结果 |
|---|---|
| 版本 / 包名 | `1.0.0-20261214-001` / `261214001` / `com.morningbrief.app` |
| APK | `11,195,384` B，SHA-256 `783ab15d…e733` |
| 签名 | 证书 `ef50fb32…e221d`（与 011 同一身份），v2 有效，16 KB 对齐通过 |
| 权限 | 9 项（含 `REQUEST_INSTALL_PACKAGES`、`RECEIVE_BOOT_COMPLETED`） |
| 内置隐私正文 | **已修正**：`4,149` B，含两项新增权限说明（011 内置正文缺这两条） |
| 公网隐私页 | 仍旧版（`5,584` B / `42eaae4b…`），新版 `5,839` B / `445138b1…` 未上传 |
| GitHub Release | `v1.0.0-20261214-001` 已发布，4 个资产；APK 的 GitHub `digest` 与本地 SHA-256 一致 |
| 生产 OTA | **仍为 011**（`261211001`），本候选未进入自动更新链路 |
| AAB | 本候选未产出 |
| 本候选回滚包 | 缺失；现有 `261211002` 低于 `261214001`，不能作为正常升级回滚 |

逐项检查单见 `docs/store/android/release-checklist-261214001.md`。

## 四、23 条任务逐项结论

| 任务 | 状态 | 本轮结论 | 未闭环缺口 |
|---|---|---|---|
| T08746 Logo 与毛发 3D 渲染 | done | 无新增证据，沿用 12-13 结论 | 品牌方最终视觉签字 |
| T08732 全按钮图标化与点击动画 | done | 无新增证据（无设备录屏） | 按压动效录屏、深浅色/多分辨率矩阵 |
| T07185 迷你播放器全屏过渡 | done | 无新增证据 | 低端机掉帧复测、过渡录屏 |
| T07184 首页到详情共享过渡 | done | 无新增证据 | 同上 |
| T06568 全量 AC 验收（续1） | done | 无新增证据 | NFR-01 掉帧 4.20%/2.22% > 1% |
| T06566 Android Auto 回归 | done | 无新增证据 | 无真实 DHU/车机 |
| T06565 晨间离线包 | done | 无新增证据 | 未等真实 06:30 触发、未压磁盘 <500MB |
| T06384 无障碍与合规守卫 | done | 编译与单测重跑绿（本轮门禁 3/4），无设备侧新增 | 播放/暂停/切集 TalkBack 路径、Scanner 清零（T07169） |
| T06381 全量 AC 验收 | done | 无新增证据 | AC-04 真实小程序/后端 |
| T06380 发布签名与商店材料 | done | **新证据**：20261214-001 复用同一证书发布，签名身份一致性再确认 | 审核视频、商店后台证书登记（T08633）、keystore 备份（T08634）、AAB |
| T06378 Android Auto 支持 | done | 无新增证据 | 无真实车机 |
| T06377 播放增强 | done | 无新增证据 | 听感增益无法量化 |
| T06376 自动下载新节目 | done | 无新增证据 | 未等 24h 真实时间窗 |
| T06375 应用内更新与崩溃收集 | done | **新证据**：20261214-001 发布链路含新版安全网（真实 GET 校验、COS 403 拒绝）；本候选内置隐私正文已更新 | OTA 未切到本候选，011 → 本候选升级未测；脱敏未用敏感样本实测；反馈附件上传未实现（P1） |
| T06373 课程与有声书 | done | 无新增证据 | 章节状态需真实后端 |
| T06370 配对码登录与多端同步 | done | 无新增证据 | 缺真实后端与真实小程序 |
| T08634 keystore 离线备份 | todo | 本机 keystore 可读、指纹一致 | 密码管理器与离线介质需人工 |
| T08633 上传密钥重置 | todo | 无新增证据 | 商店开发者后台权限 |
| T07191 8–12 人可用性测试 | todo | 无新增证据 | 用户、主试、场地、知情同意 |
| T07169 Accessibility Scanner 清零 | todo | 无新增证据 | 可安装 Scanner 的设备 |
| T06385 发布检查单与回滚方案 | todo | **本轮推进**：新增 `release-checklist-261214001.md`；发布链在 PS 5.1 下的两处阻断缺陷已修复；20261214-001 产物级全绿 | 公网隐私页、AAB、本候选回滚包、生产 OTA 真实下载复验、值班签字 |
| T06383 7 天稳定性 | todo | 无新增证据 | 独立测试机与 7×24 时间窗 |
| T06382 性能与功耗 | todo | 无新增证据 | 多厂商真机 + 功耗仪 |

**本轮没有任何任务满足 `verified=true` 的条件**：16 条 `done` 任务的缺口全部落在外部资源（真机、车机、真实后端/小程序、商店后台、品牌签字）或未实现功能（反馈附件上传、Scanner 清零）上；7 条 `todo` 任务的阻塞条件也没有变化。

## 五、Git 与忽略规则

- 本轮变更：`release.ps1`、`verify-apk.ps1`（PS 5.1/pwsh 7 兼容）、新增 `docs/store/android/release-checklist-261214001.md`、新增本报文、更新 `docs/store/android/README.md`。
- `.gitignore` 复核：`__pycache__`、`*.pyc`、`apps/android/release/release/`、`docs/verification/` 已覆盖；本轮产生的临时文件（`%TEMP%\mb-*`、`.gradle` 缓存）均在仓库外，无需新增忽略项。

## 六、MTask 回写状态

| 任务 | 回写动作 |
|---|---|
| T06375 | 「处理结果」追加 `2026-12-15 复核（本轮新增）` 节（新候选内置隐私已更新、`check_ota.py` 真实下载未取 PASS 的边界、脚本修复、剩余缺口），关联提交 `445c57ac` |
| T06380 | 追加同日复核节（20261214-001 同证书取证、GitHub `digest` 一致、检查单新增；AAB/审核视频/证书登记/keystore 备份/公网隐私页仍未闭环），关联 `445c57ac` |
| T06384 | 追加同日复核节（五条编译与单测门禁复跑绿、仪器用例因无设备未跑），关联 `445c57ac` |
| T06385 | 描述更正：原「回滚包缺口已解除」仅对 `261211001` 成立；`261208002`/`261211002` 的 versionCode 低于 `261214001`，需重建 `261214002`。处理结果保留 12-13 与 12-15 两节 |
| 其余 19 条 | 无新增证据，记录不改，结论以本报第四节为准 |

四条任务状态均未改动：T06375/T06380/T06384 维持 `done + verified=false`，T06385 维持 `todo + verified=false`。

## 七、下一步建议

1. **T06385**：补 AAB、上传公网隐私页、在可访问 GitHub 资产的网络重跑 `check_ota.py` 拿 PASS、重建 `261214002` 回滚包，最后走值班签字。
2. **T06375**：OTA 切到 20261214-001 后做 011 → 本候选的覆盖升级实测；补崩溃脱敏的敏感样本用例。
3. **T06384 / T07169**：在可联网设备补三条 TalkBack 人工路径并安装 Scanner 完成五页清零。
4. **T06382 / T06383 / T07191**：需要多厂商真机、独立测试机与真实用户，属采购/排期事项，不由代码侧推进。