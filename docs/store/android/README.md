# MorningBrief Android 发布材料包

更新日期：2026-11-26
适用版本：`1.0.0`（versionCode `261126001`），包名 `com.morningbrief.app`

> 本目录是 T06380 的本地发布材料。签名与构建已达到可上传状态；**商店后台登记、公网隐私 URL、真人审核视频**必须由持有开发者账号/公网托管权限的人完成，本机无法伪造。

## 一、发布产物

| 产物 | 路径 | 大小 | SHA-256 |
|---|---|---|---|
| 签名 AAB | `apps/android/app/build/outputs/bundle/release/app-release.aab` | 6,398,824 B（6.10 MiB） | `4FB250AA2D4C2094BC19DF07D0CC1B319C33269CE40CFB3936A933E9D0D8E4CB` |
| 签名 APK | `apps/android/app/build/outputs/apk/release/app-release.apk` | 3,211,557 B（3.06 MiB） | `FF379EB66C581716626E1A407DFD7048E69254DA57A0D56B292E249116408C19` |

- `minSdk 26` / `targetSdk 35` / `compileSdk 35`，仅 `zh` 资源。
- Release APK 3.06 MiB，低于 G9 守卫的 35 MiB 上限。
- `zipalign -c -P 16` 通过（16 KB 页对齐），退出码 0。
- `apksigner`：APK Signature Scheme v2 验证通过；v1/v3/v4 未启用。
- AAB 用 `keytool -printcert -jarfile` 校验签名证书，与 keystore 指纹一致。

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

## 四、发布检查单

| 检查项 | 状态 | 证据/说明 |
|---|---|---|
| 真实 Keystore（非 debug 签名） | ✅ | RSA 4096，SHA-256 见上 |
| 签名 AAB 产物 | ✅ | `app-release.aab`，keytool 证书一致 |
| 签名 APK 产物 | ✅ | `app-release.apk`，apksigner v2 通过 |
| Release APK ≤ 35 MiB | ✅ | 3.06 MiB |
| 16 KB 页对齐 | ✅ | zipalign `-P 16` 退出码 0 |
| 包名/版本/权限清单 | ✅ | `com.morningbrief.app` / 261126001 / 7 项权限，见下 |
| 隐私政策正文 | ✅ | `docs/legal/android-privacy.md`，应用内 `assets/legal/privacy_policy.md` |
| 公网隐私 URL | ❌ 阻塞 | 需公网 HTTPS 托管并登记到商店；见 `privacy-hosting.md` |
| 商店上架文案 | ✅ | `store-listing-zh-CN.md` |
| 图标/特色图/截图 | ✅ | 512 图标、1024×500 特色图、6 张 720×1280 截图 |
| 真人审核视频 | ❌ 阻塞 | 当前 `qsui(AVD)` 软件渲染模拟器冷启动持续 ANR，无法产出可信录屏；不得用静态图合成冒充 |
| 商店后台签名指纹登记 | ❌ 阻塞 | 无 Play/国内商店开发者后台账号；登记字段已备好，见 `registration-template.md` |
| 发布回滚包 | ⚠ 待 T06385 | 同版本签名 APK 可作为本地回滚包，商店回滚需保留上一版 AAB |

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

本次尝试在 `emulator-5554`（Pixel 6 / Android 14 / 720×1280，软件渲染）启动 release APK：

- `am start -W` 回报 `Status: ok / LaunchState: COLD / TotalTime: 8448ms`；
- 前台 Activity 为 `com.morningbrief.app/.MainActivity`；
- 界面已渲染出 onboarding 首页，但系统持续弹出 `MorningBrief isn't responding`，`Wait` 按钮点击不消失（`uiautomator` 已确认按钮 bounds `[50,729][670,825]`）。

这是模拟器既有性能问题（T06387/T06388 均记录），不是 release 签名导致的启动崩溃。没有可信的连续操作录屏，因此审核视频保持阻塞，不用截图拼接伪造。

## 六、证据文件

- 构建日志：`E:\t06380-build1.log`（`BUILD SUCCESSFUL in 11m 58s`）
- 签名校验：`E:\t06380-apksigner.txt`
- 对齐校验：`E:\t06380-zipalign.txt`
- keystore 生成日志：`E:\t06380-keytool.log`
- 安装/启动：`E:\t06380-release-home.png`、`E:\t06380-release-home2.png`
- MTask 任务详情：`E:\t06380-get2.txt`
