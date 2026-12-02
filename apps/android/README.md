# MorningBrief Android

模块化 Android 客户端（Kotlin + Jetpack Compose）：`app` 壳工程 + `core:*` 基础能力 + `feature:*` 业务页面。
T06356 先落地了可编译的模块边界与依赖配置，业务实现按 Android UI V2 逐批补齐。

- 仓库文档索引：[`../../docs/README.md`](../../docs/README.md)
- 单测定位项目根统一使用 `settings.gradle.kts`，不要依赖 `docs/README.md` 等可移动文档。

## 模块

- `app`：壳工程、导航、DI、启动与更新入口。
- `core:*`：model/common/network/database/datastore/data/player/designsystem。
- `feature:*`：home/detail/player/library/course/search/profile。

依赖方向遵循 PRD §6.3：`feature:*` 只依赖 `core:*`，`core:data` 依赖 network/database/datastore/model，`core:player` 只依赖 model/common。

## 构建

```powershell
$env:JAVA_HOME = 'E:\Android\jdk17\jdk-17.0.20.1+1'
.\gradlew.bat :app:assembleDebug
```

单模块编译示例：

```powershell
.\gradlew.bat :core:model:assembleDebug
.\gradlew.bat :feature:home:assembleDebug
```

## 构建脚本

`scripts/android/build.ps1` 负责 JDK/SDK 门禁、patch 版本生成、Gradle 构建、aapt 回读、产物归档到 `release/` 与 `build-info.json`。`scripts/android/verify-apk.ps1` 负责签名、包名、版本、minSdk/targetSdk、35MiB 体积、16KB 对齐与密钥文件检查。

```powershell
# 生成当天 patch 的 debug 包，首次构建或依赖未缓存时加 -Online
.\scripts\android\build.ps1 -Patch -Online

# 显式 patch 的 release 包；未传签名参数时为 unsigned
.\scripts\android\build.ps1 -Release -VersionPatch 20261126-001 -Online
```

patch 状态写入 `.build-state/patch.txt` 与 `patch-sequence.json`，两者均在 `.gitignore` 中；普通 IDE debug 构建不推进 patch。

## 发布脚本

`scripts/android/release.ps1` 负责完整发布链：工作区/分支/Tag/凭据预检 -> 构建 release APK -> aapt/apksigner/zipalign 校验 -> 生成 `latest.json`、SHA-256、`release-notes.md` -> annotated Tag -> GitHub Release / COS 双通道上传 -> 远端资产复核。任一步失败会回滚本次 Release、Tag 与已上传 COS 对象；COS 的 `android/latest.json` 会先备份，失败时恢复上一版。

```powershell
# 只打印计划，不构建、不打 Tag、不写远端
.\scripts\android\release.ps1 -DryRun

# 发行到 GitHub + COS
.\scripts\android\release.ps1 -Tag v1.0.0-20261126-001 -Channel both -Notes "修复播放稳定性"

# 校验已有 release 包（仍要求签名、Tag 不存在、工作区干净）
.\scripts\android\release.ps1 -Tag v1.0.0-20261126-001 -Channel github -SkipBuild
```

发布前置条件：

- 当前分支 `main`、工作区干净、远端与本地均不存在同名 Tag。
- 正式发布使用签名后的 release APK；签名参数优先用脚本参数，也可在 `.env` 配置 `MORNINGBRIEF_KEYSTORE`、`MORNINGBRIEF_KEYSTORE_PASSWORD`、`MORNINGBRIEF_KEY_ALIAS`、`MORNINGBRIEF_KEY_PASSWORD`。
- GitHub：`gh auth` 已登录，或在 `.env` 配 `GH_TOKEN`；无 `gh` 时走 `scripts/publish-release.py` REST 发布。
- COS：`COS_SECRET_ID`、`COS_SECRET_KEY`、`COS_BUCKET`、`COS_REGION`，可选 `COS_CDN_DOMAIN`；Python 需能 `import qcloud_cos`（本仓库 `.venv` 已安装，脚本会自动探测）。

## 关键配置

- Kotlin 2.0.21 + Jetpack Compose（Compose BOM）。
- compileSdk 35 / targetSdk 35 / minSdk 26。
- Media3、Room、DataStore、Retrofit/OkHttp、Hilt 版本统一登记在 `gradle/libs.versions.toml`。
- Hilt 2.57.1；骨架阶段关闭 `enableAggregatingTask`，避免本机 android.jar 在聚合转换上的解析问题，业务 DI 落地后重新评估开启。
- release 开启 R8（`isMinifyEnabled = true`），资源裁剪暂时关闭。
- debug 包名追加 `.debug`，与 release 可并存。
