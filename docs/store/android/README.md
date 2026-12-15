# MorningBrief Android 发布材料包

更新日期：2026-12-15
当前候选：`1.0.0-20261214-001`（versionCode `261214001`），包名 `com.morningbrief.app`

> 2026-12-15 复核：20261214-001 已发布到 GitHub Release，产物级全绿——版本、签名（同 011 证书 `EF:50:FB:…:1D`）、16 KB 对齐、9 项权限披露、内置隐私正文（已含 `REQUEST_INSTALL_PACKAGES` / `RECEIVE_BOOT_COMPLETED`）均通过；AAB、公网隐私页、本候选专用回滚包与生产 OTA 切换仍未闭环，完整检查单见 `release-checklist-261214001.md`。
>
> 2026-12-13 复核：011 的版本、签名、16 KB 对齐、体积、生产 OTA 下载链路、AAB 归档与 011 专用回滚包均通过；权限披露、公网隐私页、商店后台与值班签字未闭环，完整检查单见 `release-checklist-261211001.md`。
>
> 2026-12-08 换签名重建：原 release 签名材料（`E:\Android\keys\morningbrief-release.jks` 与 `.properties`）确认无法找回，已按用户授权**更换签名身份**并重建签名 APK/AAB，签名身份变更记录见 `signing-identity-change-20261208.md`。
>
> 影响：新证书与历史候选不同，旧签名的已安装包不能覆盖升级（需先卸载），商店侧若已存在旧证书上传记录，必须走上传密钥重置流程。
>
> 下文第一节的产物表对应**历史候选 `261126001`**，保留作对比；第二节为当前签名身份。当前候选的哈希与核验结果以 `release-checklist-261211001.md` 为准。

## 〇、上一候选 `261211001`（2026-12-11 发布 / 2026-12-13 复核）

| 产物 | 路径 | 大小 | SHA-256 |
|---|---|---|---|
| 签名 APK | `release/MorningBrief-1.0.0-20261211-001-universal-release.apk` | 10,690,308 B（10.19 MiB） | `93f9a161d72e7b1c893026fe91a60ff53233ded917beea3e507bc2e4d2891813` |
| 签名 AAB | `release/MorningBrief-1.0.0-20261211-001-universal-release.aab`（已归档） | 11,693,196 B（11.15 MiB） | `ef69b6cb126bc033e569e77551abebbc8ce911145912092c43b8deab5a307861` |
| 回滚 APK/AAB | `E:\morningbrief-rollback\MorningBrief-Android-v1.0.20261211.002-rollback.apk/.aab` | APK 3,606,917 B / AAB 7,416,952 B | APK `d03bf5bc…a19f` / AAB `de89dc7d…1841`；versionCode `261211002` |

- 签名证书：`EF:50:FB:…:1D`（SHA-256），与 011 APK/AAB 一致。
- 权限 9 项，新增 `REQUEST_INSTALL_PACKAGES`（应用内更新）；仓库内 `data-safety.md` 与隐私正文已补披露，但 011 APK 内置正文与公网 HTML 仍是旧版，需下一候选重建并重新上传。
- 生产 OTA 清单指向 GitHub Release，`versionCode=261211001`、`minVersionCode=261210006`、SHA-256 与 APK 一致；`check_ota.py --json` 2026-12-13 复跑 `ok=true`，实际下载 `10,690,308` B 且哈希一致。
- 011 专用回滚包已从稳定基线 `6c6fd7d` 重建并在 `emulator-5554` 覆盖 011 安装、启动通过；安装后已恢复 011。
- `lintVital` 是否在 011 构建中执行未在本轮核对，不能作为已通过证据。

## 一、发布产物（历史候选 `261126001`）

| 产物 | 路径 | 大小 | SHA-256 |
|---|---|---|---|
| 签名 AAB | `apps/android/app/build/outputs/bundle/release/app-release.aab` | 6,887,897 B（6.569 MiB） | `79506979193F53075B5C51B28058266FF0AF336E0E2330B75A49C1FECB7EEF56` |
| 签名 APK | `apps/android/app/build/outputs/apk/release/app-release.apk` | 3,393,889 B（3.237 MiB） | `32DFEBAF4FC3C2C1A0BC815D61D3388821DAD74E8FCDBA23EA6B64E22CB38CE1` |
| 本地回滚 APK | `E:\morningbrief-rollback-1.0.0-261126001.apk` | 3,211,581 B（3.06 MiB） | `7301BD66B009F14B5B6544DE4221FAF267E822216E85E5C7EAB7CC1E6568E9D5` |
| 本地回滚 AAB | `E:\morningbrief-rollback-1.0.0-261126001.aab` | 6,400,221 B（6.10 MiB） | `14C55D8788CD81B5BF08799D45A8DA7E43206DDED5FAD1684AB4122189120617` |

