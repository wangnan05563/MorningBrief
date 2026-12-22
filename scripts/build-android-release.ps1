#requires -Version 5.1
<#
.SYNOPSIS
    一键发布的 Android 段：构建签名 release APK/AAB，落到仓库根 release\ 供发布脚本上传。

.DESCRIPTION
    被 scripts\一键发布.bat 的第 3 步调用，也可单独执行。

    做四件事：
      1) 解析版本：把桌面版的 1.0.YYYYMMDD.NNN 映射成 Android 的 patch YYYYMMDD-NNN
         （versionName=1.0.0-<patch>，versionCode=yyMMdd*1000+NNN，与 apps/android
         的 build.gradle.kts 约定一致）
      2) 定位 JDK 17 与 Android SDK：本机在 D:\Tools\Android\jdk17 / D:\Tools\Android\sdk；
         也接受 JAVA_HOME / ANDROID_HOME / ANDROID_SDK_ROOT / local.properties
      3) 调用 apps\android\scripts\android\build.ps1 -Release -Bundle 完成签名构建、
         aapt 回读校验（包名/versionName/versionCode/minSdk/targetSdk）
      4) 把 APK/AAB 复制为 release\MorningBrief-Android-v<VER>.apk/.aab，
         附 SHA-256 清单，并用 apksigner 复核签名

    签名材料只从以下位置读取，绝不打印密码：
      - 参数 -KeystoreFile/-KeystorePassword/-KeyAlias/-KeyPassword
      - 环境变量 MORNINGBRIEF_KEYSTORE_FILE/_PASSWORD/_ALIAS/_KEY_PASSWORD
      - 仓库外 D:\Tools\Android\keys\morningbrief-release.properties（首选）
      - 仓库外 D:\tools\keys\morningbrief-release.properties
        （键名 storeFile/storePassword/keyAlias/keyPassword）
      - 旧位置 E:\Android\keys\morningbrief-release.properties（迁移前的兼容回退）

.PARAMETER Version
    桌面发布版本，形如 1.0.20261204.001，必填。

.PARAMETER SkipBuild
    复用已有产物（apps\android\release\release 下的同名 APK 与 bundle 输出），不跑 Gradle。

.PARAMETER DryRun
    只打印计划：JDK/SDK/签名来源/任务/目标路径，不构建、不写文件，退出码 0。

.PARAMETER RunTests
    额外执行 :app:testReleaseUnitTest 与 :app:lintRelease。默认不跑：一键发布只做打包，
    单测与 Lint 由 CI / 本地门禁负责（离线缓存缺 room-testing 时也会阻断打包）。

.PARAMETER Online
    去掉 Gradle --offline（默认离线，依赖已在本地缓存）。

.EXAMPLE
    .\build-android-release.ps1 -Version 1.0.20261204.001 -DryRun

.EXAMPLE
    .\build-android-release.ps1 -Version 1.0.20261204.001
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Version,

    [string]$OutDir = '',

    [switch]$SkipBuild,
    [switch]$DryRun,
    [switch]$RunTests,
    [switch]$Online,

    [string]$JavaHome = '',
    [string]$KeystoreFile = '',
    [string]$KeystorePassword = '',
    [string]$KeyAlias = '',
    [string]$KeyPassword = '',
    [switch]$SkipLintVital
)

$ErrorActionPreference = 'Stop'

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Info([string]$Message) {
    Write-Host "[android] $Message"
}

function Write-Warn([string]$Message) {
    Write-Host "[warn] $Message" -ForegroundColor Yellow
}

function Fail([string]$Message) {
    Write-Host "[FAIL] $Message" -ForegroundColor Red
    exit 1
}

$ScriptDir = $PSScriptRoot
$RepoRoot = (Resolve-Path (Join-Path $ScriptDir '..')).Path
$AndroidRoot = Join-Path $RepoRoot 'apps\android'
$BuildScript = Join-Path $AndroidRoot 'scripts\android\build.ps1'
if (-not $OutDir) { $OutDir = Join-Path $RepoRoot 'release' }

