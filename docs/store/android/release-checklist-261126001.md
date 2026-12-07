# MorningBrief Android 1.0.0 发布检查单与回滚方案

> ⚠ 2026-12-08：本文件对应候选 `261126001`，已被 `release-checklist-261204002.md`（候选 `261204002`）取代，保留作历史对比。当时的回滚包 `E:\morningbrief-rollback-1.0.0-261126001.apk/.aab` 现已不存在。

- 版本：`1.0.0` / `versionCode 261126001`
- 包名：`com.morningbrief.app`
- 编制日期：2026-11-27
- 最近复核：2026-11-29（当前 `main` = `f25720b`，release 包已按最新代码重建）
- 适用产物：`app-release.apk` / `app-release.aab` / 本地回滚 APK / 本地回滚 AAB
- 结论：**产物、签名、16KB 对齐与 Samsung 真机安装/启动已核验；发布门禁未全绿，仍需中端/多厂商真机、播放/下载、1 小时后台、真实更新源、公网隐私 URL、商店后台与值班人确认。**

## 一、版本与签名

| 项 | 结果 | 证据 |
|---|---|---|
| 包名 | `com.morningbrief.app` | `aapt2 dump badging` |
| versionCode | `261126001` | `aapt2 dump badging` / `verify-apk.ps1` |
| versionName | `1.0.0` | 同上 |
| minSdk / targetSdk | `26` / `35` | 同上 |
| 签名 | release keystore，RSA 4096，APK Signature Scheme v2 | `apksigner verify --print-certs`（2026-11-29） |
| 证书 SHA-256 | `D2:CE:0D:C2:65:C2:84:CA:1C:D5:B3:94:C0:5D:CA:60:70:EA:A5:7C:16:C6:B5:51:36:EE:D3:F8:62:E6:B2:71` | `docs/design/android-ui-v2/evidence/t06382-release-signature.txt` |
| 16 KB 页对齐 | 通过 | `docs/design/android-ui-v2/evidence/t06382-release-zipalign.txt` |
| debug 标记 | 未混入 release（`com.morningbrief.app`，非 `.debug`） | `aapt2 dump badging` |

## 二、本次产物

| 产物 | 路径 | 大小 | SHA-256 |
|---|---|---|---|
| 签名 APK（当前发布候选） | `D:\code\otherProjects\MorningBrief\apps\android\app\build\outputs\apk\release\app-release.apk` | 3,393,889 B（3.237 MiB） | `32DFEBAF4FC3C2C1A0BC815D61D3388821DAD74E8FCDBA23EA6B64E22CB38CE1` |
| 签名 AAB（当前发布候选） | `D:\code\otherProjects\MorningBrief\apps\android\app\build\outputs\bundle\release\app-release.aab` | 6,887,897 B（6.569 MiB） | `79506979193F53075B5C51B28058266FF0AF336E0E2330B75A49C1FECB7EEF56` |
| 本地回滚 APK | `E:\morningbrief-rollback-1.0.0-261126001.apk` | 3,211,581 B（3.06 MiB） | `7301BD66B009F14B5B6544DE4221FAF267E822216E85E5C7EAB7CC1E6568E9D5` |
| 本地回滚 AAB | `E:\morningbrief-rollback-1.0.0-261126001.aab` | 6,400,221 B（6.10 MiB） | `14C55D8788CD81B5BF08799D45A8DA7E43206DDED5FAD1684AB4122189120617` |

- 当前 APK/AAB 均由 release keystore 签名，证书与 T06380/T06382 的发布证书一致。
- 当前 APK 已在 Samsung SM-G9980（Android 15）通过 `adb install -r` 覆盖安装并启动；冷启动 P95 195ms（20 次），证据见 `docs/design/android-ui-v2/T06382-PERF-BASELINE.md` 与 `evidence/t06382-*`。
- 回滚产物由 `e6f0cb8`（T06384 改动前的上一发布候选）构建；包名、versionCode、versionName 与证书保持一致。
- 回滚 APK 目前只在 `emulator-5554` 覆盖安装并成功冷启动；尚未在 Samsung 真机复验。证据：`E:\t06385-rollback-home.png`、`E:\t06385-final-release-home.png`。

## 三、权限与隐私

