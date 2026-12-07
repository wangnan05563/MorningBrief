# MorningBrief Android 发布材料包

更新日期：2026-12-08
当前候选：`1.0.0-20261204-002`（versionCode `261204002`），包名 `com.morningbrief.app`

> 2026-12-08 复核：当前候选 APK 已通过签名、16 KB 对齐、体积、清单、权限与 Samsung SM-G9980 真机安装/启动核验，完整检查单见 `release-checklist-261204002.md`。**本轮新增两项阻断**：① release 签名材料 `E:\Android\keys\morningbrief-release.properties` 与 `.jks` 已不存在，无法重建 APK/AAB/回滚包；② 上一轮回滚包已丢失。商店后台登记、公网隐私 URL、真实更新源、多厂商真机与值班人确认仍需外部资源。
>
> 下文第一节的产物表与第二节的证书表对应**历史候选 `261126001`**，保留作对比；当前候选的哈希与核验结果以 `release-checklist-261204002.md` 为准。

## 〇、当前候选（2026-12-08 复核）

| 产物 | 路径 | 大小 | SHA-256 |
|---|---|---|---|
| 签名 APK | `apps/android/release/release/MorningBrief-1.0.0-20261204-002-universal-release.apk` | 3,606,893 B（3.44 MiB） | `87ca2a98bc58096b5154f71794256c6cb0f53ca50c1852baa0e8d833f990ddce` |
| 签名 AAB | **缺失** | — | 当前候选未产出 AAB |
| 回滚 APK/AAB | **缺失** | — | `E:\morningbrief-rollback-*.apk/.aab` 已不存在，需重建 |

- 签名证书与历史候选一致：`D2:CE:0D:…:B2:71`（未更换签名身份）。
- 真机：Samsung SM-G9980（Android 15），`adb install -r` 成功，冷启动 331ms，进入首启隐私页。
- 权限较历史候选多出 `RECEIVE_BOOT_COMPLETED`（由 `androidx.work` 合并清单引入），`data-safety.md` 尚未披露。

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

## 二、签名证书

| 项 | 值 |
|---|---|
| Keystore | `E:\Android\keys\morningbrief-release.jks`（仓库外，不入库） |
| Alias | `morningbrief` |
| 类型 / 算法 | PKCS12 / RSA 4096 |
| 有效期 | 10000 天 |
| 证书 DN | `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` |
| SHA-256 | `D2:CE:0D:C2:65:C2:84:CA:1C:D5:B3:94:C0:5D:CA:60:70:EA:A5:7C:16:C6:B5:51:36:EE:D3:F8:62:E6:B2:71` |
| SHA-1 | `E3:E8:7A:06:95:D2:2A:04:12:22:FC:A6:C2:7C:A1:FB:2B:7B:16:6B` |

密码只保存在仓库外 `E:\Android\keys\morningbrief-release.properties`，未写入仓库、未写入本文件。签名构建通过 Gradle 属性 `-PkeystoreFile/-PkeystorePassword/-PkeyAlias/-PkeyPassword` 注入。

复验命令：

```powershell
& 'E:\Android\sdk\build-tools\35.0.0\apksigner.bat' verify --print-certs -v `
  'apps\android\app\build\outputs\apk\release\app-release.apk'
& 'E:\Android\sdk\build-tools\35.0.0\zipalign.exe' -c -P 16 -v 4 `
  'apps\android\app\build\outputs\apk\release\app-release.apk'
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

素材生成脚本：`apps/android/scripts/build_store_assets.py`（Pillow；图标按 launcher 矢量源绘制，特色图为品牌版式）。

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
| 公网隐私 URL | ❌ 阻塞 | 需公网 HTTPS 托管并登记到商店；见 `privacy-hosting.md` |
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
