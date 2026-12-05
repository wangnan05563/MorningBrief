# 安卓构建门禁包装脚本（T07002）
#
# 目的：
# 1. 固定 JDK17，避免默认 JDK 版本导致 Gradle 失败。
# 2. 默认关闭 build cache，规避陈旧 bundleLibCompileToJar 造成“符号不可见”。
# 3. 全量输出落盘到 build/logs，避免长构建日志被终端/工具截断，退出码不被管道吞掉。
#
# 用法：
#   pwsh -File apps/android/scripts/verify-debug.ps1
#   pwsh -File apps/android/scripts/verify-debug.ps1 -AllowBuildCache
#   pwsh -File apps/android/scripts/verify-debug.ps1 -Tasks :app:assembleDebug
param(
    [string]$JdkHome = 'D:\tools\Java\zulu17.52.17-ca-jdk17.0.12-win_x64',
    [switch]$AllowBuildCache,
    [string[]]$Tasks = @(
        ':core:data:testDebugUnitTest',
        ':core:designsystem:testDebugUnitTest',
        ':core:network:testDebugUnitTest',
        ':feature:detail:testDebugUnitTest',
        ':app:compileDebugAndroidTestKotlin',
        ':app:assembleDebug'
    )
)

$ErrorActionPreference = 'Stop'

$java = Join-Path $JdkHome 'bin\java.exe'
if (-not (Test-Path -LiteralPath $java)) {
    throw "未找到 JDK17：$java；请通过 -JdkHome 或 JAVA_HOME 指定。"
}

$projectRoot = Split-Path -Parent $PSScriptRoot
$gradlew = Join-Path $projectRoot 'gradlew.bat'
$logDir = Join-Path $projectRoot 'build\logs'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$log = Join-Path $logDir "verify-debug-$stamp.log"

$env:JAVA_HOME = $JdkHome
$gradleArgs = @('--console=plain', "-Dorg.gradle.java.home=$JdkHome")
if (-not $AllowBuildCache) {
    $gradleArgs += '--no-build-cache'
}
$gradleArgs += $Tasks

Push-Location $projectRoot
try {
    & $gradlew @gradleArgs 2>&1 | Tee-Object -FilePath $log
    $exitCode = $LASTEXITCODE
}
finally {
    Pop-Location
}

Write-Output "EXIT_CODE=$exitCode"
Write-Output "LOG=$log"
exit $exitCode
