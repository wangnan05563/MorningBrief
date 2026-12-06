# 安卓构建与联调环境 SOP（T07002）

适用：MorningBrief Android 本地构建、模拟器/真机联调、UI 自动化。目标是把 T06958 暴露的环境类摩擦固化成可重复步骤，减少“重跑即过”和长任务被工具截断。

## 1. 构建：固定 JDK17 + 默认关闭 build cache

- JDK17：`D:\code\Java\zulu17.52.17-ca-jdk17.0.12-win_x64`。不要用系统默认 JDK25。
- 统一入口：`apps/android/scripts/verify-debug.ps1`。
  - 默认执行 `:core:data:testDebugUnitTest`、`:core:designsystem:testDebugUnitTest`、`:app:compileDebugAndroidTestKotlin`、`:app:assembleDebug`。
  - 默认带 `--no-build-cache`，规避陈旧 `bundleLibCompileToJar` 导致“符号不可见”。
  - 日志落到 `apps/android/build/logs/verify-debug-<timestamp>.log`，退出码原样返回。
- 需要复用缓存加速时显式执行 `-AllowBuildCache`；出现“符号不可见 / Internal compiler error”先去掉缓存重跑，再判断是否真实代码问题。
- 单次临时验证也可直接用 Gradle，但必须保留 `--no-build-cache` 与 `--console=plain`。

```powershell
pwsh -File apps/android/scripts/verify-debug.ps1
```

> 使用 `pwsh`（PowerShell 7）；Windows PowerShell 5.1 读取无 BOM 的 UTF-8 脚本时可能解析失败。

## 2. 长构建 / 长测试：先落盘，再查文件

- Gradle、`connectedAndroidTest`、全量 UI 回归等可能超过 20 分钟的任务，不依赖终端实时输出。
- 统一重定向：

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest --console=plain *> build\logs\connected-test.log
Get-Content build\logs\connected-test.log -Tail 80
```

- 判断结果只看退出码与日志尾部；不要因为工具超时就开始重复启动构建。
- 构建失败先查 `build/logs` 里第一次 `FAILURE` 上下文，再决定重跑。

## 3. 管道：不要用 `gradle | tail` 判断成功

- PowerShell 管道可能丢失原生命令退出码或截断错误上下文。
- 规范：先落盘，再 `Select-Object -Last N` 查看；或使用 `verify-debug.ps1`，脚本内部保存 `$LASTEXITCODE` 并 `exit`。
- 任何“BUILD SUCCESSFUL”判断必须以完整日志中的最终结果为准，不能只看截取片段。

## 4. 真机无线 ADB：USB 优先，掉线按顺序重连

1. 优先 USB 常驻；无线只作为脱离数据线的补充。
2. 保持设备常亮、关闭省电限制；无线调试端口可能漂移，休眠后重新配对。
3. 掉线排查顺序：

```powershell
adb devices
adb reconnect
adb kill-server
adb start-server
adb devices
```

4. 无线连接使用 `adb connect <手机IP>:<端口>`；端口以开发者选项“无线调试”当前显示为准，不写死旧端口。
5. 需要确认 mDNS 服务时执行 `adb mdns services`；仍不可达则回到 USB。

## 5. QuietSentry 值守干扰 UI 测试

- 真机装有 QuietSentry（`com.quietsentry.app`）时，值守/画中画可能抢占前台，导致 `uiautomator dump` 非 idle。
- UI 测试前临时停用：

```powershell
adb -s <serial> shell pm disable-user --user 0 com.quietsentry.app
```

- 测试结束恢复：

```powershell
adb -s <serial> shell pm enable com.quietsentry.app
```

- 建议包在 `try/finally` 中执行，避免异常中断后设备一直停用。
- 模拟器无 QuietSentry 时可跳过本节。

## 6. CI 侧结论

- `.github/workflows/android-ci.yml` 使用干净 `ubuntu-latest` runner、JDK17、`gradle/actions/setup-gradle` 缓存、`--no-daemon`，超时 45 分钟。
- 本地 `bundleLibCompileToJar` 陈旧缓存问题来自长期复用的本地 `.gradle`，CI 每次新 runner 不复现；本任务不需要改 CI。
- 若后续 CI 出现同类符号不可见，再在 workflow 中加 `--no-build-cache` 作为兜底。

## 7. 连续联调记录（T07000 期间）

| 轮次 | 命令 | 结果 | 是否环境类返工 |
|---|---|---|---|
| 1 | `:core:data`/`:core:designsystem` 单测 + `compileDebugKotlin` | 首次失败为 `HomeViewModel` 调用 suspend `current()` 的代码编译错误；修复后成功 | 否 |
| 2 | `:app:compileDebugAndroidTestKotlin` + `:app:assembleDebug` | 成功 | 否 |
| 3 | `:app:connectedDebugAndroidTest`（HomeSyncBannerTest） | 模拟器与真机 2 用例通过 | 否 |

结论：3 轮联调未再出现 Gradle 缓存类或长任务截断类返工；唯一失败是业务代码编译错误，不属于环境问题。后续按本 SOP 执行并持续记录。
