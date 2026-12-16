# MorningBrief Android 发布检查单与回滚方案（候选 `20261214-001`）

- versionName：`1.0.0-20261214-001` / versionCode：`261214001`
- 包名：`com.morningbrief.app`，minSdk 26 / targetSdk 35 / compileSdk 35
- 构建提交：`49777a91`；构建时间：2026-12-14 10:53 +08:00
- 复核时间：2026-12-15；补验时间：2026-12-17（AAB、OTA 真实下载、回滚包）；复核机：`DESKTOP-G10O4NL` / `DESKTOP-N204S3J`
- APK：`apps/android/release/release/MorningBrief-1.0.0-20261214-001-universal-release.apk`，`11,195,384` B（10.68 MiB）
- APK SHA-256：`783ab15d0126e1d47c0348abe2813e3efebe1fb5b02f2138f7953eabce8de733`
- 签名证书 SHA-256：`ef50fb32e66958f5576fbbefed2893157b94a620f1e946e5504b66e36c3e221d`（与 011 同一身份）
- 分发状态：GitHub Release `v1.0.0-20261214-001` 已发布；**生产 OTA 清单仍指向 011**，本候选尚未进入自动更新链路。
- 结论：**产物、签名、对齐、权限披露、GitHub 分发、OTA 真实下载校验、AAB 归档、本候选专用回滚包（261214002）均通过；公网隐私页、多厂商真机与值班签字未闭环，检查单不全绿，保持 `todo + verified=false`。**

## 一、候选产物核验

| 项 | 结果 | 证据 |
|---|---|---|
| APK 存在与体积 | ✅ `11,195,384` B（10.68 MiB，≤ 35 MiB） | `verify-apk.ps1` 输出 `size=10.68 MiB` |
| APK SHA-256 | ✅ `783ab15d…e733`，与 `.sha256`、`build-info.json`、GitHub 资产摘要一致 | `Get-FileHash`；`gh api` 资产 `digest` |
| 包名 / versionCode / versionName | ✅ `com.morningbrief.app` / `261214001` / `1.0.0-20261214-001` | `aapt dump badging` |
| 启动 Activity | ✅ `com.morningbrief.app.MainActivity` | `aapt dump badging` |
| minSdk / targetSdk | ✅ 26 / 35 | `aapt dump badging`；`verify-apk.ps1` 内置断言 |
| debug 标记 | ✅ 无（`application-debuggable` 未出现） | `aapt dump badging` |
| APK 签名 | ✅ v2 有效；DN `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` | `apksigner verify --print-certs` |
| 证书 SHA-256 | ✅ `ef50fb32…e221d`，与 011、keystore 记录一致 | 同上 |
| 16 KB 页对齐 | ✅ `Verification succesful`，退出码 0 | `zipalign -c -P 16 -v 4` |
| 构建元信息 | ✅ `build-info.json`：`gitSha=49777a91`、`signed=true`、`patch=20261214-001` | 本机文件 |
| AAB 归档 | ✅ **2026-12-17 补产**：`release/release/MorningBrief-1.0.0-20261214-001-universal-release.aab`，`12,196,299` B，SHA-256 `55f775a4…c30ea`；`jarsigner -verify` 退出码 0；证书 SHA-256 `ef50fb32…e221d` 同候选；基线提交 `49777a91`（LF 工作树），内置 `privacy_policy.md` 4,149 B / `9690198b1990` 与已发布 APK 一致 | 明细见第九节 |

## 二、权限与隐私

`aapt dump permissions` 实测 **9 项**（8 项系统权限 + 1 项应用自定义权限）：

1. `INTERNET`
2. `ACCESS_NETWORK_STATE`
3. `FOREGROUND_SERVICE`
4. `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
5. `POST_NOTIFICATIONS`
6. `WAKE_LOCK`
7. `REQUEST_INSTALL_PACKAGES`（应用内更新）
8. `RECEIVE_BOOT_COMPLETED`（`androidx.work` 合并清单引入）
9. `com.morningbrief.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（系统生成）

