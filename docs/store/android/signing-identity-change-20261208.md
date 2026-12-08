# Release 签名身份变更记录（2026-12-08）

## 一、结论

原 release 签名材料确认无法找回，经用户授权**更换签名身份**：新建 keystore，并用新证书重建 APK/AAB。

| 项 | 旧身份（已废弃） | 新身份（当前） |
|---|---|---|
| Keystore | `E:\Android\keys\morningbrief-release.jks`（丢失） | `D:\tools\keys\morningbrief-release.jks`（2026-12-08 生成于 `E:\Android\keys`，当日迁入 `D:\tools\keys`） |
| 配置 | `E:\Android\keys\morningbrief-release.properties`（丢失） | `D:\tools\keys\morningbrief-release.properties`，键名 storeFile/storePassword/keyAlias/keyPassword |
| Alias | `morningbrief` | `morningbrief` |
| 类型 / 算法 | PKCS12 / RSA 4096 | PKCS12 / RSA 4096 |
| 有效期 | — | 10000 天 |
| 证书 DN | `CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN` | 与原 DN 一致 |
| SHA-256 | `D2:CE:0D:C2:65:C2:84:CA:1C:D5:B3:94:C0:5D:CA:60:70:EA:A5:7C:16:C6:B5:51:36:EE:D3:F8:62:E6:B2:71` | `EF:50:FB:32:E6:69:58:F5:57:6F:BB:EF:ED:28:93:15:7B:94:A6:20:F1:E9:46:E5:50:4B:66:E3:6C:3E:22:1D` |
| SHA-1 | `E3:E8:7A:06:95:D2:2A:04:12:22:FC:A6:C2:7C:A1:FB:2B:7B:16:6B` | `5D:CE:B0:A3:14:BC:14:71:BB:76:95:29:19:9B:8C:A5:6C:DB:5A:81` |

## 二、丢失核查过程（2026-12-08）

- `E:\Android\keys\` 目录为空，无 `.jks` / `.properties`；
- `D:\code\backups` 无相关备份；
- 仓库桌面快捷方式指向的 `D:\code\otherProjects\MorningBrief\release` 目录已不存在；
- 桌面无 keystore 文件；
- 仓库 `.env` 无签名键。

结论：私钥不可恢复，只能换新身份。

## 三、生成与密码管理

- 生成命令：`keytool -genkeypair -keystore E:\Android\keys\morningbrief-release.jks -storetype PKCS12 -alias morningbrief -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=MorningBrief, OU=Mobile, O=MorningBrief, L=Zhengzhou, ST=Henan, C=CN"`（JDK 17）。
- 密码为 32 位随机串，**仅**保存在仓库外 `E:\Android\keys\morningbrief-release.properties`，未写入仓库、未写入本文档。
- 生成后曾因 `build.ps1` 打印完整命令行导致密码进入构建日志，已立即轮换一次密码，并给 `build.ps1` 增加 `******` 掩码。

## 四、必须执行的外部动作

1. **离线备份 keystore 与 properties**（密码管理器 + 离线介质）。丢失即永久无法覆盖升级，等于再次换签名。
2. **商店上传密钥重置**：若商店后台已登记旧证书上传记录，新证书会被拒收，需提交上传密钥重置申请后才能上传。
3. **旧安装包处理**：新证书与旧包签名不同，旧安装包无法覆盖升级，用户需卸载重装（本机测试机已卸载旧包，其应用数据随之清除）。
4. **回滚基线**：回滚包必须用新证书重新构建，旧证书回滚包对新包无效。

## 五、保留的历史产物

`261204002` 的 APK 为旧证书签名（SHA-256 `87ca2a98…ddce`），仅作历史对照，不能再用于升级或回滚。

## 六、存储位置迁移（2026-12-08）

- 新身份的 `.jks` 与 `.properties` 由 `E:\Android\keys\` 迁至 `D:\tools\keys\`（同机 D 盘，与 `airmirror-release.jks` 同目录集中管理）。
- `morningbrief-release.properties` 内 `storeFile` 已同步改为 `D:/tools/keys/morningbrief-release.jks`（正斜杠，避免 Java Properties 把反斜杠当转义符）。
- `scripts/build-android-release.ps1` 的默认读取顺序改为：`D:\tools\keys\morningbrief-release.properties` → 旧位置 `E:\Android\keys\...`（兼容回退）。参数 `-KeystoreFile` 与环境变量 `MORNINGBRIEF_*` 的优先级不变，仍高于文件。
- 迁移后 `keytool -list -v` 复核：alias `morningbrief`、证书 SHA-256 仍为 `EF:50:FB:…:3E:22:1D`，密码未改动。
- 迁移为移动而非复制：`E:\Android\keys\` 已清空，旧路径不再保留副本，避免两处材料版本漂移。
