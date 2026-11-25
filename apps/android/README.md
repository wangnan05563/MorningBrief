# MorningBrief Android

T06356 产出的模块化工程骨架，仅包含可编译的模块边界与依赖配置，不包含业务实现。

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

## 关键配置

- Kotlin 2.0.21 + Jetpack Compose（Compose BOM）。
- compileSdk 35 / targetSdk 35 / minSdk 26。
- Media3、Room、DataStore、Retrofit/OkHttp、Hilt 版本统一登记在 `gradle/libs.versions.toml`。
- Hilt 2.57.1；骨架阶段关闭 `enableAggregatingTask`，避免本机 android.jar 在聚合转换上的解析问题，业务 DI 落地后重新评估开启。
- release 开启 R8（`isMinifyEnabled = true`），资源裁剪暂时关闭。
- debug 包名追加 `.debug`，与 release 可并存。