| 项 | 结果 | 说明 |
|---|---|---|
| Manifest 声明 | ✅ | `REQUEST_INSTALL_PACKAGES` 已在主清单声明 |
| 内置隐私正文 | ✅ **已修正**（相对 011 的关键改进） | 从 APK 提取 `assets/legal/privacy_policy.md`：`4,149` B、SHA-256 前缀 `9690198b1990`；正文含 `REQUEST_INSTALL_PACKAGES` 与 `RECEIVE_BOOT_COMPLETED` |
| 内置用户协议 | ✅ | `assets/legal/terms.md`，`1,656` B、SHA-256 前缀 `d70374bf8a4e`，含生效日期 |
| `data-safety.md` 权限表 | ✅ | 与 9 项权限一致 |
| 公网隐私页 | ❌ **仍旧版** | `https://…/legal/android-privacy.html` 返回 200、`5,584` B、SHA-256 `42eaae4b…ad13`，不含安装权限；本地新版 `5,839` B、`445138b1…75fa` 未上传（本机无 COS 写权限，签名鉴权实测 403） |
| 公网与内置正文一致性 | ⚠ | 公网版删除条款仍写服务端接口；内置版为纯本机口径，需法务统一 |

## 三、20261214-001 的改动范围

- 发布安全网：`check_ota.py` 增加真实 GET + SHA 校验、下载上限与重试；`release.ps1` 新增 `-SkipOtaVerify`、COS 默认域名 403 拒绝、发布后真实 GET 校验。
- 构建：`build.ps1` 在 `Release` 且未显式给 patch 时拒绝发布，禁止 `yyMMdd999` 跳号。
- 无障碍：底部 Tab 恢复 `Role.Tab` 语义、补 `selectableGroup()`、图标替身去语义化。
- 兼容性：三个 PowerShell 脚本统一 UTF-8 BOM；本轮补齐 `release.ps1` / `verify-apk.ps1` 在 Windows PowerShell 5.1 下的原生命令 stderr 兼容。

## 四、OTA 清单与下载链路

| 项 | 结果 | 说明 |
|---|---|---|
| GitHub Release | ✅ 已发布 | Tag `v1.0.0-20261214-001`，4 个资产：APK、`.sha256`、`latest.json`、`release-notes.md` |
| 资产完整性 | ✅ APK `11,195,384` B，GitHub 侧 `digest` 与本地 SHA-256 一致 | `gh api releases/tags/…` |
| Release 内 `latest.json` | ✅ `261214001 / min 261210006 / rollout 100`，URL 指向 GitHub | 本地草稿与发布物一致 |
| 生产 OTA 清单 | ⚠ **仍为 011** | `versionCode=261211001`；本候选未上线自动更新 |
| 候选 APK 真实 GET + SHA-256 | ✅ **2026-12-17 PASS** | `check_ota.py --manifest …/v1.0.0-20261214-001/latest.json --expect-sha256 783ab15d…e733 --json` → `ok=true`、`evidence=download`、`apk_download_bytes=11,195,384`、`apk_actual_sha256=783ab15d…e733`（与清单一致） |
| 生产清单真实 GET + SHA-256 | ✅ **2026-12-17 PASS** | `check_ota.py --json`（生产 COS `latest.json`，指向 011）→ `ok=true`、`10,690,308` B、`93f9a161…1813` 一致 |

> 结论：**不能用「HEAD 200」或「GitHub 侧摘要一致」替代真实下载证据**。2026-12-17 已在可访问 GitHub 资产的网络重跑 `check_ota.py --manifest <release>/latest.json --expect-sha256 783ab15d…e733` 并拿到真实 GET PASS（见第九节）。

## 五、回滚方案

### 5.1 触发条件

满足任一条件即停止分发并回滚：核心链路 Blocker/Critical；更新阻断页误伤；线上包签名/包名/版本与登记不一致；灰度反馈集中出现数据丢失或同步失败。

### 5.2 回滚步骤

1. 冻结分发：`latest.json` 回退到上一稳定版本（当前为 011）。
2. 回滚包必须**同证书**签名且 `versionCode ≥ 261214001`；低于本候选的包只能 `adb install -r -d` 侧载，不能作为正常升级回滚。
3. 侧载验证：确认 `versionCode`、首屏、播放与队列恢复。
4. 商店轨道不能同 versionCode 降级，只能提交更高 versionCode 热修或后台暂停放量。
5. 记录设备、版本、安装结果与首屏截图后恢复发布节奏。

### 5.3 当前回滚能力