`aapt2 dump badging` 的权限：

- `INTERNET`
- `ACCESS_NETWORK_STATE`
- `FOREGROUND_SERVICE`
- `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
- `POST_NOTIFICATIONS`
- `WAKE_LOCK`
- `com.morningbrief.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（系统自动生成）

未声明定位、相机、麦克风、通讯录、`READ_PHONE_STATE`、`QUERY_ALL_PACKAGES` 或广泛存储权限。

| 项 | 结果 | 证据 |
|---|---|---|
| 隐私政策正文 | ✅ | `docs/legal/android-privacy.md`；APK 内 `assets/legal/privacy_policy.md`（3,840 B） |
| 用户协议 | ✅ | `docs/legal/android-terms.md`；APK 内 `assets/legal/terms.md`（1,656 B） |
| 明文流量 | ✅ | `AndroidManifest.xml`：`android:usesCleartextTraffic="false"` |
| SDK/数据安全表 | ✅ 草稿 | `docs/store/android/data-safety.md` |
| 公网隐私 URL | ❌ 阻塞 | 需 HTTPS 托管并登记商店，见 `privacy-hosting.md`；本机无公网托管权限 |
| 商店签名指纹/后台登记 | ❌ 阻塞 | 无开发者后台账号；字段见 `registration-template.md` |
| 应用内更新下载源 | ❌ 阻塞 | T06381 AC-06 未闭环；缺真实可下载更新源，无法验证“低版本阻断→下载→安装” |

## 四、发布检查单

| # | 检查项 | 状态 | 说明 |
|---|---|---|---|
| 1 | 版本号/tag/产物名一致，versionCode 大于线上 | ⚠ 待发布 | 当前 `261126001`；尚无线上版本与 Release tag，不能声称“大于线上” |
| 2 | `aapt dump badging` / `apksigner verify` 通过 | ✅ | 2026-11-29 复验通过；`verify-apk.ps1` 输出 `size=3.24 MiB align=16KB signature=verified` |
| 3 | APK 为签名包，非 unsigned，无 debug 标记 | ✅ | release keystore；包名无 `.debug` |
| 4 | 包名/minSdk/targetSdk | ✅ | `com.morningbrief.app` / 26 / 35 |
| 5 | `usesCleartextTraffic=false`，无开发域名/测试密钥 | ✅ | Manifest + G11 守卫；APK 未发现 `.jks/.keystore/.pem/.p12` 条目（未做全量二进制 secret 扫描） |
| 6 | 隐私政策/用户协议/SDK 清单/权限说明 | ⚠ | 正文与权限说明齐全；公网隐私 URL 未托管 |
| 7 | AI 提示、来源、版权文案可见 | ✅ | 节目详情/文稿/播放器已接入（T06381 验收截图） |
| 8 | P0 验收表全绿，6 条 UI 主链路通过 | ❌ 阻塞 | T06381 8 个 P0 中 6 通过；AC-04（真实小程序/后端同步）与 AC-06（真实更新源）未闭环 |
| 9 | 代表机型安装/播放/下载 | ⚠ 部分 | Samsung SM-G9980（Android 15）已安装并启动，启动 P95 195ms；播放/下载未测（release 无节目内容），且缺 Android 8/12 与华为/小米/OPPO/vivo 代表机 |
| 10 | 后台播放 1 小时/锁屏/蓝牙/通知 | ❌ 阻塞 | 真机已就绪，但 1 小时后台播放、锁屏、蓝牙、通知仍未执行；模拟器 30 分钟段不能替代 |
| 11 | 弱网/断网/离线播放/下载断点 | ✅ 部分 | 模拟器弱网/离线用例通过；真机弱网未测 |
| 12 | 配对码绑定/解绑/过期/重复使用 | ✅ | T06381 AC-12 通过（模拟器） |
| 13 | 应用内更新从旧版本覆盖安装 | ❌ 阻塞 | 缺真实更新源，不能验证下载/安装链路 |
| 14 | Release Notes/SHA-256/latest.json | ⚠ | 本文件已记录最新 SHA-256；`latest.json` 尚未生成（未执行正式发布） |
| 15 | 回滚方案与值班人确认 | ⚠ 待确认 | 本地 APK/AAB 已构建；回滚包仅在模拟器复验，值班人签字未完成 |

