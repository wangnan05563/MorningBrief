# 安卓发布签名与商店材料状态（复核 2026-12-11）

> 结论：**产物与签名侧全绿，材料侧仍有两红两外部**。签名指纹与 `signing-identity-change-20261208.md` 记录一致；公网隐私 URL 仍是占位符、审核视频仍未录制；商店后台登记与上传密钥重置属外部动作。

## 一、签名与产物（机器可核，本次复跑）

| 项 | 结果 | 证据 |
|---|---|---|
| 当前 keystore | 存在：`D:\tools\keys\morningbrief-release.jks`（4,436 B，2026-12-08 15:00） | `Get-ChildItem` |
| Keystore 证书 SHA-256 | `EF:50:FB:32:E6:69:58:F5:57:6F:BB:EF:ED:28:93:15:7B:94:A6:20:F1:E9:46:E5:50:4B:66:E3:6C:3E:22:1D` | `keytool -list -v` |
| 与变更记录是否一致 | **一致**（记录值同上） | `signing-identity-change-20261208.md` |
| 签名 APK | `release\MorningBrief-Android-v1.0.20261208.001.apk`，3.66 MiB | 本机文件 |
| APK 证书 SHA-256（apksigner） | `ef50fb32e66958f5576fbbefed2893157b94a620f1e946e5504b66e36c3e221d` | `apksigner verify --print-certs`，与 keystore 同指纹 |
| 签名 AAB | `release\MorningBrief-Android-v1.0.20261208.001.aab`，7.68 MiB | 本机文件 |
| AAB 签名者 DN | `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` | `jarsigner -verify -certs` |
| AAB SHA-256 | `852A8629E6480F8CDF1D55946EB080B2C974A4122D9188DB12BC28CC6C77D463` | `Get-FileHash`，与检查单一致 |
| Keystore 密码存放 | 仓库外 `D:\tools\keys\morningbrief-release.properties`，未入库 | 目录核查 |

## 二、商店材料清单

| 材料 | 状态 | 位置 / 说明 |
|---|---|---|
| 应用图标 512×512 | ✅ | `docs/store/android/assets/icon-512.png` |
| 特色图片 1024×500 | ✅ | `docs/store/android/assets/feature-graphic-1024x500.png` |
| 手机截图（≥2，实际 6 张） | ✅ | `docs/store/android/screenshots/01-home … 06-offline-player` |
| 商店文案（中文） | ✅ | `docs/store/android/store-listing-zh-CN.md` |
| 数据安全表单说明 | ✅ | `docs/store/android/data-safety.md` |
| 审核备注 | ✅ | `docs/store/android/review-notes.md` |
| 上架/回滚检查单 | ✅ | `docs/store/android/release-checklist-261208001.md` |
| **公网隐私政策 URL** | ✅ | <https://morningbrief-audio-1311027859.cos.ap-beijing.myqcloud.com/legal/android-privacy.html>（2026-12-13 GET 200，5,584 B） |
| **真人审核视频** | ❌ 阻塞 | 仓库内无 mp4；README 明确「不得用静态图或分段拼接冒充」 |
| 商店后台证书登记一致 | ⏳ 外部 | 需在 Play/厂商后台核对新证书 SHA-256，并处理上传密钥重置（T08633） |
| Keystore 离线备份 | ⏳ 外部 | 密码管理器 + 离线介质各存一份（T08634） |

## 三、判定

- 「签名指纹与登记一致」这半句：**产物侧已证一致**（keystore / APK / AAB 三者同指纹），但「与商店后台登记一致」需人工登录后台确认，本机无法核。
- 「材料清单全绿」：**未达成**，卡在公网隐私 URL 与审核视频两项，二者都不是代码问题，需要真实域名与一次连续操作录屏。

因此本任务维持 done + 未 verified；上面两红两外部已分别对应到 T08633 / T08634 及后续人工动作，不重复建单。