| 项 | 结果 | 说明 |
|---|---|---|
| 本候选专用回滚包 | ✅ **2026-12-17 已重建** | `E:\morningbrief-rollback\MorningBrief-Android-v1.0.20261214.002-rollback.apk/.aab`：基线 `49777a91`，versionName `1.0.0-20261214-002`、versionCode `261214002` > `261214001`，同证书（`ef50fb32…e221d`）；APK `11,195,376` B / `3a25c7bc…970f`，AAB `12,196,316` B / `b2ff0553…10a2`；模拟器 `261214001 → 261214002` `adb install -r` 返回 `Success`，`dumpsys` 显示 `261214002`，`MainActivity` 为 `topResumedActivity`，crash buffer 无记录，首屏截图 `E:\morningbrief-rollback\rollback-261214002-home.png` |
| 011 回滚包 | ✅ 可用（对 011 有效） | `E:\morningbrief-rollback\…20261211.002-rollback.apk`，同证书、覆盖安装通过 |
| 发布失败自动回滚 | ✅ 已演练 | `FailRelease` 会删除 Release、远端/本地 Tag 与已上传 COS 对象（2026-12-13 演练 PASS） |
| 商店后台回滚 | ❌ 未执行 | 无商店开发者后台账号 |

## 六、发布检查单

| # | 检查项 | 状态 | 说明 |
|---|---|---|---|
| 1 | 版本号/产物名一致，versionCode 大于上一候选 | ✅ | `261214001` > `261211001` |
| 2 | `aapt` / `apksigner` / `zipalign` 通过 | ✅ | 2026-12-15 复验，`verify-apk.ps1` 退出码 0（PS 5.1 与 pwsh 7 各一次） |
| 3 | 签名包，非 unsigned，无 debug 标记 | ✅ | 同证书；`NOT_DEBUGGABLE` |
| 4 | 包名 / minSdk / targetSdk | ✅ | `com.morningbrief.app` / 26 / 35 |
| 5 | 无开发域名/测试密钥残留 | ⚠ | 未做全量二进制 secret 扫描 |
| 6 | 隐私政策 / 用户协议 / 权限说明 / SDK 清单 | ⚠ | 内置正文已含 9 项权限；公网 HTML 仍旧版 |
| 7 | AI 提示、来源、版权文案可见 | ✅ | 沿用 T06381 验收 |
| 8 | P0 验收表全绿 | ❌ | AC-04（真实后端同步）仍未闭环 |
| 9 | 代表机型安装/播放/下载 | ⚠ | 历史模拟器与 Samsung 记录；本候选未上真机 |
| 10 | 后台播放 1 小时 / 锁屏 / 蓝牙 / 通知 | ❌ | 未执行 |
| 11 | 弱网 / 断网 / 离线播放 / 下载断点 | ⚠ | 历史模拟器用例通过；真机弱网未测 |
| 12 | 配对码绑定 / 解绑 / 过期 / 重复使用 | ✅ | T06381 AC-12 通过（模拟器） |
| 13 | 应用内更新覆盖安装 | ⚠ | 006 → 011 已实测；011 → 本候选未测（OTA 未切） |
| 14 | Release Notes / SHA-256 / `latest.json` | ✅ | GitHub 侧一致；生产清单未切 |
| 15 | 回滚方案与值班人确认 | ⚠ 部分 | `261214002` 回滚包已重建并完成模拟器覆盖安装演练；值班人签字仍缺 |
| 16 | AAB 产物（商店上架） | ✅ | 2026-12-17 补产并归档：`12,196,299` B / `55f775a4…c30ea`，同证书，`jarsigner -verify` 退出码 0 |

**门槛判定：未全绿。** 产物级（版本、签名、对齐、体积、内置隐私披露、AAB）、GitHub 分发与真实下载复验、回滚级（`261214002` 回滚包 + 覆盖安装演练）全通过；仍阻断：生产 OTA 切换、公网隐私页、多厂商真机、商店后台/审核视频与值班签字。

## 七、下一步

1. ~~补 `bundleRelease` 产出 AAB，并归档同名 `.sha256`~~ ✅ 2026-12-17 已完成。
2. 上传新版公网隐私页到 COS `legal/android-privacy.html`，复核 200 / 字节 / 哈希。
3. ~~切生产 OTA 前，先在可访问 GitHub 资产的网络重跑 `check_ota.py` 拿 PASS~~ ✅ 2026-12-17 已完成（生产清单与候选清单双 PASS）。
4. ~~用 `261214002` 基线重建同证书回滚包~~ ✅ 2026-12-17 已完成（模拟器覆盖安装通过；真机覆盖安装演练待补）。
5. 切生产 OTA 至 `261214001`（或改以 `261214002` 为新候选/回滚口径），值班人签字后再放量。

## 八、证据索引