# ---------- 1) 版本映射 ----------
if ($Version -match '^\d+\.\d+\.(\d{8})\.(\d{3})$') {
    $Patch = '{0}-{1}' -f $Matches[1], $Matches[2]
}
else {
    Fail "版本号格式不支持：$Version（期望 MAJOR.MINOR.YYYYMMDD.NNN，例如 1.0.20261204.001）"
}
$VersionName = "1.0.0-$Patch"
$VersionCode = [int]($Matches[1].Substring(2)) * 1000 + [int]$Matches[2]
Write-Info "版本映射：$Version -> patch=$Patch versionName=$VersionName versionCode=$VersionCode"

$ApkOutName = "MorningBrief-Android-v$Version.apk"
$AabOutName = "MorningBrief-Android-v$Version.aab"
$ShaOutName = "MorningBrief-Android-v$Version.sha256"
$ApkOut = Join-Path $OutDir $ApkOutName
$AabOut = Join-Path $OutDir $AabOutName
$ShaOut = Join-Path $OutDir $ShaOutName

# ---------- 2) JDK 17 ----------
function Test-Jdk17([string]$Root) {
    if (-not $Root) { return $false }
    $java = Join-Path $Root.Trim('"').TrimEnd('\') 'bin\java.exe'
    if (-not (Test-Path -LiteralPath $java)) { return $false }
    # java -version 固定写 stderr；5.1 在 EAP=Stop 下会把 stderr 当终止错误，先降级再采集
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $ver = (& $java -version 2>&1 | Out-String) } finally { $ErrorActionPreference = $prev }
    return ($ver -match 'version "17\.')
}

