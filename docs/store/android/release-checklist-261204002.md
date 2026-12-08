# MorningBrief Android 发布检查单与回滚方案（候选 `20261204-002`）

> **已被取代（2026-12-08）**：签名身份已更换并用新证书重建，当前候选为 `20261208-001`，检查单见 `release-checklist-261208001.md`。本文件保留为换签名前的复核记录。

- versionName：`1.0.0-20261204-002` / versionCode：`261204002`
- 包名：`com.morningbrief.app`，minSdk 26 / targetSdk 35 / compileSdk 35
- 构建基线：`6c6fd7d`（`build-info.json` 记录），构建时间 2026-12-04 21:08:33 +08:00
- 复核时间：2026-12-08；复核时仓库 HEAD `6cfb08e`
- 复核范围：本机可自动验证的产物项（签名/对齐/体积/清单/权限/首次启动）
- 结论：**自动项全通过；发布门禁仍未全绿，且本轮新增 2 项阻断——release 签名材料缺失、回滚包缺失。**

## 一、候选产物核验

| 项 | 结果 | 证据 |
|---|---|---|
| 产物 | `apps/android/release/release/MorningBrief-1.0.0-20261204-002-universal-release.apk` | 本机文件，3,606,893 B（3.44 MiB） |
| SHA-256 | `87ca2a98bc58096b5154f71794256c6cb0f53ca50c1852baa0e8d833f990ddce` | `Get-FileHash` 实测，与 `build-info.json` 记录一致 |
| 包名 / versionCode / versionName | `com.morningbrief.app` / `261204002` / `1.0.0-20261204-002` | `aapt dump badging` |
| 签名 | 有效，APK Signature Scheme v2；证书 DN `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` | `apksigner verify --print-certs` |
| 证书 SHA-256 | `D2:CE:0D:C2:65:C2:84:CA:1C:D5:B3:94:C0:5D:CA:60:70:EA:A5:7C:16:C6:B5:51:36:EE:D3:F8:62:E6:B2:71` | 与 `261126001` 候选证书完全一致，未更换签名身份 |
| debug 标记 | 无（包名非 `.debug`） | badging |
| 4 字节对齐 | 通过（含 `resources.arsc`） | `zipalign -c -v 4` 退出码 0 |
| 16 KB 页对齐 | 通过 | `zipalign -c -P 16 -v 4` → `Verification succesful`，退出码 0 |
| 体积上限 ≤ 35 MiB | 通过（3.44 MiB） | 文件大小实测 |
| 明文流量 | `usesCleartextTraffic=false` | APK 内 `AndroidManifest.xml` xmltree |
| 合规正文内置 | `assets/legal/privacy_policy.md`（3,908 B）、`assets/legal/terms.md`（1,656 B） | APK zip 条目 |
| AAB | **缺失**：`apps/android/app/build/outputs/bundle/release/` 无产物，本次候选只有 APK | 目录检查 |
| 真机安装 | 通过：`adb install -r` → `Success`，Samsung SM-G9980（Android 15） | 2026-12-08 实测 |
| 真机启动 | 通过：`am start -W` → `Status: ok / LaunchState: COLD / TotalTime: 331ms`，进入首启隐私页 | `docs/verification/T06385/release-261204002-home.png` |

## 二、权限与隐私

`aapt dump permissions` 实测（8 项，含系统自动生成）：

- `INTERNET`
- `ACCESS_NETWORK_STATE`
- `FOREGROUND_SERVICE`
- `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
- `POST_NOTIFICATIONS`
- `WAKE_LOCK`
- `RECEIVE_BOOT_COMPLETED` ← **本次新增，旧检查单未记录**
- `com.morningbrief.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（系统自动生成）

