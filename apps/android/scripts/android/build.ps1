[CmdletBinding()]
param(
    [switch]$Release,
    [string]$Flavor = 'prod',
    [switch]$SkipTests,
    [switch]$Patch,
    [string]$VersionPatch = '',
    [switch]$Bundle,
    [string]$KeystoreFile = '',
    [string]$KeystorePassword = '',
    [string]$KeyAlias = '',
    [string]$KeyPassword = '',
    [switch]$Online,
    # lint 31.x 的 lifecycle 检测器与 Kotlin 2.0 分析 API 不兼容时会崩溃；
    # 该开关仅用于绕过崩溃，不改变打包与签名校验，关闭后需补齐 lint 门禁。
    [switch]$SkipLintVital
)

$ErrorActionPreference = 'Stop'
$ExitPrecheck = 1
$ExitBuild = 2
$ExitVerify = 3

function Fail([int]$Code, [string]$Message) {
    Write-Host "ERROR: $Message" -ForegroundColor Red
    exit $Code
}
function Info([string]$Message) {
    Write-Host "[build] $Message"
}
# Windows PowerShell 5.1 在 ErrorActionPreference=Stop 时会把原生命令的 stderr
# 当成终止错误；java -version、gradlew、aapt 都会正常写 stderr，这里临时放宽，
# 退出码仍由调用方显式检查。
function Invoke-Native {
    param([scriptblock]$Block)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $Block
    }
    finally {
        $ErrorActionPreference = $previous
    }
}
function Read-PatchState {
    param([string]$Path)
    if (Test-Path -LiteralPath $Path) {
        return (Get-Content -LiteralPath $Path -Raw).Trim()
    }
    return $null
}
function Convert-PatchToCode([string]$Value) {
    if ($Value -match '^(\d{8})-(\d{3})$') {
        return ([int]$Matches[1].Substring(2) * 1000 + [int]$Matches[2])
    }
    return $null
}

$AndroidRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
Set-Location -LiteralPath $AndroidRoot

Info "工作目录：$AndroidRoot"
if (-not (Test-Path -LiteralPath (Join-Path $AndroidRoot 'gradlew.bat'))) {
    Fail $ExitPrecheck '缺少 gradlew.bat，请在 apps/android 工程根目录执行。'
}
if (-not $env:JAVA_HOME) {
    Fail $ExitPrecheck 'JAVA_HOME 未设置，需要 JDK 17。'
}
$javaHome = $env:JAVA_HOME.Trim('"')
$javaExe = Join-Path $javaHome 'bin\java.exe'
if (-not (Test-Path -LiteralPath $javaExe)) {
    Fail $ExitPrecheck "JAVA_HOME 下找不到 java.exe：$javaExe"
}
$javaVersion = Invoke-Native { & $javaExe -version 2>&1 | Out-String }
if ($javaVersion -notmatch 'version "17\.') {
    Fail $ExitPrecheck "需要 JDK 17，当前为：$($javaVersion.Trim())"
}
$env:JAVA_HOME = $javaHome