$resolvedJdk = ''
$candidates = @()
if ($JavaHome) { $candidates += $JavaHome }
if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
if (Test-Path -LiteralPath 'D:\Tools\Android\jdk17') {
    $candidates += @(Get-ChildItem -LiteralPath 'D:\Tools\Android\jdk17' -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '^jdk-17' } |
        Sort-Object Name -Descending |
        Select-Object -ExpandProperty FullName)
    if (Test-Path -LiteralPath 'D:\Tools\Android\jdk17\bin\java.exe') { $candidates += 'D:\Tools\Android\jdk17' }
}
# 兼容本机按发行版/版本号目录安装的 JDK 17（如 D:\tools\Java\zulu17.*），
# 避免 JAVA_HOME 指向其他 JDK 时一键发布在 Android 步骤才失败。
foreach ($jdkRoot in @('D:\tools\Java', 'D:\Tools\Java', 'C:\Program Files\Java', 'C:\Program Files\Eclipse Adoptium')) {
    if (-not (Test-Path -LiteralPath $jdkRoot)) { continue }
    $candidates += @(Get-ChildItem -LiteralPath $jdkRoot -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '17' } |
        Sort-Object Name -Descending |
        Select-Object -ExpandProperty FullName)
}
foreach ($candidate in $candidates) {
    if (Test-Jdk17 $candidate) { $resolvedJdk = $candidate.Trim('"').TrimEnd('\'); break }
}
if (-not $resolvedJdk) {
    Fail '未找到 JDK 17：请用 -JavaHome 指定，或把 JAVA_HOME 指向 JDK 17，或安装到 D:\Tools\Android\jdk17。'
}
Write-Info "JDK 17：$resolvedJdk"

# ---------- 3) Android SDK ----------
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
$localProperties = Join-Path $AndroidRoot 'local.properties'
if (-not $sdk -and (Test-Path -LiteralPath $localProperties)) {
    $sdkLine = Get-Content -LiteralPath $localProperties |
        Where-Object { $_ -match '^sdk\.dir=' } |
        Select-Object -First 1
    if ($sdkLine) {
        $sdk = $sdkLine.Substring('sdk.dir='.Length).Trim().Replace('\\', '\').Replace('\:', ':')
    }
}
if (-not $sdk -and (Test-Path -LiteralPath 'D:\Tools\Android\sdk')) { $sdk = 'D:\Tools\Android\sdk' }
if (-not $sdk) { Fail '未找到 Android SDK：请设置 ANDROID_HOME/ANDROID_SDK_ROOT 或 local.properties 的 sdk.dir。' }
$sdk = $sdk.TrimEnd('\')
Write-Info "Android SDK：$sdk"

$buildToolsRoot = Join-Path $sdk 'build-tools'
$buildTools = ''
if (Test-Path -LiteralPath $buildToolsRoot) {
    $buildTools = @(Get-ChildItem -LiteralPath $buildToolsRoot -Directory -ErrorAction SilentlyContinue |
        Sort-Object { [version]($_.Name -replace '[^0-9.]', '') } -Descending |
        Select-Object -First 1 -ExpandProperty FullName)
}
$aapt = if ($buildTools) { Join-Path $buildTools 'aapt.exe' } else { '' }
$apksigner = if ($buildTools) { Join-Path $buildTools 'apksigner.bat' } else { '' }
if (-not $aapt -or -not (Test-Path -LiteralPath $aapt)) {
    Fail "缺少 build-tools/aapt.exe（$buildToolsRoot）"
}
Write-Info "Build tools：$buildTools"

# ---------- 4) 签名材料 ----------
function Read-PropsFile([string]$Path) {
    $map = @{}
    if (-not (Test-Path -LiteralPath $Path)) { return $map }
    foreach ($line in (Get-Content -LiteralPath $Path -Encoding utf8)) {
        if ($line -match '^\s*([^#=:]+?)\s*[=:]\s*(.*)$') {
            $map[$Matches[1].Trim()] = $Matches[2].Trim()
        }
    }
    return $map
}

$propsCandidates = @(
    'D:\Tools\Android\keys\morningbrief-release.properties',
    'D:\tools\keys\morningbrief-release.properties',
    'E:\Android\keys\morningbrief-release.properties'
)
$propsPath = $propsCandidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if (-not $propsPath) { $propsPath = $propsCandidates[0] }
$props = Read-PropsFile $propsPath

if (-not $KeystoreFile) {
    if ($env:MORNINGBRIEF_KEYSTORE_FILE) { $KeystoreFile = $env:MORNINGBRIEF_KEYSTORE_FILE }
    elseif ($props['storeFile']) { $KeystoreFile = $props['storeFile'] }
}
if (-not $KeystorePassword) {
    if ($env:MORNINGBRIEF_KEYSTORE_PASSWORD) { $KeystorePassword = $env:MORNINGBRIEF_KEYSTORE_PASSWORD }
    elseif ($props['storePassword']) { $KeystorePassword = $props['storePassword'] }
}
if (-not $KeyAlias) {
    if ($env:MORNINGBRIEF_KEY_ALIAS) { $KeyAlias = $env:MORNINGBRIEF_KEY_ALIAS }
    elseif ($props['keyAlias']) { $KeyAlias = $props['keyAlias'] }
}
if (-not $KeyPassword) {
    if ($env:MORNINGBRIEF_KEY_PASSWORD) { $KeyPassword = $env:MORNINGBRIEF_KEY_PASSWORD }
    elseif ($props['keyPassword']) { $KeyPassword = $props['keyPassword'] }
}

if (-not $KeystoreFile -or -not $KeystorePassword -or -not $KeyAlias) {
    Fail "缺少 release 签名：请提供 -KeystoreFile/-KeystorePassword/-KeyAlias，或配置 $propsPath。"
}
$keystoreFull = $KeystoreFile
if (-not [System.IO.Path]::IsPathRooted($keystoreFull)) {
    $keystoreFull = Join-Path $RepoRoot $keystoreFull
}
if (-not (Test-Path -LiteralPath $keystoreFull)) {
    Fail "签名文件不存在：$keystoreFull"
}
Write-Info "签名：$keystoreFull（alias=$KeyAlias，密码不打印）"

# ---------- 5) DryRun 计划 ----------
$apkSource = Join-Path $AndroidRoot "release\release\MorningBrief-$VersionName-universal-release.apk"
$aabSource = Join-Path $AndroidRoot 'app\build\outputs\bundle\release\app-release.aab'

if ($DryRun) {
    Write-Step 'DRY-RUN 计划'
    Write-Host ("  {0,-14} {1}" -f 'Version', $Version)
    Write-Host ("  {0,-14} {1}" -f 'Patch', $Patch)
    Write-Host ("  {0,-14} {1}" -f 'VersionName', $VersionName)
    Write-Host ("  {0,-14} {1}" -f 'VersionCode', $VersionCode)
    Write-Host ("  {0,-14} {1}" -f 'JDK17', $resolvedJdk)
    Write-Host ("  {0,-14} {1}" -f 'SDK', $sdk)
    Write-Host ("  {0,-14} {1}" -f 'Keystore', $keystoreFull)
    if ($SkipBuild) {
        Write-Host ("  {0,-14} {1}" -f 'Build', 'skipped (-SkipBuild)')
    }
    else {
        $tasks = if ($RunTests) { ':app:testReleaseUnitTest :app:lintRelease :app:assembleRelease :app:bundleRelease' }
                 else { ':app:assembleRelease :app:bundleRelease' }
        Write-Host ("  {0,-14} {1}" -f 'Gradle', $tasks)
    }
    Write-Host ("  {0,-14} {1}" -f 'APK', $ApkOut)
    Write-Host ("  {0,-14} {1}" -f 'AAB', $AabOut)
    Write-Host '  (no build, no file written)'
    exit 0
}

# ---------- 6) 构建 ----------
$env:JAVA_HOME = $resolvedJdk
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk

if ($SkipBuild) {
    Write-Step '复用已有产物（-SkipBuild）'
}
else {
    Write-Step '构建签名 release APK + AAB'
    if (-not (Test-Path -LiteralPath $BuildScript)) { Fail "缺少构建脚本：$BuildScript" }
    $buildArgs = @{
        Release        = $true
        Bundle         = $true
        VersionPatch   = $Patch
        KeystoreFile   = $keystoreFull
        KeystorePassword = $KeystorePassword
        KeyAlias       = $KeyAlias
    }
    if ($KeyPassword) { $buildArgs['KeyPassword'] = $KeyPassword }
    if (-not $RunTests) { $buildArgs['SkipTests'] = $true }
    if ($Online) { $buildArgs['Online'] = $true }
    if ($SkipLintVital) { $buildArgs['SkipLintVital'] = $true }

    # apps/android/scripts/android/build.ps1 是无 BOM 的 UTF-8：Windows PowerShell 5.1 会按
    # GBK 解码导致中文行解析失败，PWSh 7 才按 UTF-8 读。故优先用 pwsh 7 调用。
    $pwshExe = (Get-Command pwsh.exe -ErrorAction SilentlyContinue).Source
    if ($pwshExe) {
        $cli = @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $BuildScript, '-Release', '-Bundle',
            '-VersionPatch', $Patch, '-KeystoreFile', $keystoreFull,
            '-KeystorePassword', $KeystorePassword, '-KeyAlias', $KeyAlias)
        if ($KeyPassword) { $cli += @('-KeyPassword', $KeyPassword) }
        if (-not $RunTests) { $cli += '-SkipTests' }
        if ($Online) { $cli += '-Online' }
        if ($SkipLintVital) { $cli += '-SkipLintVital' }
        & $pwshExe @cli
    }
    else {
        Write-Warn '未找到 pwsh 7，回退 Windows PowerShell 执行 build.ps1（可能因编码失败）'
        & $BuildScript @buildArgs
    }
    if ($LASTEXITCODE -ne 0) { Fail "Gradle 构建失败，退出码 $LASTEXITCODE" }
}

if (-not (Test-Path -LiteralPath $apkSource)) {
    Fail "未找到 APK：$apkSource（先跑一次完整构建，或确认 -Version 与已构建版本一致）"
}
if (-not (Test-Path -LiteralPath $aabSource)) {
    Fail "未找到 AAB：$aabSource"
}

# ---------- 7) aapt 回读 + apksigner 复核 ----------
Write-Step '校验产物'
$prevEap = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try { $aaptOut = (& $aapt dump badging $apkSource 2>&1 | Out-String) } finally { $ErrorActionPreference = $prevEap }
if ($LASTEXITCODE -ne 0) { Fail "aapt dump badging 失败：$($aaptOut.Trim())" }
if ($aaptOut -notmatch "package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'") {
    Fail '无法解析 aapt package 信息'
}
$pkg, $code, $name = $Matches[1], $Matches[2], $Matches[3]
if ($pkg -ne 'com.morningbrief.app') { Fail "包名不一致：$pkg" }
if ($name -ne $VersionName) { Fail "versionName 不一致：期望 $VersionName，实际 $name" }
if ([int]$code -ne $VersionCode) { Fail "versionCode 不一致：期望 $VersionCode，实际 $code" }
Write-Info "aapt：package=$pkg versionName=$name versionCode=$code"

if (Test-Path -LiteralPath $apksigner) {
    $prevEap2 = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $sigOut = (& $apksigner verify --print-certs $apkSource 2>&1 | Out-String) } finally { $ErrorActionPreference = $prevEap2 }
    if ($LASTEXITCODE -ne 0) { Fail "apksigner verify 失败：$($sigOut.Trim())" }
    if ($sigOut -match 'CN=Android Debug') { Fail '拒绝发布：APK 使用 debug 证书签名' }
    $shaLine = ($sigOut -split "`n" | Where-Object { $_ -match 'SHA-256 digest' } | Select-Object -First 1)
    Write-Info ("apksigner：签名有效{0}" -f ($(if ($shaLine) { "（$($shaLine.Trim())）" } else { '' })))
}
else {
    Write-Warn "未找到 apksigner（$apksigner），跳过签名复核"
}

# ---------- 8) 落到根 release\ ----------
Write-Step '输出到 release\'
New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
foreach ($pair in @(@($apkSource, $ApkOut), @($aabSource, $AabOut))) {
    $src, $dst = $pair
    $tmp = "$dst.tmp"
    Copy-Item -LiteralPath $src -Destination $tmp -Force
    Move-Item -LiteralPath $tmp -Destination $dst -Force
}

function Get-Sha256Hex([string]$Path) {
    # 不用 Get-FileHash：从 cmd 子进程调用时 Utility 模块可能未自动加载（实测报 CommandNotFound）
    $sha = [System.Security.Cryptography.SHA256]::Create()
    try {
        $fs = [System.IO.File]::OpenRead($Path)
        try { $bytes = $sha.ComputeHash($fs) } finally { $fs.Dispose() }
    }
    finally { $sha.Dispose() }
    return ([System.BitConverter]::ToString($bytes) -replace '-', '').ToLowerInvariant()
}

$apkHash = Get-Sha256Hex $ApkOut
$aabHash = Get-Sha256Hex $AabOut
@(
    "$apkHash  $ApkOutName"
    "$aabHash  $AabOutName"
) | Set-Content -LiteralPath $ShaOut -Encoding ascii

Write-Info "APK：$ApkOut（$([math]::Round((Get-Item -LiteralPath $ApkOut).Length / 1MB, 2)) MiB）"
Write-Info "AAB：$AabOut（$([math]::Round((Get-Item -LiteralPath $AabOut).Length / 1MB, 2)) MiB）"
Write-Info "SHA256：$ShaOut"
Write-Host "ANDROID_APK=$ApkOut"
Write-Host "ANDROID_AAB=$AabOut"
Write-Host "ANDROID_SHA256=$ShaOut"
exit 0
