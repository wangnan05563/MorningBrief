param(
    [string]$OutputRoot = (Join-Path $PSScriptRoot "..\..\docs\verification\T07202\actual"),
    [string]$Serial = "",
    [string]$Profiles = "1080x2340,390x844,360x800",
    [string]$AdbPath = "",
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$GradleUserHome = $env:GRADLE_USER_HOME,
    [int]$ExpectedScreenshots = 15,
    [switch]$Build,
    [switch]$Install
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$androidRoot = Join-Path $repoRoot "apps\android"
$apk = Join-Path $androidRoot "app\build\outputs\apk\debug\app-debug.apk"
$testApk = Join-Path $androidRoot "app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk"
$runner = "com.morningbrief.app.debug.test/androidx.test.runner.AndroidJUnitRunner"
$testClass = "com.morningbrief.app.VisualMatrixCaptureTest"
$remoteRoot = "/sdcard/Android/data/com.morningbrief.app.debug/files/visual-matrix"

function Resolve-Adb {
    param([string]$Explicit)

    $candidates = @()
    if ($Explicit) { $candidates += $Explicit }
    if ($env:ANDROID_HOME) { $candidates += (Join-Path $env:ANDROID_HOME "platform-tools\adb.exe") }
    if ($env:ANDROID_SDK_ROOT) { $candidates += (Join-Path $env:ANDROID_SDK_ROOT "platform-tools\adb.exe") }
    $command = Get-Command adb -ErrorAction SilentlyContinue
    if ($command) { $candidates += $command.Source }

    foreach ($candidate in $candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) {
            return (Resolve-Path -LiteralPath $candidate).Path
        }
    }
    throw "adb not found. Pass -AdbPath or set ANDROID_HOME / ANDROID_SDK_ROOT."
}

function Resolve-Serial {
    param([string]$Requested)

    if ($Requested) {
        $state = (& $adb -s $Requested get-state 2>$null | Out-String).Trim()
        if ($LASTEXITCODE -ne 0 -or $state -ne "device") {
            throw "adb device not available: $Requested (state=$state)"
        }
        return $Requested
    }

    $deviceLines = @(& $adb devices | Where-Object { $_ -match '^\S+\s+device$' })
    $devices = @($deviceLines | ForEach-Object { ($_ -split '\s+')[0] })
    if ($devices.Count -eq 0) { throw "No adb device connected. Pass -Serial or start an emulator/device." }
    if ($devices.Count -gt 1) {
        throw "Multiple adb devices connected ($($devices -join ', ')). Pass -Serial explicitly."
    }
    return $devices[0]
}

$adb = Resolve-Adb -Explicit $AdbPath
$Serial = Resolve-Serial -Requested $Serial

$profilesToCapture = @(
    @{ Name = "1080x2340"; Size = "1080x2340"; Density = 440 },
    @{ Name = "390x844"; Size = "1073x2321"; Density = 440 },
    @{ Name = "360x800"; Size = "1080x2400"; Density = 480 }
) | Where-Object { $Profiles.Split(",").Trim() -contains $_.Name }

if (-not $profilesToCapture) { throw "No matching profiles in: $Profiles" }

if ($Build) {
    if ($JdkHome) {
        if (-not (Test-Path -LiteralPath $JdkHome)) { throw "JDK not found: $JdkHome" }
        $env:JAVA_HOME = (Resolve-Path -LiteralPath $JdkHome).Path
    } else {
        Write-Warning "JAVA_HOME is not set; Gradle will use the JDK found on PATH."
    }
    if ($GradleUserHome) { $env:GRADLE_USER_HOME = $GradleUserHome }
    Push-Location $androidRoot
    try {
        & .\gradlew.bat :app:assembleDebug :app:assembleDebugAndroidTest --offline
        if ($LASTEXITCODE -ne 0) { throw "Gradle build failed" }
    } finally {
        Pop-Location
    }
}

if ($Install) {
    foreach ($artifact in @($apk, $testApk)) {
        if (-not (Test-Path -LiteralPath $artifact)) { throw "APK not found: $artifact" }
    }
    & $adb -s $Serial install -r $apk
    if ($LASTEXITCODE -ne 0) { throw "Failed to install app APK" }
    & $adb -s $Serial install -r $testApk
    if ($LASTEXITCODE -ne 0) { throw "Failed to install test APK" }
}

# 系统全屏确认只弹一次，测试自己隐藏系统栏；这里提前关掉提示，避免遮住截图。
& $adb -s $Serial shell settings put secure immersive_mode_confirmations confirmed | Out-Null
& $adb -s $Serial shell settings put global policy_control immersive.full=* | Out-Null

