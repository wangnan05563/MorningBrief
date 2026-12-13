# MorningBrief Android 发布检查单与回滚方案（候选 `20261211-001` / OTA 011）

- versionName：`1.0.0-20261211-001` / versionCode：`261211001`
- 包名：`com.morningbrief.app`，minSdk 26 / targetSdk 35 / compileSdk 35
- 构建提交：`b542d9ad`；构建时间：2026-12-11 01:53 +08:00
- 复核时间：2026-12-13；复核机：`DESKTOP-G10O4NL`
- APK：`apps/android/release/release/MorningBrief-1.0.0-20261211-001-universal-release.apk`，`10,690,308` B
- APK SHA-256：`93f9a161d72e7b1c893026fe91a60ff53233ded917beea3e507bc2e4d2891813`
- 签名证书 SHA-256：`ef50fb32e66958f5576fbbefed2893157b94a620f1e946e5504b66e36c3e221d`
- 结论：**产物、签名与 OTA 清单主体可核；权限披露、公网隐私页、011 回滚包、商店后台与值班签字未闭环，检查单不全绿，保持 `todo + verified=false`。**

## 一、候选产物核验

| 项 | 结果 | 证据 |
|---|---|---|
| APK 存在与体积 | ✅ `10,690,308` B（约 10.19 MiB，≤ 35 MiB） | `Get-Item` |
| APK SHA-256 | ✅ `93f9a161…1813`，与 `build-info.json`、生产清单一致 | `Get-FileHash` |
| 包名 / versionCode / versionName | ✅ `com.morningbrief.app` / `261211001` / `1.0.0-20261211-001` | `aapt dump badging` |
| 启动 Activity | ✅ `com.morningbrief.app.MainActivity` | `aapt dump badging` |
| debug 标记 | ✅ 无（`NOT_DEBUGGABLE`） | `aapt dump badging` |
| APK 签名 | ✅ v2 有效；证书 DN `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` | `apksigner verify --print-certs` |
| 证书 SHA-256 | ✅ `ef50fb32e66958f5576fbbefed2893157b94a620f1e946e5504b66e36c3e221d` | 同上，与 keystore 记录一致 |
| 16 KB 页对齐 | ✅ `Verification succesful`，退出码 0 | `zipalign -c -P 16 -v 4` |
| AAB 存在性 | ⚠ 仅在 `apps/android/app/build/outputs/bundle/release/app-release.aab`，**未归档到 `release/release/`** | 本机文件 |
| AAB 体积 / SHA-256 | `11,693,196` B / `ef69b6cb126bc033e569e77551abebbc8ce911145912092c43b8deab5a307861` | `Get-FileHash` |
| AAB 签名 | ⚠ `jarsigner -verify` 退出码 0，未逐项核对证书链 | 本机命令 |
| 构建元信息 | ✅ `build-info.json` 记录 `gitSha=b542d9ad`、`signed=true` | 本机文件 |

## 二、权限与隐私

`aapt dump permissions` 实测 011 共 **9 项**（含系统自动生成项）：

1. `INTERNET`
2. `ACCESS_NETWORK_STATE`
3. `FOREGROUND_SERVICE`
4. `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
5. `POST_NOTIFICATIONS`
6. `WAKE_LOCK`
7. `REQUEST_INSTALL_PACKAGES`（011 新增，应用内更新拉起系统安装器）
8. `RECEIVE_BOOT_COMPLETED`（`androidx.work` 合并清单引入）
9. `com.morningbrief.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（系统生成）