`RECEIVE_BOOT_COMPLETED` 不在应用源码中声明，来自 `androidx.work` 合并清单（`androidx.work.impl.background.systemalarm.SystemAlarmService` 同批出现），用途是 WorkManager 在重启后恢复已排期的下载任务。属**依赖传递引入**，不是自研代码新增能力，但仍需按商店口径在数据安全表/权限说明中披露。

未声明定位、相机、麦克风、通讯录、`READ_PHONE_STATE`、`QUERY_ALL_PACKAGES` 或广泛存储权限。

| 项 | 结果 | 说明 |
|---|---|---|
| 隐私政策正文 | ✅ | `docs/legal/android-privacy.md` + APK 内置 3,908 B |
| 用户协议 | ✅ | `docs/legal/android-terms.md` + APK 内置 1,656 B |
| 公网隐私 URL | ❌ 阻塞 | 需公网 HTTPS 托管并登记，见 `privacy-hosting.md`；本机无托管权限 |
| 数据安全表 | ✅ 已补权限清单 | `data-safety.md` 三节新增 8 项权限与用途，含 `RECEIVE_BOOT_COMPLETED` 的传递引入说明（2026-12-08） |
| 商店后台登记 | ❌ 阻塞 | 无开发者后台账号，字段见 `registration-template.md` |

## 三、发布检查单

| # | 检查项 | 状态 | 说明 |
|---|---|---|---|
| 1 | 版本号/tag/产物名一致，versionCode 大于线上 | ⚠ 待发布 | 本候选 `261204002` > 上一候选 `261126001`；尚无线上版本与 tag，不能声称"大于线上" |
| 2 | `aapt` / `apksigner` / `zipalign` 通过 | ✅ | 2026-12-08 全部复验通过，见第一节 |
| 3 | 签名包，非 unsigned，无 debug 标记 | ✅ | release keystore，证书与上一候选一致 |
| 4 | 包名 / minSdk / targetSdk | ✅ | `com.morningbrief.app` / 26 / 35 |
| 5 | `usesCleartextTraffic=false`，无开发域名/测试密钥 | ✅ | Manifest 实测；未做全量二进制 secret 扫描 |
| 6 | 隐私政策 / 用户协议 / 权限说明 / SDK 清单 | ⚠ | 正文与权限说明齐全（含新增权限）；公网隐私 URL 未托管 |
| 7 | AI 提示、来源、版权文案可见 | ✅ | 详情/文稿/播放器已接入（T06381 验收截图） |
| 8 | P0 验收表全绿 | ❌ 阻塞 | AC-04（真实后端同步）、AC-06（真实更新源）未闭环 |
| 9 | 代表机型安装/播放/下载 | ⚠ 部分 | 仅 Samsung SM-G9980 一台，安装/启动通过；播放/下载未测（release 无节目内容），缺 Android 8/12 与其余厂商 |
| 10 | 后台播放 1 小时 / 锁屏 / 蓝牙 / 通知 | ❌ 阻塞 | 未执行；模拟器 30 分钟段不能替代 |
| 11 | 弱网 / 断网 / 离线播放 / 下载断点 | ⚠ 部分 | 模拟器用例通过；真机弱网未测 |
| 12 | 配对码绑定 / 解绑 / 过期 / 重复使用 | ✅ | T06381 AC-12 通过（模拟器） |
| 13 | 应用内更新从旧版本覆盖安装 | ❌ 阻塞 | 缺真实更新源，下载→安装链路无法验证 |
| 14 | Release Notes / SHA-256 / `latest.json` | ⚠ | 本文件记录新 SHA-256；`latest.json` 未生成（未执行正式发布） |
| 15 | 回滚方案与值班人确认 | ❌ 阻塞 | **回滚包已丢失**（`E:\morningbrief-rollback-*.apk/.aab` 不存在），需先重建；值班人未签字 |

**门槛判定：未全绿。** 第 6/8/9/10/13/15 项不能在本机补齐。

## 四、回滚方案

### 4.1 触发条件（沿用）

满足任一条件即停止放量并回滚：