**门槛判定：未全绿。** 第 1、6、8、9、10、13、14、15 项仍需发布负责人/值班人处理；第 8/9/10/13 项不能在当前环境用模拟器或单台 Samsung 补齐。

## 五、回滚方案

### 5.1 回滚触发条件

满足任一条件即停止放量并回滚：

- 冷启动崩溃率或 ANR 率超过发布门槛；
- 播放/下载核心链路出现 Blocker/Critical；
- 更新阻断页误伤正常用户，或无法下载安装；
- 线上包签名/包名/版本与登记不一致；
- 灰度用户反馈集中出现数据丢失、登录或同步失败。

### 5.2 本地/侧载回滚步骤

1. 冻结分发：将 `latest.json` 的 `min_version_code`/下载地址保持在上一个稳定版本，停止新包放量。
2. 使用同包名、同证书的 `E:\morningbrief-rollback-1.0.0-261126001.apk` 覆盖安装：
   `adb install -r E:\morningbrief-rollback-1.0.0-261126001.apk`
3. 冷启动检查首页、播放器、下载中心与队列恢复；保留用户数据，不执行清数据。
4. 若侧载不可用，使用 `E:\morningbrief-rollback-1.0.0-261126001.aab` 走商店内部测试轨道/企业分发；商店正式轨道不能用同 versionCode 降级，必须提交更高 versionCode 的热修包或在后台暂停放量。
5. 回滚后记录设备、版本、安装结果与首屏截图；确认稳定后再恢复原发布节奏。

### 5.3 已验证与未验证

| 项 | 结果 | 证据 |
|---|---|---|
| 当前发布候选 Samsung 真机安装/启动 | ✅ | `adb install -r` 成功，`lastUpdateTime=2026-11-29 18:59:32`；冷启动 20 次 P95 195ms |
| 回滚 APK 同包名/同证书/同 versionCode | ✅ | `E:\t06385-rollback-verify.txt` |
| 回滚 APK 覆盖安装 | ✅ | `adb install -r` 返回 `Success`（模拟器） |
| 回滚 APK 冷启动 | ✅ | `Status: ok / COLD / TotalTime: 3154ms`（模拟器），`E:\t06385-rollback-home.png` |
| 恢复当前发布候选 APK | ✅ | `adb install -r` 返回 `Success`，冷启动 `3113ms`（模拟器），`E:\t06385-final-release-home.png` |
| 商店后台回滚 | ❌ 未执行 | 无商店开发者后台账号；需值班人按商店流程操作 |
| 值班人确认 | ❌ 待签字 | 需发布负责人/值班人确认触发条件、联系人、回滚时限 |

### 5.4 值班确认

- 发布值班人：________________
- 回滚决策人：________________
- 确认时间：________________
- 确认结论：☐ 同意按本方案回滚  ☐ 需修改（附注）

## 六、证据索引

- 当前 APK 校验：`docs/design/android-ui-v2/evidence/t06382-release-verify.txt`、`t06382-release-zipalign.txt`、`t06382-release-signature.txt`、`t06382-release-badging.txt`
- 启动基线：`docs/design/android-ui-v2/T06382-PERF-BASELINE.md`、`evidence/t06382-coldstarts.csv`、`t06382-warmstarts.csv`、`t06382-hotstarts.csv`、`t06382-startup-summary.json`
- 真机安装/首页：`docs/design/android-ui-v2/evidence/t06382-device-env.json`、`t06385-samsung-release-home.png`
- 构建日志：`E:\t06382-build-20261129.log`（`:app:assembleRelease :app:bundleRelease`）
- AAB 构建：`E:\t06385-aab-build.log`（旧候选）；本次 AAB 已随 2026-11-29 构建重建，哈希见第二节
- 回滚构建：`E:\t06385-rollback-build2.log`、`E:\t06385-rollback-aab-build.log`
- 回滚校验：`E:\t06385-rollback-verify.txt`
- 安装/启动：`E:\t06385-rollback-home.png`、`E:\t06385-final-release-home.png`
- 发布材料：`docs/store/android/README.md`、`data-safety.md`、`privacy-hosting.md`、`registration-template.md`