$Sdk = $env:ANDROID_HOME
if (-not $Sdk) { $Sdk = $env:ANDROID_SDK_ROOT }
$localProperties = Join-Path $AndroidRoot 'local.properties'
if (-not $Sdk -and (Test-Path -LiteralPath $localProperties)) {
    $sdkLine = Get-Content -LiteralPath $localProperties |
        Where-Object { $_ -match '^sdk\.dir=' } |
        Select-Object -First 1
    if ($sdkLine) {
        $Sdk = $sdkLine.Substring('sdk.dir='.Length).Trim().Replace('\\', '\').Replace('\:', ':')
    }
}
if (-not $Sdk) {
    Fail $ExitPrecheck '未找到 Android SDK：请设置 ANDROID_HOME/ANDROID_SDK_ROOT 或 local.properties 的 sdk.dir。'
}
$Sdk = $Sdk.TrimEnd('\')
$env:ANDROID_HOME = $Sdk
$env:ANDROID_SDK_ROOT = $Sdk
$platformJar = Join-Path $Sdk 'platforms\android-35\android.jar'
$buildTools = Join-Path $Sdk 'build-tools\35.0.0'
$aapt = Join-Path $buildTools 'aapt.exe'
if (-not (Test-Path -LiteralPath $platformJar)) {
    Fail $ExitPrecheck "缺少 Android 35 platform：$platformJar"
}
if (-not (Test-Path -LiteralPath $aapt)) {
    Fail $ExitPrecheck "缺少 build-tools 35.0.0 / aapt：$aapt"
}
if ($Flavor -notin @('dev', 'prod')) {
    Fail $ExitPrecheck "Flavor 只支持 dev/prod，当前为 $Flavor。"
}
if ($Bundle -and -not $Release) {
    Fail $ExitPrecheck '-Bundle 只能与 -Release 一起使用。'
}
if ($Patch -and $VersionPatch) {
    Fail $ExitPrecheck '-Patch 与 -VersionPatch 互斥。'
}
if ($VersionPatch -and $VersionPatch -notmatch '^\d{8}-\d{3}$') {
    Fail $ExitPrecheck "VersionPatch 必须匹配 YYYYMMDD-NNN，当前为 $VersionPatch。"
}

$patchFile = Join-Path $AndroidRoot '.build-state\patch.txt'
$sequenceFile = Join-Path $AndroidRoot '.build-state\patch-sequence.json'
$statePatch = Read-PatchState -Path $patchFile
$patchId = $null
if ($VersionPatch) {
    $patchId = $VersionPatch
}
elseif ($Patch) {
    $today = Get-Date -Format 'yyyyMMdd'
    $sequence = 1
    if ($statePatch -and $statePatch -match "^$today-(\d{3})$") {
        $sequence = [int]$Matches[1] + 1
        if ($sequence -gt 999) {
            Fail $ExitPrecheck "当天补丁序号已用尽：$statePatch"
        }
    }
    $patchId = '{0}-{1:D3}' -f $today, $sequence
}

$baseVersion = '1.0.0'
$expectedVersionName = if ($patchId) { "$baseVersion-$patchId" } else { $baseVersion }
if (-not $Release) { $expectedVersionName = "$expectedVersionName-debug" }
if ($Release -and -not $patchId -and -not $statePatch) {
    Fail $ExitPrecheck 'Release 构建必须显式指定 -Patch 或 -VersionPatch；禁止回退到 yyMMdd999（会跳号，且无法被后续补丁覆盖）。'
}
$expectedVersionCode = if ($patchId) { Convert-PatchToCode $patchId }
elseif ($statePatch) { Convert-PatchToCode $statePatch }
else { [int]((Get-Date).ToString('yyMMdd')) * 1000 + 999 }
if (-not $expectedVersionCode) {
    Fail $ExitPrecheck '无法计算 versionCode。'
}

$variant = if ($Release) { 'Release' } else { 'Debug' }
$variantLower = $variant.ToLower()
$gradleArgs = @()
$gradleTasks = @(":app:assemble$variant")
if (-not $SkipTests) { $gradleTasks = @(":app:test${variant}UnitTest", ":app:lint$variant") + $gradleTasks }
if ($Bundle) { $gradleTasks += ':app:bundleRelease' }
$gradleArgs += $gradleTasks
$gradleArgs += '--console=plain'
if (-not $Online) { $gradleArgs += '--offline' }
if ($SkipLintVital) {
    Info '警告：跳过 lintVital（lint 工具链崩溃绕过），发布前需在 CI 补齐 lint 门禁。'
    $gradleArgs += '-x', 'lintVitalAnalyzeRelease', '-x', 'lintVitalReportRelease', '-x', 'lintVitalRelease'
}
if ($patchId) { $gradleArgs += "-PversionPatch=$patchId" }

$releaseUnsigned = $false
if ($Release) {
    if ($KeystoreFile) {
        $resolvedKeystore = (Resolve-Path -LiteralPath $KeystoreFile -ErrorAction SilentlyContinue).Path
        if (-not $resolvedKeystore) {
            Fail $ExitPrecheck "签名文件不存在：$KeystoreFile"
        }
        if (-not $KeystorePassword -or -not $KeyAlias) {
            Fail $ExitPrecheck '指定 KeystoreFile 时必须同时提供 KeystorePassword 与 KeyAlias。'
        }
        $gradleArgs += "-PkeystoreFile=$resolvedKeystore"
        $gradleArgs += "-PkeystorePassword=$KeystorePassword"
        $gradleArgs += "-PkeyAlias=$KeyAlias"
        if ($KeyPassword) { $gradleArgs += "-PkeyPassword=$KeyPassword" }
        Info 'Release 使用显式签名配置。'
    }
    else {
        $releaseUnsigned = $true
        Write-Host '[build] 警告：未提供 release 签名，产物为 unsigned；正式发布请使用 release.ps1 或传入签名参数。' -ForegroundColor Yellow
    }
}

Info "构建：variant=$variant, flavor=$Flavor, patch=$(if ($patchId) { $patchId } else { '-' }), versionCode=$expectedVersionCode"
$maskedArgs = $gradleArgs | ForEach-Object {
    if ($_ -match '^(-P(keystorePassword|keyPassword)=).+$') { "$($Matches[1])******" } else { $_ }
}
Info "执行：gradlew $($maskedArgs -join ' ')"
Invoke-Native { & (Join-Path $AndroidRoot 'gradlew.bat') @gradleArgs }
$buildExit = $LASTEXITCODE
if ($buildExit -ne 0) {
    Fail $ExitBuild "Gradle 构建失败，退出码 $buildExit。"
}

$apkDir = Join-Path $AndroidRoot "app\build\outputs\apk\$variantLower"
$apk = Get-ChildItem -LiteralPath $apkDir -Filter '*.apk' -File -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
if (-not $apk) {
    Fail $ExitVerify "未找到 APK：$apkDir"
}

$aaptOutput = Invoke-Native { & $aapt dump badging $apk.FullName 2>&1 | Out-String }
if ($LASTEXITCODE -ne 0) {
    Fail $ExitVerify "aapt dump badging 失败：$($aaptOutput.Trim())"
}
if ($aaptOutput -notmatch "package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'") {
    Fail $ExitVerify '无法解析 aapt package 信息。'
}
$actualPackage = $Matches[1]
$actualVersionCode = [int]$Matches[2]
$actualVersionName = $Matches[3]
$expectedPackage = if ($Release) { 'com.morningbrief.app' } else { 'com.morningbrief.app.debug' }

if ($actualPackage -ne $expectedPackage) {
    Fail $ExitVerify "包名不一致：期望 $expectedPackage，实际 $actualPackage"
}
if ($actualVersionName -ne $expectedVersionName) {
    Fail $ExitVerify "versionName 不一致：期望 $expectedVersionName，实际 $actualVersionName"
}
if ($actualVersionCode -ne $expectedVersionCode) {
    Fail $ExitVerify "versionCode 不一致：期望 $expectedVersionCode，实际 $actualVersionCode"
}
if ($aaptOutput -notmatch "sdkVersion:'26'") {
    Fail $ExitVerify "minSdk 不是 26：$($aaptOutput -split "`n" | Select-String 'sdkVersion').Line"
}
if ($aaptOutput -notmatch "targetSdkVersion:'35'") {
    Fail $ExitVerify "targetSdk 不是 35：$($aaptOutput -split "`n" | Select-String 'targetSdkVersion').Line"
}

$outDir = Join-Path $AndroidRoot "release\$variantLower"
New-Item -ItemType Directory -Path $outDir -Force | Out-Null
$outName = "MorningBrief-$actualVersionName-universal-$variantLower.apk"
$destination = Join-Path $outDir $outName
$tempDestination = "$destination.tmp"
Copy-Item -LiteralPath $apk.FullName -Destination $tempDestination -Force
Move-Item -LiteralPath $tempDestination -Destination $destination -Force

$verifyScript = Join-Path $PSScriptRoot 'verify-apk.ps1'
$verifyArgs = @{
    Apk = $destination
    ExpectedVersionName = $actualVersionName
    ExpectedVersionCode = $actualVersionCode
    ExpectedPackageName = $actualPackage
    AllowUnsigned = $releaseUnsigned
}
Invoke-Native { & $verifyScript @verifyArgs }
$verifyExit = $LASTEXITCODE
if ($verifyExit -ne 0) {
    Remove-Item -LiteralPath $destination -Force -ErrorAction SilentlyContinue
    Fail $ExitVerify "APK 校验失败，退出码 $verifyExit。"
}

$hash = (Get-FileHash -LiteralPath $destination -Algorithm SHA256).Hash.ToLowerInvariant()
$gitSha = (& git -C $AndroidRoot rev-parse HEAD 2>$null)
$buildTime = (Get-Date).ToString('o')
$info = [ordered]@{
    schemaVersion = 1
    variant = $variantLower
    flavor = $Flavor
    packageName = $actualPackage
    versionName = $actualVersionName
    versionCode = $actualVersionCode
    patch = $patchId
    gitSha = $gitSha
    buildTime = $buildTime
    apk = $outName
    sha256 = $hash
    sizeBytes = (Get-Item -LiteralPath $destination).Length
    signed = -not $releaseUnsigned
}
$info | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $outDir 'build-info.json') -Encoding utf8

if ($Patch -and $patchId) {
    New-Item -ItemType Directory -Path (Split-Path -Parent $patchFile) -Force | Out-Null
    Set-Content -LiteralPath $patchFile -Value $patchId -Encoding utf8
    $history = @()
    if (Test-Path -LiteralPath $sequenceFile) {
        try {
            $old = Get-Content -LiteralPath $sequenceFile -Raw | ConvertFrom-Json
            if ($old.history) { $history = @($old.history) }
        }
        catch { }
    }
    $history += [ordered]@{
        patch = $patchId
        versionCode = $actualVersionCode
        builtAt = $buildTime
        gitSha = $gitSha
    }
    [ordered]@{ current = $patchId; history = $history } |
        ConvertTo-Json -Depth 5 |
        Set-Content -LiteralPath $sequenceFile -Encoding utf8
}

Info "产物：$destination"
Info "SHA-256：$hash"
Info "版本回读：versionName=$actualVersionName, versionCode=$actualVersionCode, package=$actualPackage"
exit 0