- 冷启动崩溃率或 ANR 率超过发布门槛；
- 播放/下载核心链路出现 Blocker/Critical；
- 更新阻断页误伤正常用户，或无法下载安装；
- 线上包签名/包名/版本与登记不一致；
- 灰度用户反馈集中出现数据丢失、登录或同步失败。

### 4.2 回滚步骤（需先重建回滚包）

1. 冻结分发：`latest.json` 的 `min_version_code` 与下载地址保持在上一个稳定版本，停止新包放量。
2. 用同包名、同证书、更高或相同 versionCode 的回滚 APK 侧载覆盖：
   `adb install -r MorningBrief-Android-v<回滚版本>.apk`
3. 冷启动检查首页、播放器、下载中心与队列恢复；保留用户数据，不清数据。
4. 侧载不可用时走商店内部测试轨道/企业分发；**商店正式轨道不能用同 versionCode 降级**，必须提交更高 versionCode 的热修包或在后台暂停放量。
5. 记录设备、版本、安装结果与首屏截图后再恢复发布节奏。

### 4.3 当前回滚能力

| 项 | 结果 | 说明 |
|---|---|---|
| 回滚 APK / AAB 存在性 | ❌ 不存在 | `E:\` 根目录已无 `morningbrief-rollback-*.apk/.aab`（2026-12-08 核查） |
| 回滚包重建能力 | ❌ 阻断 | 签名材料缺失：`E:\Android\keys\morningbrief-release.properties` 与 `.jks` 均不存在，仓库 `.env` 也无签名键 |
| 同包名 / 同证书 | 无法重建 | 现候选证书 SHA-256 已知；缺私钥无法产出同证书新包 |
| 商店后台回滚 | ❌ 未执行 | 无商店开发者后台账号 |

### 4.4 值班确认（待签字）

- 发布值班人：________________
- 回滚决策人：________________
- 确认时间：________________
- 确认结论：☐ 同意按本方案回滚　☐ 需修改（附注）

## 五、本轮结论

1. **候选可用性**：`261204002` 的 APK 已完成签名、对齐（含 16 KB）、体积、清单、权限、真机安装与启动核验，自动项全部通过；可作为发布候选继续走人工验收。
2. **新增阻断一：签名材料缺失**。`E:\Android\keys\morningbrief-release.properties`（及对应 `.jks`）在本机已不存在，导致无法重建 APK/AAB/回滚包。这是发布链路的一级阻断，不是"待签字"能覆盖的问题，需先从备份恢复签名材料。
3. **新增阻断二：回滚包缺失**。上一轮验证过的 `E:\morningbrief-rollback-1.0.0-261126001.apk/.aab` 已不存在，第 15 项由"⚠ 待确认"降级为"❌ 阻塞"。
4. **已补材料**：`data-safety.md` 新增权限清单，披露依赖引入的 `RECEIVE_BOOT_COMPLETED`（仅用于重启后恢复用户已排期的下载任务，不用于自启动）。
5. **人工门禁不变**：公网隐私 URL、商店后台登记、真实更新源（AC-06）、多厂商真机性能/功耗、1 小时后台播放、7 天稳定性、值班人签字，均需外部资源，本机不能替代。

## 六、证据索引

- 本轮复核截图：`docs/verification/T06385/release-261204002-home.png`（`docs/verification/` 被 `.gitignore` 排除，本机留存，不入库）
- 候选元信息：`apps/android/release/release/build-info.json`
- 候选 APK：`apps/android/release/release/MorningBrief-1.0.0-20261204-002-universal-release.apk`
- 历史候选检查单：`release-checklist-261126001.md`（候选 `261126001`，已被本文件取代）
- 发布材料索引：`README.md`
- 历史证据（上一候选）：`docs/design/android-ui-v2/evidence/t06382-*`、`docs/design/android-ui-v2/T06382-PERF-BASELINE.md`
