param(
    [string]$BaselineRoot = (Join-Path $PSScriptRoot "..\..\docs\design\android-ui-v2\baselines\matrix"),
    [string]$ActualRoot = (Join-Path $PSScriptRoot "..\..\docs\design\android-ui-v2\visual-matrix\actual"),
    [string]$ReportRoot = (Join-Path $PSScriptRoot "..\..\docs\design\android-ui-v2\visual-matrix"),
    [string]$Serial = "",
    [string]$AdbPath = "",
    [string]$JdkHome = $env:JAVA_HOME,
    [int]$ExpectedScreenshots = 15,
    [switch]$SkipBuild,
    [switch]$SkipCapture
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
if (-not (Test-Path -LiteralPath $BaselineRoot)) {
    throw "BaselineRoot not found: $BaselineRoot"
}
$baselinePath = (Resolve-Path -LiteralPath $BaselineRoot).Path
$actualPath = if (Test-Path -LiteralPath $ActualRoot) {
    (Resolve-Path -LiteralPath $ActualRoot).Path
} else {
    $ActualRoot
}
$reportPath = if (Test-Path -LiteralPath $ReportRoot) {
    (Resolve-Path -LiteralPath $ReportRoot).Path
} else {
    $ReportRoot
}
$configPath = Join-Path $baselinePath "tolerance.json"

if (-not $SkipCapture) {
    $captureArgs = @{
        OutputRoot = $actualPath
        Serial = $Serial
        ExpectedScreenshots = $ExpectedScreenshots
    }
    if ($AdbPath) { $captureArgs.AdbPath = $AdbPath }
    if ($JdkHome) { $captureArgs.JdkHome = $JdkHome }
    if (-not $SkipBuild) { $captureArgs.Build = $true }
    $captureArgs.Install = $true
    & (Join-Path $PSScriptRoot "capture_visual_matrix.ps1") @captureArgs
    if ($LASTEXITCODE -ne 0) { throw "Capture failed" }
} elseif (-not (Test-Path -LiteralPath $actualPath)) {
    throw "ActualRoot not found while -SkipCapture: $actualPath"
}

New-Item -ItemType Directory -Force -Path $actualPath | Out-Null
New-Item -ItemType Directory -Force -Path $reportPath | Out-Null

$python = Get-Command python -ErrorAction SilentlyContinue
if (-not $python) { throw "python not found on PATH; cannot run visual matrix comparison." }

$reportArgs = @(
    (Join-Path $PSScriptRoot "compare_visual_matrix.py"),
    "--baseline", $baselinePath,
    "--actual", $actualPath,
    "--report-md", (Join-Path $reportPath "visual-matrix-diff.md"),
    "--report-json", (Join-Path $reportPath "visual-matrix-diff.json"),
    "--fail-on-diff"
)
if (Test-Path -LiteralPath $configPath) {
    $reportArgs += @("--config", $configPath)
}
& python @reportArgs
exit $LASTEXITCODE