- `minSdk 26` / `targetSdk 35` / `compileSdk 35`，仅 `zh` 资源。
- Release APK 3.237 MiB，低于 G9 守卫的 35 MiB 上限。
- `zipalign -c -P 16` 通过（16 KB 页对齐），退出码 0。
- `apksigner`：APK Signature Scheme v2 验证通过；v1/v3/v4 未启用。
- AAB 用 `keytool -printcert -jarfile` 校验签名证书，与 keystore 指纹一致。
- 当前 APK 已在 Samsung SM-G9980（Android 15）安装并启动；启动基线见 `../../design/android-ui-v2/T06382-PERF-BASELINE.md`。

## 二、签名证书（当前身份，2026-12-08 更换）

| 项 | 值 |
|---|---|
| Keystore | `D:\tools\keys\morningbrief-release.jks`（仓库外，不入库；2026-12-08 由 `E:\Android\keys` 迁入） |
| 配置文件 | `D:\tools\keys\morningbrief-release.properties`（storeFile/storePassword/keyAlias/keyPassword） |
| Alias | `morningbrief` |
| 类型 / 算法 | PKCS12 / RSA 4096 |
| 有效期 | 10000 天（2026-12-08 起） |
| 证书 DN | `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` |
| SHA-256 | `EF:50:FB:32:E6:69:58:F5:57:6F:BB:EF:ED:28:93:15:7B:94:A6:20:F1:E9:46:E5:50:4B:66:E3:6C:3E:22:1D` |
| SHA-1 | `5D:CE:B0:A3:14:BC:14:71:BB:76:95:29:19:9B:8C:A5:6C:DB:5A:81` |

> 历史身份（已废弃，仅作对照）：SHA-256 `D2:CE:0D:…:B2:71`，SHA-1 `E3:E8:7A:06:…:16:6B`。旧 `.jks` 与 `.properties` 已丢失且无法找回。

密码只保存在仓库外 `D:\tools\keys\morningbrief-release.properties`，未写入仓库、未写入本文件。签名构建通过 Gradle 属性 `-PkeystoreFile/-PkeystorePassword/-PkeyAlias/-PkeyPassword` 注入；`build.ps1` 打印命令行时已对密码做 `******` 掩码。

复验命令：

```powershell
& 'F:\Program Files\Android\sdk\build-tools\35.0.0\apksigner.bat' verify --print-certs -v `
  'release\MorningBrief-Android-v1.0.20261208.001.apk'
& 'F:\Program Files\Android\sdk\build-tools\35.0.0\zipalign.exe' -c -P 16 -v 4 `
  'release\MorningBrief-Android-v1.0.20261208.001.apk'
```

## 三、商店素材

- 应用图标 512×512：`assets/icon-512.png`
- 特色图 1024×500：`assets/feature-graphic-1024x500.png`
- 手机截图 6 张：`screenshots/01-home.png` … `06-offline-player.png`
- 商店文案：`store-listing-zh-CN.md`
- 数据安全表草稿：`data-safety.md`
- 审核说明：`review-notes.md`
- 隐私政策公网托管清单：`privacy-hosting.md`
- 后台登记字段模板：`registration-template.md`

素材生成脚本：`apps/android/scripts/build_store_assets.py`（Pillow；图标按 launcher 矢量源绘制，特色图为品牌版式）。应用图标已于 2026-12-11 改用毛发 3D 渲染，`assets/icon-512.png` 由 `apps/android/branding/v2/gen-fur-icons.py` 生成；如再跑 `build_store_assets.py`，其图标会回到旧版矢量稿。

截图取自 debug 包的实测界面（release 包同一套 Compose UI）；分辨率为 720×1280。正式商店若要求 1080×1920，需要在可正常启动的机型上重拍，不能拉伸旧图冒充。

## 四、发布检查单（历史候选 `261126001`）

> 该表为历史快照，当前候选状态见 `release-checklist-261204002.md`。历史口径为 7 项权限；当前候选为 8 项（多 `RECEIVE_BOOT_COMPLETED`）。