- APK：`apps/android/release/release/MorningBrief-1.0.0-20261214-001-universal-release.apk`
- AAB：`apps/android/release/release/MorningBrief-1.0.0-20261214-001-universal-release.aab`（SHA-256 `55f775a454cb3acf7fd203558a07d1ab599147232b1bbdc57cb6fb7d52ec30ea`）及同名 `.sha256`
- 回滚包：`E:\morningbrief-rollback\MorningBrief-Android-v1.0.20261214.002-rollback.apk/.aab`；首屏截图 `E:\morningbrief-rollback\rollback-261214002-home.png`
- 校验输出：`verify-apk.ps1 -Apk <APK> -ExpectedVersionName 1.0.0-20261214-001 -ExpectedVersionCode 261214001 -ExpectedPackageName com.morningbrief.app`
- 构建元信息：`apps/android/release/release/build-info.json`
- GitHub Release：`https://github.com/wangnan05563/MorningBrief/releases/tag/v1.0.0-20261214-001`
- 生产清单：`https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/android/latest.json`
- 上一候选检查单：`release-checklist-261211001.md`

## 九、2026-12-17 补验记录（T06385）

| 项 | 命令 / 方法 | 结果 |
|---|---|---|
| 生产清单真实下载 | `python apps/android/scripts/android/check_ota.py --json` | `ok=true`，`apk_download_bytes=10,690,308`，`apk_actual_sha256=93f9a161…1813` 与清单一致，`evidence=download` |
| 候选清单真实下载 | `python …/check_ota.py --manifest https://github.com/wangnan05563/MorningBrief/releases/download/v1.0.0-20261214-001/latest.json --expect-sha256 783ab15d…e733 --json` | `ok=true`，`apk_download_bytes=11,195,384`，`apk_actual_sha256=783ab15d…e733`，`evidence=download` |
| AAB 补产 | 工作树 `49777a91`（`core.autocrlf=false`，LF）执行 `build.ps1 -Release -Bundle -VersionPatch 20261214-001 -Online -SkipTests -KeystoreFile D:\tools\keys\morningbrief-release.jks …` | `BUILD SUCCESSFUL in 1m 15s`；`bundleRelease` 产出 `app-release.aab`，归档为 `MorningBrief-1.0.0-20261214-001-universal-release.aab`，`12,196,299` B，SHA-256 `55f775a4…c30ea`；`jarsigner -verify` 退出码 0；证书 SHA-256 `ef50fb32…e221d`；内置 `privacy_policy.md` 4,149 B / `9690198b1990` 与候选 APK 一致（首次在 CRLF 工作树构建出 4,210 B / `b2c95edb`，改为 `core.autocrlf=false` 重检出后重建） |
| 回滚包重建 | 同工作树 `build.ps1 -Release -Bundle -VersionPatch 20261214-002 -Online -SkipTests …` | `BUILD SUCCESSFUL in 6m 12s`；APK `MorningBrief-1.0.0-20261214-002-universal-release.apk` `11,195,376` B / `3a25c7bc…970f`；AAB `12,196,316` B / `b2ff0553…10a2`；均同证书（`apksigner` / `keytool` 证书 SHA-256 `ef50fb32…e221d`，DN `CN=MorningBrief, O=MorningBrief`） |
| 回滚包覆盖安装（模拟器） | AVD `mb_clean_34`：`adb install -r` 候选 `261214001` → `Success`；`adb install -r` 回滚包 `261214002` → `Success`；`am start -W -n com.morningbrief.app/.MainActivity` | `dumpsys package`：`versionCode=261214002` / `versionName=1.0.0-20261214-002`；`Status: ok`、`topResumedActivity=…/.MainActivity`；crash buffer 无记录；截图 `E:\morningbrief-rollback\rollback-261214002-home.png` |
| 签名材料 | `D:\tools\keys\morningbrief-release.jks` + `.properties`（仓库外） | 存在（4,436 B / 167 B），本轮据此完成带签名构建（密码未入库、未落盘到仓库） |
| 网络说明 | 00:20 清理 hosts 中 12-16 临时 `github.com → 140.82.114.3` 残留并刷新 DNS；check_ota 期间临时指向可达 IP，完成后已恢复 hosts | hosts 已恢复，无残留 |

> 说明：候选 APK 在 LF 工作树重建后 SHA-256 为 `1c01655a…225`（与已发布 `783ab15d…e733` 不同，属 zip 时间戳/签名块差异），未覆盖已发布 APK；AAB 仅作为商店上架归档，内容与 `49777a91` 源码一致（内置文案哈希与已发布 APK 相同）。