| 项 | 结果 | 说明 |
|---|---|---|
| Manifest 声明 | ✅ | `apps/android/app/src/main/AndroidManifest.xml` 已声明 `REQUEST_INSTALL_PACKAGES` |
| `data-safety.md` 权限表 | ✅ 已在仓库补齐 | 权限数由 8 改为 9，新增安装权限用途与可拒绝说明 |
| `docs/legal/android-privacy.md` / 内置 `privacy_policy.md` | ✅ 已在仓库补齐 | 新增 `REQUEST_INSTALL_PACKAGES`、`RECEIVE_BOOT_COMPLETED` 两条说明 |
| 011 APK 内置隐私正文 | ❌ **仍是旧版** | 从 APK 提取 `assets/legal/privacy_policy.md`，SHA-256 `44f378f7…a352`，不含 `REQUEST_INSTALL_PACKAGES`；本次仓库修改只对下一候选生效 |
| 公网隐私页 | ❌ **仍是旧版** | `https://…/legal/android-privacy.html` 返回 200、`5,584` B、SHA-256 `42eaae4b…ad13`，不含安装权限；本地新 HTML 为 `5,839` B、`445138b1…75fa`，尚未上传（本机无 COS 凭据） |
| 公网正文与内置正文一致性 | ⚠ 存在差异 | 公网版删除条款仍写服务端 `DELETE /api/v1/account/data`，内置版明确「只处理本机数据，不调用服务端接口」；需法务确认后统一 |
| 隐私 URL / 用户协议 / SDK 清单 | ⚠ 部分 | 正文与权限说明齐全；公网页需重新上传，商店后台登记未做 |

## 三、OTA 清单与下载链路

生产清单 `https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/android/latest.json` 实测：

- `versionCode=261211001`、`versionName=1.0.0-20261211-001`、`minVersionCode=261210006`、`rolloutPercent=100`
- `url=https://github.com/wangnan05563/MorningBrief/releases/download/v1.0.0-20261211-001/MorningBrief-1.0.0-20261211-001-universal-release.apk`
- `sha256=93f9a161…1813`，与本地 APK 一致

| 项 | 结果 | 说明 |
|---|---|---|
| 清单字段 / 版本 / 最低支持版本 | ✅ | 与 011 产物一致 |
| APK 真实 GET + SHA-256 | ⚠ 本次复跑失败 | `check_ota.py` 2026-12-13 早先 `PASS`；本次在 GitHub APK GET 处 `RemoteDisconnected/Connection reset`，未拿到完整响应，属网络侧失败，未发现哈希不一致 |
| 仓库内草稿清单 | ⚠ 与生产不一致 | `apps/android/release/release/latest.json` 的 URL 指向 COS `android/v1.0.0-20261211-001/…`，生产实际指向 GitHub；发布时应以生产清单为准并清理草稿 |
| Release Notes / SHA-256 | ✅ | `release-notes.md` 与生产清单一致 |

## 四、回滚方案

### 4.1 触发条件

满足任一条件即停止放量并回滚：核心链路 Blocker/Critical；更新阻断页误伤；线上包签名/包名/版本与登记不一致；灰度反馈集中出现数据丢失或同步失败。

### 4.2 回滚步骤

1. 冻结分发：`latest.json` 保持上一稳定版本，停止 011 放量。
2. 回滚包必须是**同一证书**签名、`versionCode ≥ 261211001` 的构建；低于 011 的包只能 `adb install -r -d` 侧载，不能作为正常升级回滚。
3. 侧载验证：`adb install -r -d <rollback.apk>`，确认 `versionCode`、首屏、播放与队列恢复。
4. 商店轨道不能同 versionCode 降级，只能提交更高 versionCode 热修或在后台暂停放量。
5. 记录设备、版本、安装结果与首屏截图后恢复发布节奏。

### 4.3 当前回滚能力

| 项 | 结果 | 说明 |
|---|---|---|
| 011 专用回滚包 | ❌ **未找到** | T06385 描述中的 `E:\morningbrief-rollback\MorningBrief-Android-v1.0.20261208.002-rollback.apk/.aab` 在 G10 上不存在；`E:\morningbrief-rollback` 目录缺失 |
| 旧回滚基线 261208002 | ⚠ 不能直接用于 011 | versionCode `261208002` < `261211001`；只能 `-d` 侧载，不能作为正常升级回滚 |
| 回滚包重建能力 | ⚠ 具备但未执行 | keystore 在 `D:\tools\keys\morningbrief-release.jks`；需从稳定提交重建 `261211002+` 并用同证书签名 |
| 回滚演练 | ⚠ 仅函数级 | T06358 已实测 `Invoke-Rollback` / `FailRelease` 的 Release/Tag/COS 清理；未针对 011 回滚包做安装/启动演练 |
| 商店后台回滚 | ❌ 未执行 | 无商店开发者后台账号 |