| 检查项 | 状态 | 证据/说明 |
|---|---|---|
| 真实 Keystore（非 debug 签名） | ✅ | RSA 4096，SHA-256 见上 |
| 签名 AAB 产物 | ✅ | `app-release.aab`，keytool 证书一致 |
| 签名 APK 产物 | ✅ | `app-release.apk`，apksigner v2 通过 |
| Release APK ≤ 35 MiB | ✅ | 3.237 MiB |
| 16 KB 页对齐 | ✅ | zipalign `-P 16` 退出码 0 |
| 包名/版本/权限清单 | ✅ | `com.morningbrief.app` / 261126001 / 7 项权限，见下 |
| 隐私政策正文 | ✅ | `docs/legal/android-privacy.md`，应用内 `assets/legal/privacy_policy.md` |
| 公网隐私 URL | ✅ | <https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/legal/android-privacy.html>（2026-12-13 上线，HTTP 200） |
| 商店上架文案 | ✅ | `store-listing-zh-CN.md` |
| 图标/特色图/截图 | ✅ | 512 图标、1024×500 特色图、6 张 720×1280 截图 |
| 真人审核视频 | ❌ 阻塞 | Samsung 真机已可启动，但尚未按审核脚本录制连续操作；不得用静态图合成冒充 |
| 商店后台签名指纹登记 | ❌ 阻塞 | 无 Play/国内商店开发者后台账号；登记字段已备好，见 `registration-template.md` |
| 发布检查单 | ⚠ 未全绿 | `release-checklist-261126001.md`；多厂商真机/播放下载/1 小时后台/真实更新源/值班确认未完成 |
| 发布回滚包 | ✅ 本地可用 | 同包名、同证书、同 versionCode 的 APK/AAB 已构建并在 `emulator-5554` 覆盖安装、冷启动；尚未在 Samsung 真机复验，商店后台回滚仍需值班人执行 |

权限清单（`aapt2 dump badging`）：

- `INTERNET`
- `ACCESS_NETWORK_STATE`
- `FOREGROUND_SERVICE`
- `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
- `POST_NOTIFICATIONS`
- `WAKE_LOCK`
- `com.morningbrief.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（系统自动生成）

不含定位、相机、麦克风、通讯录、READ_PHONE_STATE、QUERY_ALL_PACKAGES、广泛存储权限。

## 五、审核视频阻塞说明

2026-11-29 复核：Samsung SM-G9980（Android 15）已成功安装并启动 release APK，冷启动 20 次 P95 195ms，未见模拟器上的持续 ANR。审核视频仍未录制，阻塞原因是尚未按商店审核脚本完成连续操作录屏，不是设备不可用；不得用静态图或分段拼接冒充完整演示。

历史模拟器记录：本次尝试在 `emulator-5554`（Pixel 6 / Android 14 / 720×1280，软件渲染）启动 release APK：

- `am start -W` 回报 `Status: ok / LaunchState: COLD / TotalTime: 8448ms`；
- 前台 Activity 为 `com.morningbrief.app/.MainActivity`；
- 界面已渲染出 onboarding 首页，但系统持续弹出 `MorningBrief isn't responding`，`Wait` 按钮点击不消失（`uiautomator` 已确认按钮 bounds `[50,729][670,825]`）。

这是模拟器既有性能问题（T06387/T06388 均记录），不是 release 签名导致的启动崩溃。没有可信的连续操作录屏，因此审核视频保持阻塞，不用截图拼接伪造。

## 六、证据文件

- 当前构建日志：`E:\t06382-build-20261129.log`（`:app:assembleRelease :app:bundleRelease`）
- 当前签名/对齐/清单：`docs/design/android-ui-v2/evidence/t06382-release-signature.txt`、`t06382-release-zipalign.txt`、`t06382-release-badging.txt`
- 当前 APK 合规：`docs/design/android-ui-v2/evidence/t06382-release-verify.txt`
- Samsung 真机启动基线：`docs/design/android-ui-v2/T06382-PERF-BASELINE.md`、`evidence/t06382-coldstarts.csv`、`t06382-warmstarts.csv`、`t06382-hotstarts.csv`
- 真机安装/首页：`docs/design/android-ui-v2/evidence/t06382-device-env.json`、`t06385-samsung-release-home.png`
- 历史构建日志：`E:\t06380-build1.log`（`BUILD SUCCESSFUL in 11m 58s`）
- 回滚包：`E:\t06385-rollback-build2.log`、`E:\t06385-rollback-verify.txt`、`E:\t06385-rollback-home.png`
- MTask 任务详情：`E:\t06380-get2.txt`
