param(
    [string]$BaselineRoot = (Join-Path $PSScriptRoot "..\..\docs\design\android-ui-v2\baselines\matrix"),
    [string]$ActualRoot = (Join-Path $PSScriptRoot "..\..\docs\design\android-ui-v2\visual-matrix\actual"),
    [string]$ReportRoot = (Join-Path $PSScriptRoot "..\..\docs\design\android-ui-v2\visual-matrix"),
    [string]$Serial = "emulator-5554",
    [switch]$SkipBuild,
    [switch]$SkipCapture
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$baselinePath = (Resolve-Path $BaselineRoot).Path
$actualPath = if (Test-Path $ActualRoot) { (Resolve-Path $ActualRoot).Path } else { $ActualRoot }
$reportPath = if (Test-Path $ReportRoot) { (Resolve-Path $ReportRoot).Path } else { $ReportRoot }
$configPath = Join-Path $baselinePath "tolerance.json"

if (-not $SkipCapture) {
    $captureArgs = @{
        OutputRoot = $actualPath
        Serial = $Serial
    }
    if (-not $SkipBuild) { $captureArgs.Build = $true }
    $captureArgs.Install = $true
    & (Join-Path $PSScriptRoot "capture_visual_matrix.ps1") @captureArgs
    if ($LASTEXITCODE -ne 0) { throw "Capture failed" }
}

$reportArgs = @(
    (Join-Path $PSScriptRoot "compare_visual_matrix.py"),
    "--baseline", $baselinePath,
    "--actual", $actualPath,
    "--report-md", (Join-Path $reportPath "visual-matrix-diff.md"),
    "--report-json", (Join-Path $reportPath "visual-matrix-diff.json"),
    "--fail-on-diff"
)
if (Test-Path $configPath) {
    $reportArgs += @("--config", $configPath)
}
& python @reportArgs
exit $LASTEXITCODE