## 五、发布检查单

| # | 检查项 | 状态 | 说明 |
|---|---|---|---|
| 1 | 版本号/产物名一致，versionCode 大于上一候选 | ✅ | `261211001` > `261210006` > `261208001` |
| 2 | `aapt` / `apksigner` / `zipalign` 通过 | ✅ | 2026-12-13 复验 |
| 3 | 签名包，非 unsigned，无 debug 标记 | ✅ | 新 keystore；`NOT_DEBUGGABLE` |
| 4 | 包名 / minSdk / targetSdk | ✅ | `com.morningbrief.app` / 26 / 35 |
| 5 | `usesCleartextTraffic=false`，无开发域名/测试密钥 | ⚠ | 未做全量二进制 secret 扫描 |
| 6 | 隐私政策 / 用户协议 / 权限说明 / SDK 清单 | ❌ | 011 内置正文与公网页均缺 `REQUEST_INSTALL_PACKAGES`；公网页待上传 |
| 7 | AI 提示、来源、版权文案可见 | ✅ | 沿用 T06381 验收 |
| 8 | P0 验收表全绿 | ❌ | AC-04（真实后端同步）仍未闭环 |
| 9 | 代表机型安装/播放/下载 | ⚠ 部分 | 模拟器与 Samsung SM-G9980 有记录；多厂商真机缺 |
| 10 | 后台播放 1 小时 / 锁屏 / 蓝牙 / 通知 | ❌ | 未执行 |
| 11 | 弱网 / 断网 / 离线播放 / 下载断点 | ⚠ 部分 | 模拟器用例通过；真机弱网未测 |
| 12 | 配对码绑定 / 解绑 / 过期 / 重复使用 | ✅ | T06381 AC-12 通过（模拟器） |
| 13 | 应用内更新从旧版本覆盖安装 | ⚠ 部分 | 006 → 011 已实测；011 → 下一版本未测 |
| 14 | Release Notes / SHA-256 / `latest.json` | ⚠ | 生产清单正确；仓库草稿清单 URL 不一致 |
| 15 | 回滚方案与值班人确认 | ❌ | 011 回滚包缺失；值班人未签字 |

**门槛判定：未全绿。** 自动项（版本、签名、对齐、体积、生产清单主体）通过；权限披露、公网隐私页、011 回滚包、商店后台、多厂商真机、后台播放与值班签字仍阻断。

## 六、结论与下一步

1. **011 可继续灰度，但不能作为“检查单全绿”的发布候选**：权限披露与公网隐私页仍停留在 010/旧版，011 新增的安装权限未对用户披露。
2. **下一候选至少要做三件事**：把本次隐私/权限正文重新打进 APK（建议 versionCode `261211002`）；上传新 HTML 到 COS `legal/android-privacy.html` 并复核 200/字节/哈希；统一公网与内置版的删除条款口径。
3. **回滚包需要重建**：从稳定提交构建 `261211002+`，同证书签名，完成 `adb install -r -d` 与首屏验证；旧 `261208002` 不能作为 011 的正常回滚包。
4. **人工门禁不变**：商店后台证书登记/上传密钥重置（T08633）、keystore 离线备份（T08634）、多厂商真机与后台播放、值班人签字（T06385）。

## 七、证据索引

- APK：`apps/android/release/release/MorningBrief-1.0.0-20261211-001-universal-release.apk`
- AAB：`apps/android/app/build/outputs/bundle/release/app-release.aab`（未归档 release）
- 构建元信息：`apps/android/release/release/build-info.json`
- 生产清单：`https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/android/latest.json`
- 本地隐私页：`docs/legal/android-privacy.html`（SHA-256 `445138b1…75fa`）
- 旧检查单：`release-checklist-261208001.md`
