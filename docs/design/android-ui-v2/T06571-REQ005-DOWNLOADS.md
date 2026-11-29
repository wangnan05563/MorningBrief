# T06571 REQ-005 下载离线播放语义化验收

- 任务：T06571 `[PRD] 实现：下载离线播放语义化`
- 需求：REQ-005（矩阵编号 REQ-124）
- 日期：2026-11-28
- 设备：emulator-5590 / hud1080_small / API 34 / 1080x2340 480dpi
- 范围：下载管理页状态语义、离线提示、存储与配额可视化

## 1. 实现落点

| 文件 | 改动 |
| --- | --- |
| `apps/android/app/src/main/kotlin/com/morningbrief/app/LibraryScreen.kt` | 下载记录按 `downloads()` 的 `updatedAt` 顺序映射；新增存储卡（已用/配额、进度条、音频/剩余、已下载期数、1/2/5GB 配额 chip）；逐行展示 DOWNLOADING/PAUSED/FAILED/COMPLETED 语义；DOWNLOADING/PAUSED 显示字节、百分比与进度条；FAILED 显示错误原因；按钮按状态输出重试/继续/取消/删除。 |
| `apps/android/app/src/main/kotlin/com/morningbrief/app/MainScaffold.kt` | 向 `LibraryScreen` 传入 `settingsRepository`。 |
| `apps/android/feature/detail/src/main/kotlin/com/morningbrief/feature/detail/DetailScreen.kt` | PAUSED 操作标签为“继续下载”；离线且 COMPLETED 时显示“已下载，可离线播放。”。 |
| `apps/android/app/src/androidTest/kotlin/com/morningbrief/app/LibraryDownloadsUiTest.kt` | 新增 Compose 仪器测试：seed 4 期节目并写入 PAUSED/DOWNLOADING/FAILED/COMPLETED 四条下载记录，断言存储卡、进度、失败原因、离线可听、配额切换与持久化，同时在测试内留存截图。 |

## 2. 状态语义

| 状态 | 列表文案 | 附加信息 | 操作 |
| --- | --- | --- | --- |
| PAUSED | 已暂停 | `3MB / 8MB · 37%` + 进度条 | 继续下载 / 删除 |
| DOWNLOADING | 下载中 | `2MB / 8MB · 25%` + 进度条 | 取消下载 |
| FAILED | 下载失败 · 可重试 | `原因：已开启仅 Wi-Fi 下载，请连接 Wi-Fi 后重试` | 重试下载 / 删除记录 |
| COMPLETED | 已下载 · 离线可听 | `6MB` | 删除文件 |

存储卡展示 `已用 6MB / 配额 1.0GB`、`音频 6MB · 剩余 1018MB`、`已下载 1 期`；配额 chip 支持 1/2/5GB，切换后写入 `SettingsRepository.downloadLimitBytes`。

## 3. 验收证据

| 证据 | 内容 |
| --- | --- |
| `evidence/t06571-downloads-storage.png` | 存储卡 1.0GB + DOWNLOADING 25% + FAILED 原因 + COMPLETED 离线可听，同屏可见 |
| `evidence/t06571-downloads-paused.png` | PAUSED `3MB / 8MB · 37%`、“继续下载”按钮 |
| `evidence/t06571-downloads-quota5.png` | 配额切换为 5.0GB，5GB chip 选中 |
| `evidence/t06571-test-library-downloads.xml` | 仪器测试 `tests=1 failures=0 errors=0 skipped=0 time=24.196` |
| `evidence/t06571-connected-tests.txt` | 仪器测试命令、运行结果与断言清单 |
| `evidence/t06571-unit-tests.txt` | 全模块 Debug 单元测试 46/46，0 失败 |

### 验证命令

```powershell
cd apps/android
$env:GRADLE_USER_HOME='F:\Android\gradle_cache'
$env:ANDROID_SERIAL='emulator-5590'
.\gradlew.bat testDebugUnitTest --offline --console=plain
.\gradlew.bat :app:connectedDebugAndroidTest --offline --console=plain `
  '-Pandroid.testInstrumentationRunnerArguments.class=com.morningbrief.app.LibraryDownloadsUiTest'
```

结果：单元测试 `BUILD SUCCESSFUL in 41s`，46/46；仪器测试 `BUILD SUCCESSFUL in 2m 42s`，1/1。

## 4. 边界与缺口

- 本单验证使用测试内写入的下载记录，不依赖真实外网 CDN 下载；真实下载链路由既有 DownloadManager 与 T06570 晨间离线包验收覆盖。
- 详情页的 PAUSED 标签与离线 COMPLETED 提示通过同一状态映射实现，已随主包编译；未单独截图，下载页状态已由仪器测试覆盖。
- 未扩展到 P2/P3；未修改数据层、播放器或后端接口。