# 测试期间关闭动画，避免同一次截图的中间帧差异；采集后恢复。
$originalAnimator = (& $adb -s $Serial shell settings get global animator_duration_scale).Trim()
$originalWindowAnim = (& $adb -s $Serial shell settings get global window_animation_scale).Trim()
$originalTransitionAnim = (& $adb -s $Serial shell settings get global transition_animation_scale).Trim()
& $adb -s $Serial shell settings put global window_animation_scale 0 | Out-Null
& $adb -s $Serial shell settings put global transition_animation_scale 0 | Out-Null
& $adb -s $Serial shell settings put global animator_duration_scale 0 | Out-Null

$sizeLines = @(& $adb -s $Serial shell wm size)
$densityLines = @(& $adb -s $Serial shell wm density)
$originalSize = ($sizeLines | Where-Object { $_ -match '^Physical size:' } | Select-Object -First 1).Trim()
$originalDensity = ($densityLines | Where-Object { $_ -match '^Physical density:' } | Select-Object -First 1).Trim()
$overrideSize = ($sizeLines | Where-Object { $_ -match '^Override size:' } | Select-Object -First 1)
$overrideDensity = ($densityLines | Where-Object { $_ -match '^Override density:' } | Select-Object -First 1)
Write-Host "Device: $Serial; original $originalSize / $originalDensity"

$failures = @()
try {
    foreach ($profileSpec in $profilesToCapture) {
        Write-Host "==> $($profileSpec.Name): $($profileSpec.Size) @ $($profileSpec.Density)dpi"
        & $adb -s $Serial shell wm size $profileSpec.Size | Out-Null
        & $adb -s $Serial shell wm density $profileSpec.Density | Out-Null
        Start-Sleep -Seconds 3

        foreach ($theme in @("light", "dark")) {
            $relative = "$($profileSpec.Name)/$theme"
            $profileDir = Join-Path $OutputRoot $profileSpec.Name
            $localDir = Join-Path $profileDir $theme
            if (Test-Path $localDir) { Remove-Item -Recurse -Force $localDir }
            New-Item -ItemType Directory -Force -Path $profileDir | Out-Null
            & $adb -s $Serial shell rm -rf "$remoteRoot/$relative" | Out-Null

            foreach ($method in @("capturePages", "captureStates")) {
                $instrumentOutput = & $adb -s $Serial shell am instrument -w `
                    -e class "$testClass#$method" `
                    -e matrixProfile $profileSpec.Name `
                    -e matrixTheme $theme `
                    $runner 2>&1
                $instrumentText = ($instrumentOutput | Out-String)
                if ($instrumentText -match "FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed") {
                    $failures += "$relative/$method instrument failed`n$instrumentText"
                    continue
                }
                if ($instrumentText -notmatch "OK \(1 test\)") {
                    $failures += "$relative/$method did not report OK`n$instrumentText"
                }
            }

            & $adb -s $Serial pull "$remoteRoot/$relative" $profileDir | Out-Null
            if ($LASTEXITCODE -ne 0) {
                $failures += "$relative pull failed"
                continue
            }
            $count = @(Get-ChildItem $localDir -Filter *.png -File).Count
            Write-Host "    $theme -> $count screenshots"
            if ($ExpectedScreenshots -gt 0 -and $count -ne $ExpectedScreenshots) {
                $failures += "$relative expected $ExpectedScreenshots screenshots, got $count"
            }
        }
    }
} finally {
    if ($overrideSize) {
        $restoreSize = ($overrideSize -replace '^Override size:\s*', '').Trim()
        & $adb -s $Serial shell wm size $restoreSize | Out-Null
    } else {
        & $adb -s $Serial shell wm size reset | Out-Null
    }
    if ($overrideDensity) {
        $restoreDensity = ($overrideDensity -replace '^Override density:\s*', '').Trim()
        & $adb -s $Serial shell wm density $restoreDensity | Out-Null
    } else {
        & $adb -s $Serial shell wm density reset | Out-Null
    }
    & $adb -s $Serial shell settings put global window_animation_scale $originalWindowAnim | Out-Null
    & $adb -s $Serial shell settings put global transition_animation_scale $originalTransitionAnim | Out-Null
    & $adb -s $Serial shell settings put global animator_duration_scale $originalAnimator | Out-Null
    Write-Host "Restored display override and animation scales"
}

if ($failures.Count -gt 0) {
    $failures | ForEach-Object { Write-Error $_ }
    exit 1
}
Write-Host "Capture complete: $OutputRoot"
