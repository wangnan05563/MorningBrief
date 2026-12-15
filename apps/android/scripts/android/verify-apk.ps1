[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Apk,
    [string]$ExpectedVersionName = '',
    [int]$ExpectedVersionCode = 0,
    [string]$ExpectedPackageName = '',
    [switch]$AllowUnsigned,
    [switch]$AllowDebugSuffix
)

$ErrorActionPreference = 'Stop'

function Fail([string]$Message) {
    Write-Host "ERROR: $Message" -ForegroundColor Red
    exit 1
}

# Windows PowerShell 5.1 会把原生命令写到 stderr 的内容升级成 ErrorRecord，
# 在 $ErrorActionPreference='Stop' 下直接终止脚本（apksigner 的 JDK 警告即触发）。
# 统一在局部放宽 EAP 并合并 stderr，调用方只看输出与退出码。
function Invoke-Native {
    param(
        [Parameter(Mandatory = $true)][string]$FilePath,
        [Parameter(Mandatory = $true)][string[]]$Arguments
    )
    $previousEap = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $output = (& $FilePath @Arguments 2>&1 | Out-String)
        $code = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousEap
    }
    return [pscustomobject]@{ Output = $output; ExitCode = $code }
}

function Get-AndroidSdk {
    $sdk = $env:ANDROID_HOME
    if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
    if (-not $sdk) {
        $localProperties = Join-Path (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path 'local.properties'
        if (Test-Path -LiteralPath $localProperties) {
            $line = Get-Content -LiteralPath $localProperties |
                Where-Object { $_ -match '^sdk\.dir=' } |
                Select-Object -First 1
            if ($line) {
                $sdk = $line.Substring('sdk.dir='.Length).Trim().Replace('\\', '\').Replace('\:', ':')
            }
        }
    }
    if (-not $sdk) { Fail '未找到 Android SDK。' }
    return $sdk.TrimEnd('\')
}

if (-not (Test-Path -LiteralPath $Apk)) {
    Fail "APK 不存在：$Apk"
}
$Apk = (Resolve-Path -LiteralPath $Apk).Path
$sdk = Get-AndroidSdk
$buildTools = Join-Path $sdk 'build-tools\35.0.0'
$aapt = Join-Path $buildTools 'aapt.exe'
$apksigner = Join-Path $buildTools 'apksigner.bat'
$zipalign = Join-Path $buildTools 'zipalign.exe'
$jar = Join-Path $env:JAVA_HOME 'bin\jar.exe'
foreach ($tool in @($aapt, $apksigner, $zipalign, $jar)) {
    if (-not (Test-Path -LiteralPath $tool)) {
        Fail "缺少校验工具：$tool"
    }
}

$aaptResult = Invoke-Native -FilePath $aapt -Arguments @('dump','badging', $Apk)
$aaptOutput = $aaptResult.Output
if ($aaptResult.ExitCode -ne 0) {
    Fail "aapt dump badging 失败：$($aaptOutput.Trim())"
}
if ($aaptOutput -notmatch "package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'") {
    Fail '无法解析 APK package 信息。'
}
$packageName = $Matches[1]
$versionCode = [int]$Matches[2]
$versionName = $Matches[3]

if ($ExpectedPackageName -and $packageName -ne $ExpectedPackageName) {
    Fail "包名不一致：期望 $ExpectedPackageName，实际 $packageName"
}
if ($ExpectedVersionName) {
    $allowedNames = @($ExpectedVersionName)
    if ($AllowDebugSuffix -and $ExpectedVersionName -notmatch '-debug$') {
        $allowedNames += "$ExpectedVersionName-debug"
    }
    if ($versionName -notin $allowedNames) {
        Fail "versionName 不一致：期望 $($allowedNames -join ' 或 ')，实际 $versionName"
    }
}
if ($ExpectedVersionCode -gt 0 -and $versionCode -ne $ExpectedVersionCode) {
    Fail "versionCode 不一致：期望 $ExpectedVersionCode，实际 $versionCode"
}
if ($aaptOutput -notmatch "sdkVersion:'26'") {
    Fail "minSdk 不是 26：$($aaptOutput -split "`n" | Select-String 'sdkVersion').Line"
}
if ($aaptOutput -notmatch "targetSdkVersion:'35'") {
    Fail "targetSdk 不是 35：$($aaptOutput -split "`n" | Select-String 'targetSdkVersion').Line"
}

$sizeBytes = (Get-Item -LiteralPath $Apk).Length
$sizeMiB = [math]::Round($sizeBytes / 1MB, 2)
if ($sizeBytes -gt 35MB) {
    Fail "APK 体积超过 35MiB：$sizeMiB MiB"
}

$signatureResult = Invoke-Native -FilePath $apksigner -Arguments @('verify','--verbose', $Apk)
$signatureOutput = $signatureResult.Output
$signatureExit = $signatureResult.ExitCode
if ($signatureExit -ne 0) {
    if ($AllowUnsigned) {
        Write-Host '[verify] 警告：APK 未签名（-AllowUnsigned）。' -ForegroundColor Yellow
    }
    else {
        Fail "APK 签名校验失败：$($signatureOutput.Trim())"
    }
}

$alignResult = Invoke-Native -FilePath $zipalign -Arguments @('-c','-P','16','-v','4', $Apk)
$alignOutput = $alignResult.Output
if ($alignResult.ExitCode -ne 0) {
    Fail "APK 未通过 16KB 对齐校验：$($alignOutput.Trim())"
}

$entries = (Invoke-Native -FilePath $jar -Arguments @('tf', $Apk)).Output
if ($entries -match '(?im)\.(jks|keystore|pem|p12)$') {
    Fail 'APK 中发现明文密钥/证书文件条目。'
}

$signatureState = if ($signatureExit -eq 0) { 'verified' } else { 'unsigned' }
Write-Host "[verify] OK package=$packageName versionName=$versionName versionCode=$versionCode size=$sizeMiB MiB align=16KB signature=$signatureState"
exit 0

