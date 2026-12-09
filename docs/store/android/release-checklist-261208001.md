# MorningBrief Android 发布检查单与回滚方案（候选 `20261208-001`，换签名重建）

- versionName：`1.0.0-20261208-001` / versionCode：`261208001`
- 包名：`com.morningbrief.app`，minSdk 26 / targetSdk 35 / compileSdk 35
- 构建命令：`scripts/build-android-release.ps1 -Version 1.0.20261208.001 -JavaHome <JDK17> -SkipLintVital`
- 构建时间：2026-12-08 15:25 +08:00；复核时间：2026-12-08
- 签名身份：**已更换**（新 keystore，SHA-256 `EF:50:FB:…:1D`），记录见 `signing-identity-change-20261208.md`
- 结论：**产物自动项全通过；签名材料缺失阻断已解除；同证书回滚基线包已产出并在模拟器覆盖安装通过（T08632）；人工门禁（商店后台/真实更新源/多厂商真机/值班签字）仍未全绿。**

## 一、候选产物核验

| 项 | 结果 | 证据 |
|---|---|---|
| 签名 APK | `release/MorningBrief-Android-v1.0.20261208.001.apk`，3,840,107 B（3.66 MiB） | 本机文件 |
| 签名 AAB | `release/MorningBrief-Android-v1.0.20261208.001.aab`，8,056,012 B（7.68 MiB） | 本机文件 |
| APK SHA-256 | `384733801836d75444d9f3dde4b7b2098d53e9447d9243f31f633771492658d2` | `Get-FileHash` |
| AAB SHA-256 | `852a8629e6480f8cdf1d55946eb080b2c974a4122d9188db12bc28cc6c77d463` | `Get-FileHash` |
| 包名 / versionCode / versionName | `com.morningbrief.app` / `261208001` / `1.0.0-20261208-001` | `aapt dump badging` |
| 签名 | 有效；APK Signature Scheme v2（v1/v3/v4 未启用） | `apksigner verify --print-certs` |
| 证书 DN | `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` | 同上 |
| 证书 SHA-256 | `EF:50:FB:32:E6:69:58:F5:57:6F:BB:EF:ED:28:93:15:7B:94:A6:20:F1:E9:46:E5:50:4B:66:E3:6C:3E:22:1D` | 同上，与 keystore 一致 |
| 证书 SHA-1 | `5D:CE:B0:A3:14:BC:14:71:BB:76:95:29:19:9B:8C:A5:6C:DB:5A:81` | 同上 |
| debug 标记 | 无 | badging |
| 16 KB 页对齐 | 通过（`Verification succesful`，退出码 0） | `zipalign -c -P 16 -v 4` |
| 体积上限 ≤ 35 MiB | 通过（3.66 MiB） | 文件大小 |
| AAB 签名 | `signReleaseBundle` 成功，与 APK 同证书（`build.ps1` 回读校验） | 构建日志 |
| 真机安装 | 通过，但需先卸载旧签名包：`adb uninstall com.morningbrief.app` → `Success`，再 `adb install` → `Success`（Samsung SM-G9980 / Android 15） | 2026-12-08 15:31 实测 |
| 真机启动 | 通过：`am start -W` → `Status: ok / COLD / TotalTime: 1085ms`，进入首启隐私页 | `docs/verification/T08609/release-261208001-home.png` |

## 二、权限与隐私

`aapt dump permissions` 实测仍为 8 项，与 `261204002` 一致：`INTERNET`、`ACCESS_NETWORK_STATE`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_MEDIA_PLAYBACK`、`POST_NOTIFICATIONS`、`WAKE_LOCK`、`RECEIVE_BOOT_COMPLETED`（由 `androidx.work` 合并清单引入）、`com.morningbrief.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（系统自动生成）。披露口径见 `data-safety.md` 第三节。

| 项 | 结果 | 说明 |
|---|---|---|
| 隐私政策正文 / 用户协议 | ✅ | `docs/legal/android-privacy.md`、`android-terms.md`，APK 内置 `assets/legal/*` |
| 公网隐私 URL | ❌ 阻塞 | 需公网 HTTPS 托管并登记，本机无托管权限 |
| 数据安全表 | ✅ | `data-safety.md` 含 8 项权限与用途 |
| 商店后台登记 | ❌ 阻塞 | 无开发者后台账号；换签名后还需上传密钥重置 |

## 三、发布检查单

| # | 检查项 | 状态 | 说明 |
|---|---|---|---|
| 1 | 版本号/产物名一致，versionCode 大于上一候选 | ✅ | `261208001` > `261204002` > `261126001` |
| 2 | `aapt` / `apksigner` / `zipalign` 通过 | ✅ | 2026-12-08 复验，见第一节 |
| 3 | 签名包，非 unsigned，无 debug 标记 | ✅ | 新 keystore，证书与 `261204002` **不同**（预期内） |
| 4 | 包名 / minSdk / targetSdk | ✅ | `com.morningbrief.app` / 26 / 35 |
| 5 | `usesCleartextTraffic=false`，无开发域名/测试密钥 | ✅ | Manifest 未变更；未做全量二进制 secret 扫描 |
| 6 | 隐私政策 / 用户协议 / 权限说明 / SDK 清单 | ⚠ | 正文与权限说明齐全；公网隐私 URL 未托管 |
| 7 | AI 提示、来源、版权文案可见 | ✅ | 沿用 T06381 验收 |
| 8 | P0 验收表全绿 | ❌ 阻塞 | AC-04（真实后端同步）、AC-06（真实更新源）未闭环 |
| 9 | 代表机型安装/播放/下载 | ⚠ 部分 | 仅 Samsung SM-G9980；换签名后首次安装为全新安装，覆盖升级路径需另测 |
| 10 | 后台播放 1 小时 / 锁屏 / 蓝牙 / 通知 | ❌ 阻塞 | 未执行 |
| 11 | 弱网 / 断网 / 离线播放 / 下载断点 | ⚠ 部分 | 模拟器用例通过；真机弱网未测 |
| 12 | 配对码绑定 / 解绑 / 过期 / 重复使用 | ✅ | T06381 AC-12 通过（模拟器） |
| 13 | 应用内更新从旧版本覆盖安装 | ❌ 阻塞 | 换签名后旧包无法覆盖升级；需真实更新源 + 同证书旧包 |
| 14 | Release Notes / SHA-256 / `latest.json` | ⚠ | 本文件记录新哈希；`latest.json` 未生成 |
| 15 | 回滚方案与值班人确认 | ⚠ 部分 | 同证书回滚基线包已产出并模拟器覆盖安装通过（T08632）；值班人签字仍缺 |

**门槛判定：未全绿。** 换签名解除了"无法构建"的阻断，但 6/8/9/10/13/15 仍不能在本机补齐。

## 四、回滚方案

### 4.1 触发条件（沿用）

满足任一条件即停止放量并回滚：核心链路 Blocker/Critical；更新阻断页误伤；线上包签名/包名/版本与登记不一致；灰度反馈集中出现数据丢失或同步失败。

### 4.2 回滚步骤

1. 冻结分发：`latest.json` 保持上一稳定版本，停止新包放量。
2. 回滚包必须是**同一新证书**签名、versionCode ≥ 当前候选的构建（换签名后不能用旧证书包回滚）。
3. 侧载：`adb install -r MorningBrief-Android-v<回滚版本>.apk`；若版本号更低需 `-d`，且只影响测试机。
4. 商店轨道不能同 versionCode 降级，只能提交更高 versionCode 热修或在后台暂停放量。
5. 记录设备、版本、安装结果与首屏截图后恢复发布节奏。

### 4.3 当前回滚能力

| 项 | 结果 | 说明 |
|---|---|---|
| 回滚 APK / AAB 存在性 | ✅ 已产出 | `E:\morningbrief-rollback\MorningBrief-Android-v1.0.20261208.002-rollback.apk/.aab`（基线 `6c6fd7d`，T08632） |
| 回滚包版本 | ✅ versionCode 更高 | `1.0.0-20261208-002` / versionCode `261208002` ≥ 候选 `261208001` |
| 回滚包签名 | ✅ 同新证书 | `apksigner verify` 证书 SHA-256 `EF:50:FB:…:22:1D`，与候选一致；`zipalign -c -P 16 -v 4` 通过 |
| 回滚 APK SHA-256 | ✅ | `a4d8621d2e45f1e2c5d986ed97920a6d31d86db5b2d4233d0b5ad47b29843e88` |
| 回滚 AAB SHA-256 | ✅ | `1e3922a885e6a35e826ab88f885435cb9f591f2b5ca86f34889d807b6c4375b9` |
| 回滚包安装启动 | ✅ 模拟器实测 | `adb install -r -d` → `Success`；`dumpsys` versionCode `261208002`；`MainActivity` 前台 resumed，无 crash 日志（emulator-5554 / API 34） |
| 回滚包重建能力 | ✅ 已具备 | 新 keystore 可用，Gradle 直调 `assembleRelease/bundleRelease`（本机 `registry.bin` 缓存损坏已清理修复） |
| 商店后台回滚 | ❌ 未执行 | 无商店开发者后台账号 |

## 五、工具链问题

`lintVitalAnalyzeRelease` 在多个模块崩溃：`IncompatibleClassChangeError: KaCallableMemberCall`（`androidx.lifecycle.lint.NonNullableMutableLiveDataDetector`，lint 31.x 与 Kotlin 2.0 分析 API 不兼容）。本轮按 `-SkipLintVital` 绕过并成功出包，**lint 门禁未执行**，需在 CI 或修复 lint/lifecycle 版本组合后补齐；`build.ps1` 已加该开关并在日志中提示。

## 六、本轮结论

1. 换签名后 APK/AAB 均已重建并通过签名、16 KB 对齐、体积、清单、权限、真机安装与启动核验。
2. "签名材料缺失"阻断解除；新 keystore 位于 `D:\tools\keys\`（2026-12-08 由 `E:\Android\keys` 迁入），**必须离线备份**（仓库外，丢失即永久无法覆盖升级）。
3. 新签名与旧包不兼容：旧安装包需卸载后重装；商店需走上传密钥重置。
4. 同证书回滚基线包已由 T08632 产出（`E:\morningbrief-rollback\MorningBrief-Android-v1.0.20261208.002-rollback.apk/.aab`，versionCode `261208002`，基线 `6c6fd7d`，新证书签名，模拟器覆盖安装通过）；人工门禁（公网隐私 URL、商店后台、真实更新源、多厂商真机、后台播放、值班签字）不变。
5. lint 门禁因工具链崩溃未执行，已在第五节登记。

## 七、证据索引

- 真机首启截图：`docs/verification/T08609/release-261208001-home.png`（`docs/verification/` 不入库）
- 产物：`release/MorningBrief-Android-v1.0.20261208.001.apk`、`.aab`、`.sha256`
- 构建元信息：`apps/android/release/release/build-info.json`
- 签名身份变更：`signing-identity-change-20261208.md`
- 上一候选检查单：`release-checklist-261204002.md`（已被本文件取代）
