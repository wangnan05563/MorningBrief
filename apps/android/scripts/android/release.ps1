#requires -Version 5.1
<#
.SYNOPSIS
    MorningBrief Android 发布脚本：构建、校验、GitHub/COS 双通道发布、失败回滚。

.DESCRIPTION
    -DryRun 只做预检并打印计划，不构建、不打 Tag、不写远端，退出码 0。
    真实发布会依次执行：工作区/分支/Tag/凭据预检 -> build.ps1 -Release ->
    aapt/apksigner 校验 -> 生成 latest.json / SHA-256 / Release Notes ->
    打 annotated Tag -> GitHub Release / COS 上传 -> 远端资产复核。
    发布 COS 后会调用 check_ota.py 真实 GET 清单与 APK；-SkipOtaVerify 可显式跳过（不作为放行证据）。
    任一步失败会删除本次创建的远端 Release/Tag、已上传 COS 对象和本地 Tag。

    正式发布必须使用签名后的 release APK；当前本机没有正式 keystore 时，
    只能执行 DryRun 或 -SkipBuild 校验已有签名包。

.EXAMPLE
    .\release.ps1 -DryRun
    .\release.ps1 -DryRun -Channel both -Tag v1.0.0-20261126-001

.EXAMPLE
    .\release.ps1 -Tag v1.0.0-20261126-001 -Channel both -Notes "修复播放稳定性"
#>
[CmdletBinding()]
param(
    [switch]$DryRun,
    [string]$Tag = '',
    [switch]$SkipBuild,
    [switch]$SkipTests,
    [string]$Notes = '',
    [ValidateSet('github', 'cos', 'both')]
    [string]$Channel = 'both',
    [ValidateRange(0, 100)]
    [int]$RolloutPercent = 100,
    [int]$MinVersionCode = 0,
    [string]$KeystoreFile = '',
    [string]$KeystorePassword = '',
    [string]$KeyAlias = '',
    [string]$KeyPassword = '',
    [string]$JavaHome = '',
    [switch]$Online,
    [switch]$SkipOtaVerify
)

$ErrorActionPreference = 'Stop'

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..\..\..')).Path
$AndroidRoot = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$BuildScript = Join-Path $PSScriptRoot 'build.ps1'
$VerifyScript = Join-Path $PSScriptRoot 'verify-apk.ps1'
$GithubHelper = Join-Path $PSScriptRoot 'github_release.py'
$CosHelper = Join-Path $PSScriptRoot 'cos_publish.py'
$PublisherScript = Join-Path $RepoRoot 'scripts\publish-release.py'
$ReleaseDir = Join-Path $AndroidRoot 'release\release'
$BuildStateDir = Join-Path $AndroidRoot '.build-state'

$script:LocalTagCreated = $false
$script:RemoteTagPushed = $false
$script:GitHubAttempted = $false
$script:GitHubPublished = $false
$script:CosAttempted = $false
$script:CosPublished = $false
$script:UseGh = $false
$script:PythonCmd = ''
$script:CosPython = ''
$script:Repo = ''
$script:TagName = ''
$script:ChannelName = $Channel
$script:CosStateFile = ''
$script:CosLatestBackup = ''
$script:CosLatestBackupExists = $false

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host "==> $Message" -ForegroundColor Cyan
}

function Write-Info([string]$Message) {
    Write-Host "[release] $Message"
}

function Write-Warn([string]$Message) {
    Write-Host "[warn] $Message" -ForegroundColor Yellow
}

function Fail([string]$Message) {
    Write-Host "[FAIL] $Message" -ForegroundColor Red
    exit 1
}

function Get-ConfigValue([string]$Name) {
    $value = [Environment]::GetEnvironmentVariable($Name)
    if ($value) { return $value.Trim() }
    foreach ($file in @((Join-Path $RepoRoot '.env'), (Join-Path $AndroidRoot '.env'))) {
        if (-not (Test-Path -LiteralPath $file)) { continue }
        foreach ($line in (Get-Content -LiteralPath $file)) {
            if ($line -match "^\s*$([regex]::Escape($Name))\s*=\s*(.*)$") {
                return $Matches[1].Trim().Trim('"').Trim("'")
            }
        }
    }
    return ''
}

function Test-GitCredential {
    if (-not $script:PythonCmd) { return $false }
    $code = @'
import subprocess
p = subprocess.run(["git", "credential", "fill"], input="protocol=https\nhost=github.com\n\n", capture_output=True, text=True, timeout=15)
print("1" if any(l.startswith("password=") and len(l) > 12 for l in p.stdout.splitlines()) else "0")
'@
    try {
        $out = & $script:PythonCmd -c $code 2>$null
        return (($out | Out-String).Trim() -eq '1')
    } catch {
        return $false
    }
}

function Find-CosPython {
    $candidates = @()
    if ($env:PYTHON) { $candidates += $env:PYTHON }
    $venv = Join-Path $RepoRoot '.venv\Scripts\python.exe'
    if (Test-Path -LiteralPath $venv) { $candidates += $venv }
    $cmd = Get-Command python -ErrorAction SilentlyContinue
    if ($cmd) { $candidates += $cmd.Source }
    foreach ($candidate in $candidates) {
        if (-not $candidate) { continue }
        if ($candidate -ne 'python' -and -not (Test-Path -LiteralPath $candidate)) { continue }
        try {
            & $candidate -c "import qcloud_cos" 2>$null | Out-Null
            if ($LASTEXITCODE -eq 0) { return $candidate }
        } catch { }
    }
    return ''
}

function Resolve-RepoSlug {
    $origin = (& git remote get-url origin 2>$null | Out-String).Trim()
    if ($origin -match 'github\.com[:/](?<owner>[^/]+)/(?<name>[^/]+?)(?:\.git)?$') {
        return "$($Matches['owner'])/$($Matches['name'])"
    }
    return ''
}

function Resolve-Jdk17 {
    $candidates = @()
    if ($JavaHome) { $candidates += $JavaHome }
    if ($env:MB_JDK17_HOME) { $candidates += $env:MB_JDK17_HOME }
    if ($env:JAVA_HOME) { $candidates += $env:JAVA_HOME }
    # 工具链目录可用 MB_ANDROID_TOOLCHAIN 覆盖，避免换机后再次改脚本里的绝对路径。
    $jdkRoots = @()
    if ($env:MB_ANDROID_TOOLCHAIN) { $jdkRoots += (Join-Path $env:MB_ANDROID_TOOLCHAIN 'jdk17') }
    $jdkRoots += 'D:\Tools\Android\jdk17'
    foreach ($root in $jdkRoots) {
        if (-not (Test-Path -LiteralPath $root)) { continue }
        $candidates += (Get-ChildItem -LiteralPath $root -Directory |
            Where-Object { $_.Name -match '^jdk-17' } |
            Sort-Object Name -Descending |
            Select-Object -ExpandProperty FullName)
    }
    foreach ($candidate in $candidates) {
        if (-not $candidate) { continue }
        $jdkRoot = $candidate.Trim('"').TrimEnd('\')
        $java = Join-Path $jdkRoot 'bin\java.exe'
        if (-not (Test-Path -LiteralPath $java)) { continue }
        # Windows PowerShell 5.1 在 $ErrorActionPreference='Stop' 下会把 java -version 的
        # stderr 当成 NativeCommandError 直接终止脚本；此处临时放宽该作用域设置。
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        try {
            $version = (& $java -version 2>&1 | Out-String)
        } finally {
            $ErrorActionPreference = $prevEap
        }
        if ($version -match 'version "17\.') { return $jdkRoot }
    }
    return ''
}

function Get-PatchFromTag([string]$Value) {
    if ($Value -match '^v1\.0\.0-(\d{8}-\d{3})$') { return $Matches[1] }
    return ''
}

function Find-ReleaseApk([string]$VersionName) {
    if (-not (Test-Path -LiteralPath $ReleaseDir)) { return $null }
    $all = @(Get-ChildItem -LiteralPath $ReleaseDir -Filter '*-universal-release.apk' -File |
        Where-Object { $_.Name -notmatch '-debug' })
    if ($all.Count -eq 0) { return $null }
    $matched = @($all | Where-Object { $_.Name -like "*$VersionName*" })
    if ($matched.Count -eq 0) { $matched = $all }
    return ($matched | Sort-Object LastWriteTimeUtc -Descending | Select-Object -First 1)
}

function Get-PatchState {
    $path = Join-Path $BuildStateDir 'patch.txt'
    if (Test-Path -LiteralPath $path) { return (Get-Content -LiteralPath $path -Raw).Trim() }
    return ''
}

function Write-PlanLine([string]$Label, [string]$Value) {
    Write-Host ("  {0,-18} {1}" -f $Label, $Value)
}

function Invoke-Rollback {
    if ($DryRun) { return }
    Write-Step '回滚本次发布'
    if ($script:GitHubAttempted) {
        if ($script:UseGh) {
            if ($script:GitHubPublished) {
                try {
                    & gh release delete $script:TagName --yes 2>$null | Out-Null
                    Write-Info "已删除 GitHub Release $script:TagName"
                } catch { Write-Warn "删除 GitHub Release 失败：$($_.Exception.Message)" }
            }
            if ($script:RemoteTagPushed) {
                try {
                    & git push origin ":refs/tags/$script:TagName" 2>$null | Out-Null
                    Write-Info "已删除远端 Tag $script:TagName"
                } catch { Write-Warn "删除远端 Tag 失败：$($_.Exception.Message)" }
            }
        } else {
            try {
                & $script:PythonCmd $GithubHelper rollback --repo $script:Repo --tag $script:TagName 2>&1 | Out-String | Write-Host
                if ($LASTEXITCODE -ne 0) { Write-Warn 'GitHub Release/Tag 回滚脚本返回非零。' }
            } catch { Write-Warn "GitHub 回滚失败：$($_.Exception.Message)" }
        }
    }
    if ($script:CosAttempted -and $script:CosStateFile -and (Test-Path -LiteralPath $script:CosStateFile)) {
        $cosKeys = @()
        try {
            $state = Get-Content -LiteralPath $script:CosStateFile -Raw | ConvertFrom-Json
            $cosKeys = @($state.keys | Where-Object { $_ })
            if ($cosKeys.Count -gt 0) {
                $args = @('delete')
                foreach ($key in $cosKeys) { $args += @('--key', $key) }
                & $script:CosPython $CosHelper @args 2>&1 | Out-String | Write-Host
                if ($LASTEXITCODE -ne 0) { Write-Warn 'COS 对象回滚脚本返回非零。' }
            }
        } catch { Write-Warn "COS 回滚失败：$($_.Exception.Message)" }
        if ($script:CosLatestBackupExists -and (Test-Path -LiteralPath $script:CosLatestBackup)) {
            try {
                & $script:CosPython $CosHelper upload --put "$($script:CosLatestBackup)=android/latest.json" 2>&1 | Out-String | Write-Host
                if ($LASTEXITCODE -ne 0) { Write-Warn 'COS latest.json 备份恢复失败。' }
                else { Write-Info '已恢复 COS 上一版 android/latest.json' }
            } catch { Write-Warn "恢复 COS latest.json 失败：$($_.Exception.Message)" }
        }
    }
    if ($script:LocalTagCreated) {
        try {
            & git tag -d $script:TagName 2>$null | Out-Null
            Write-Info "已删除本地 Tag $script:TagName"
        } catch { Write-Warn "删除本地 Tag 失败：$($_.Exception.Message)" }
    }
}

function FailRelease([string]$Message) {
    Write-Host "[FAIL] $Message" -ForegroundColor Red
    Invoke-Rollback
    exit 1
}

function Invoke-GitHubPublish([string[]]$Assets, [string]$NotesPath) {
    $script:GitHubAttempted = $true
    Set-Location -LiteralPath $RepoRoot
    if ($script:UseGh) {
        Write-Info "GitHub 通道：gh release create"
        & git push origin $script:TagName
        if ($LASTEXITCODE -ne 0) { throw "推送 Tag 失败：$script:TagName" }
        $script:RemoteTagPushed = $true
        & gh release create $script:TagName --title "MorningBrief $script:TagName" --notes-file $NotesPath $Assets
        if ($LASTEXITCODE -ne 0) { throw "gh release create 失败：$script:TagName" }
        $script:GitHubPublished = $true
    } else {
        Write-Info "GitHub 通道：REST（scripts/publish-release.py）"
        Write-Info '通过 GitHub API 创建 annotated tag（避免依赖 git push 凭据）'
        & $script:PythonCmd $GithubHelper create-tag --repo $script:Repo --tag $script:TagName --sha $HeadSha --message "MorningBrief $script:TagName"
        if ($LASTEXITCODE -ne 0) { throw "创建远端 annotated tag 失败：$script:TagName" }
        $script:RemoteTagPushed = $true
        $oldTag = $env:GH_TAG
        $oldRepo = $env:GH_REPO
        $oldTarget = $env:GH_TARGET
        $oldToken = $env:GH_TOKEN
        try {
            if (-not $oldToken -and $githubToken) { $env:GH_TOKEN = $githubToken }
            $env:GH_TAG = $script:TagName
            $env:GH_REPO = $script:Repo
            $env:GH_TARGET = $HeadSha
            foreach ($asset in $Assets) {
                $display = Split-Path -Leaf $asset
                & $script:PythonCmd $PublisherScript $asset $NotesPath $display
                if ($LASTEXITCODE -ne 0) { throw "上传 GitHub 资产失败：$display" }
                $script:GitHubPublished = $true
                $script:RemoteTagPushed = $true
            }
        } finally {
            $env:GH_TAG = $oldTag
            $env:GH_REPO = $oldRepo
            $env:GH_TARGET = $oldTarget
            $env:GH_TOKEN = $oldToken
        }
    }

    Write-Step '复核 GitHub Release 资产'
    if ($script:UseGh) {
        $json = (& gh release view $script:TagName --json assets 2>$null | Out-String).Trim()
        if ($LASTEXITCODE -ne 0 -or -not $json) { throw "无法读取 GitHub Release：$script:TagName" }
        $release = $json | ConvertFrom-Json
        $names = @($release.assets | ForEach-Object { $_.name })
        $missing = @($Assets | ForEach-Object { Split-Path -Leaf $_ } | Where-Object { $_ -notin $names })
        if ($missing.Count -gt 0) { throw "GitHub Release 资产缺失：$($missing -join ', ')" }
    } else {
        $args = @('verify', '--repo', $script:Repo, '--tag', $script:TagName)
        foreach ($asset in $Assets) { $args += @('--expected', (Split-Path -Leaf $asset)) }
        & $script:PythonCmd $GithubHelper @args
        if ($LASTEXITCODE -ne 0) { throw "GitHub Release 资产复核失败：$script:TagName" }
    }
    Write-Info "GitHub Release 资产完整：$($Assets.Count) 个"
}

function Invoke-CosPublish([string]$ApkPath, [string]$ShaPath, [string]$LatestPath, [string]$NotesPath) {
    $script:CosAttempted = $true
    $script:CosLatestBackup = Join-Path $BuildStateDir "cos-latest-backup-$($script:TagName).json"
    $script:CosLatestBackupExists = $false
    if (Test-Path -LiteralPath $script:CosLatestBackup) { Remove-Item -LiteralPath $script:CosLatestBackup -Force }
    & $script:CosPython $CosHelper get --key 'android/latest.json' --output $script:CosLatestBackup --optional
    if ($LASTEXITCODE -ne 0) { throw '无法读取 COS 现有 android/latest.json，拒绝在无备份情况下覆盖。' }
    if (Test-Path -LiteralPath $script:CosLatestBackup) {
        $script:CosLatestBackupExists = $true
        Write-Info '已备份 COS 现有 android/latest.json，用于失败恢复。'
    } else {
        Write-Info 'COS 暂无 android/latest.json，本次为首次发布。'
    }
    if (-not (Test-Path -LiteralPath $script:CosStateFile)) { New-Item -ItemType File -Path $script:CosStateFile | Out-Null }
    Set-Content -LiteralPath $script:CosStateFile -Value '{"keys":[]}' -Encoding utf8
    $apkName = Split-Path -Leaf $ApkPath
    $shaName = Split-Path -Leaf $ShaPath
    $puts = @(
        "$ApkPath=android/$($script:TagName)/$apkName",
        "$ShaPath=android/$($script:TagName)/$shaName",
        "$LatestPath=android/$($script:TagName)/latest.json",
        "$NotesPath=android/$($script:TagName)/release-notes.md",
        "$LatestPath=android/latest.json"
    )
    $args = @('upload', '--state-file', $script:CosStateFile)
    foreach ($put in $puts) { $args += @('--put', $put) }
    Write-Info "COS 通道：上传 $($puts.Count) 个对象"
    & $script:CosPython $CosHelper @args
    if ($LASTEXITCODE -ne 0) { throw "COS 上传失败：$script:TagName" }

    $keys = @(
        "android/$($script:TagName)/$apkName",
        "android/$($script:TagName)/$shaName",
        "android/$($script:TagName)/latest.json",
        "android/$($script:TagName)/release-notes.md",
        "android/latest.json"
    )
    $verifyArgs = @('verify')
    foreach ($key in $keys) { $verifyArgs += @('--key', $key) }
    & $script:CosPython $CosHelper @verifyArgs
    if ($LASTEXITCODE -ne 0) { throw "COS 对象复核失败：$($keys.Count) 个" }
    $script:CosPublished = $true
    Write-Info "COS 对象完整：$($keys.Count) 个"
}

# ---------------------------------------------------------------------------
# 预检
# ---------------------------------------------------------------------------
Set-Location -LiteralPath $RepoRoot
Write-Host "MorningBrief Android Release" -ForegroundColor White
Write-Host "仓库：$RepoRoot"
Write-Host "模式：$(if ($DryRun) { 'DryRun（只打印计划）' } else { '真实发布' }) / 通道：$Channel"

$script:PythonCmd = (Get-Command python -ErrorAction SilentlyContinue).Source
if (-not $script:PythonCmd) { $script:PythonCmd = 'python' }

$HeadSha = (& git rev-parse HEAD 2>$null | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or -not $HeadSha) { Fail '无法读取 git HEAD。' }
$HeadShort = $HeadSha.Substring(0, [Math]::Min(8, $HeadSha.Length))
$Branch = (& git rev-parse --abbrev-ref HEAD 2>$null | Out-String).Trim()
$script:Repo = Resolve-RepoSlug
if (-not $script:Repo) { Fail '无法从 origin 解析 GitHub owner/repo。' }

if ($Tag) {
    $Tag = $Tag.Trim() -replace '^refs/tags/', ''
    if ($Tag -notmatch '^v1\.0\.0-\d{8}-\d{3}$') {
        Fail "Tag 格式非法：$Tag（期望 v1.0.0-YYYYMMDD-NNN）"
    }
    $patchId = Get-PatchFromTag $Tag
    $tagName = $Tag
} else {
    $patchId = Get-PatchState
    if (-not $patchId) {
        if ($DryRun) {
            $patchId = (Get-Date -Format 'yyyyMMdd') + '-001'
            $tagName = "v1.0.0-$patchId"
            Write-Warn "没有 .build-state/patch.txt，DryRun 假设 Tag=$tagName（真实发布需先 build.ps1 -Patch）。"
        } else {
            Fail '没有 -Tag，也没有 .build-state/patch.txt。请先执行 build.ps1 -Patch 或传入 -Tag。'
        }
    } elseif ($patchId -notmatch '^\d{8}-\d{3}$') {
        Fail "patch 状态非法：$patchId"
    } else {
        $tagName = "v1.0.0-$patchId"
    }
}
$script:TagName = $tagName
$versionName = "1.0.0-$patchId"
$codeText = $patchId.Substring(2, 6) + $patchId.Substring(9, 3)
$expectedVersionCode = [int64]$codeText
$apkExpectedName = "MorningBrief-$versionName-universal-release.apk"
$latestExpectedName = 'latest.json'

if ($MinVersionCode -lt 0) {
    Fail 'MinVersionCode 不能为负数。'
}
if ($MinVersionCode -gt $expectedVersionCode) {
    if ($DryRun) { Write-Warn "MinVersionCode=$MinVersionCode 高于本次 versionCode=$expectedVersionCode。" }
    else { Fail "MinVersionCode=$MinVersionCode 高于本次 versionCode=$expectedVersionCode。" }
}

Write-Host "Tag：$tagName / versionName：$versionName / versionCode：$expectedVersionCode"

# 工作区、分支
$dirty = @(& git status --porcelain 2>$null)
if ($dirty.Count -gt 0) {
    if ($DryRun) { Write-Warn "工作区有 $($dirty.Count) 项未提交变更；真实发布会拒绝。" }
    else { Fail "工作区不干净（$($dirty.Count) 项），真实发布要求 clean worktree。" }
}
if ($Branch -ne 'main') {
    if ($DryRun) { Write-Warn "当前分支为 $Branch，不是 main；真实发布会拒绝。" }
    else { Fail "当前分支为 $Branch，真实发布要求 main。" }
}
$localTagExists = ((& git tag --list $tagName 2>$null | Out-String).Trim() -ne '')
if ($localTagExists) {
    if ($DryRun) { Write-Warn "本地 Tag 已存在：$tagName；真实发布会拒绝。" }
    else { Fail "本地 Tag 已存在：$tagName" }
}
if (-not $DryRun) {
    $remoteTag = (& git ls-remote --tags origin "refs/tags/$tagName*" 2>$null | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { Fail "无法访问远端 origin（检查网络/凭据）。" }
    if ($remoteTag) { Fail "远端 Tag 已存在：$tagName" }
    $remoteMain = (& git ls-remote origin refs/heads/main 2>$null | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { Fail "无法读取远端 main 分支。" }
    if ($remoteMain) {
        $remoteMainSha = ($remoteMain -split "`t")[0]
        if ($remoteMainSha -ne $HeadSha) {
            Fail "HEAD($HeadSha) 与 origin/main($remoteMainSha) 不一致；请先 push 到 main 再发布。"
        }
    }
    if ($Branch -eq 'main') {
        $upstream = (& git rev-parse --abbrev-ref '@{u}' 2>$null | Out-String).Trim()
        if ($upstream -and $upstream -ne 'origin/main') { Write-Warn "上游分支为 $upstream，请确认发布基线。" }
    }
}

# JDK / SDK / 磁盘
$jdkHome = Resolve-Jdk17
if (-not $jdkHome) {
    if ($DryRun) { Write-Warn '未找到 JDK 17；真实发布会拒绝（build.ps1 要求 JDK 17）。' }
    else { Fail '未找到 JDK 17（可用 -JavaHome 指定）。' }
} else {
    $env:JAVA_HOME = $jdkHome
    Write-Info "JDK：$jdkHome"
}
if (-not $env:ANDROID_HOME -and -not $env:ANDROID_SDK_ROOT) {
    if ($DryRun) { Write-Warn 'ANDROID_HOME/ANDROID_SDK_ROOT 未设置；真实发布会拒绝。' }
    else { Fail 'ANDROID_HOME/ANDROID_SDK_ROOT 未设置。' }
}
$drive = Get-PSDrive -Name ($RepoRoot.Substring(0, 1)) -ErrorAction SilentlyContinue
if ($drive -and $drive.Free -lt 500MB) {
    if ($DryRun) { Write-Warn "磁盘剩余空间不足 500MB：$([math]::Round($drive.Free / 1MB))MB" }
    else { Fail "磁盘剩余空间不足 500MB：$([math]::Round($drive.Free / 1MB))MB" }
}

# 签名参数
if ($SkipBuild -and ($KeystoreFile -or $KeystorePassword -or $KeyAlias -or $KeyPassword)) {
    Fail '-SkipBuild 不能同时传签名参数；请校验已有 APK 或去掉 -SkipBuild。'
}
if (-not $KeystoreFile) { $KeystoreFile = Get-ConfigValue 'MORNINGBRIEF_KEYSTORE' }
if (-not $KeystorePassword) { $KeystorePassword = Get-ConfigValue 'MORNINGBRIEF_KEYSTORE_PASSWORD' }
if (-not $KeyAlias) { $KeyAlias = Get-ConfigValue 'MORNINGBRIEF_KEY_ALIAS' }
if (-not $KeyPassword) { $KeyPassword = Get-ConfigValue 'MORNINGBRIEF_KEY_PASSWORD' }
if ($KeystoreFile -and -not [System.IO.Path]::IsPathRooted($KeystoreFile)) {
    $KeystoreFile = Join-Path $RepoRoot $KeystoreFile
}
$signingReady = [bool]($KeystoreFile -and $KeystorePassword -and $KeyAlias -and $KeyPassword -and (Test-Path -LiteralPath $KeystoreFile))
if ($signingReady) {
    Write-Info "Release 签名：$KeystoreFile / alias=$KeyAlias"
} elseif ($SkipBuild) {
    Write-Info 'Release 签名：跳过构建，直接校验现有 APK 的 apksigner 结果。'
} elseif ($DryRun) {
    Write-Warn '未配置正式 release keystore（MORNINGBRIEF_KEYSTORE*）；DryRun 可继续，真实发布会拒绝 unsigned。'
} else {
    Fail '正式发布缺少 release keystore/密码/alias（MORNINGBRIEF_KEYSTORE* 或参数）。'
}

# GitHub 凭据
$gh = Get-Command gh -ErrorAction SilentlyContinue
$ghAuth = $false
if ($gh) {
    # PS 5.1：原生命令写 stderr 会被升级成 ErrorRecord，在 $ErrorActionPreference='Stop' 下直接终止。
    # `gh auth status` 的状态行固定走 stderr，这里临时放宽 EAP 并用 *> 吞掉全部流，只取退出码。
    $prevEap = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        & gh auth status *> $null
        $ghAuth = ($LASTEXITCODE -eq 0)
    } finally {
        $ErrorActionPreference = $prevEap
    }
}
$githubToken = Get-ConfigValue 'GH_TOKEN'
if (-not $githubToken) { $githubToken = Get-ConfigValue 'GITHUB_TOKEN' }
$gitCredential = Test-GitCredential
$githubReady = [bool]($ghAuth -or $githubToken -or $gitCredential)
$script:UseGh = $ghAuth
if ($Channel -in @('github', 'both')) {
    if ($githubReady) {
        Write-Info "GitHub 凭据：$(if ($ghAuth) { 'gh auth' } elseif ($githubToken) { 'GH_TOKEN/.env' } else { 'git credential store' })"
    } elseif ($DryRun) {
        Write-Warn 'GitHub 通道缺少凭据（gh/GH_TOKEN/git credential）；DryRun 可继续，真实发布会拒绝。'
    } else {
        Fail 'GitHub 通道缺少凭据（gh/GH_TOKEN/git credential）。'
    }
}

# COS 凭据 / Python SDK
$cosSecretId = Get-ConfigValue 'COS_SECRET_ID'
$cosSecretKey = Get-ConfigValue 'COS_SECRET_KEY'
$cosBucket = Get-ConfigValue 'COS_BUCKET'
$cosRegion = Get-ConfigValue 'COS_REGION'
if (-not $cosRegion) { $cosRegion = 'ap-guangzhou' }
$cosCdnDomain = Get-ConfigValue 'COS_CDN_DOMAIN'
$script:CosPython = Find-CosPython
$cosMissing = @()
if (-not $cosSecretId) { $cosMissing += 'COS_SECRET_ID' }
if (-not $cosSecretKey) { $cosMissing += 'COS_SECRET_KEY' }
if (-not $cosBucket) { $cosMissing += 'COS_BUCKET' }
if (-not $script:CosPython) { $cosMissing += 'Python qcloud_cos' }
$cosReady = ($cosMissing.Count -eq 0)
if ($Channel -in @('cos', 'both')) {
    if ($cosReady) {
        Write-Info "COS 配置：bucket=$cosBucket region=$cosRegion python=$script:CosPython"
    } elseif ($DryRun) {
        Write-Warn "COS 通道缺少 $($cosMissing -join ', ')；DryRun 可继续，真实发布会拒绝。"
    } else {
        Fail "COS 通道缺少 $($cosMissing -join ', ')。"
    }
}

# 现有构建产物（DryRun 仅用于展示）
$existingApk = Find-ReleaseApk $versionName
$existingInfo = $null
$infoPath = Join-Path $ReleaseDir 'build-info.json'
if (Test-Path -LiteralPath $infoPath) {
    try { $existingInfo = Get-Content -LiteralPath $infoPath -Raw | ConvertFrom-Json } catch { $existingInfo = $null }
}
if ($existingApk) {
    Write-Info "现有产物：$($existingApk.Name)（$([math]::Round($existingApk.Length / 1MB, 2)) MiB）"
    if ($existingInfo -and $existingInfo.versionName -ne $versionName) {
        Write-Warn "现有 build-info.json versionName=$($existingInfo.versionName)，与目标 $versionName 不一致。"
    }
} else {
    Write-Warn "未找到 $apkExpectedName；真实发布会先构建。"
}
if ($SkipBuild -and -not $existingApk -and -not $DryRun) { Fail "-SkipBuild 但未找到 $versionName 的 release APK。" }

# 发布 URL / latest.json 预览
# 2026-12-13：COS 默认域名对 APK/IPA 返回 DownloadForbidden（HEAD 仍是 200，容易误判），
# 因此只有配置了自定义 CDN 域名时才优先用 COS，否则优先 GitHub Release 资产。
$apkUrl = ''
if ($Channel -in @('cos', 'both') -and $cosCdnDomain) {
    $domain = $cosCdnDomain.TrimEnd('/') -replace '^https?://', ''
    $apkUrl = "https://$domain/android/$tagName/$apkExpectedName"
}
if (-not $apkUrl -and $Channel -in @('github', 'both')) {
    $apkUrl = "https://github.com/$($script:Repo)/releases/download/$tagName/$apkExpectedName"
}
if (-not $apkUrl -and $Channel -in @('cos', 'both')) {
    if ($cosBucket) {
        if ($DryRun) {
            Write-Warn 'COS_CDN_DOMAIN 未配置：COS 默认域名对 APK 返回 403，真实发布会拒绝该通道。'
            $apkUrl = "https://$cosBucket.cos.$cosRegion.myqcloud.com/android/$tagName/$apkExpectedName"
        } else {
            Fail 'COS_CDN_DOMAIN 未配置：COS 默认域名禁止公网分发 APK（GET 403）。请配置 COS_CDN_DOMAIN，或改用 -Channel github/both。'
        }
    } elseif ($Channel -eq 'cos') {
        if ($DryRun) {
            Write-Warn 'DryRun：COS_BUCKET 未配置，APK URL 为占位值，不可用于真实发布。'
            $apkUrl = "https://<COS_BUCKET>.cos.$cosRegion.myqcloud.com/android/$tagName/$apkExpectedName"
        } else {
            Fail 'COS_BUCKET 未配置，无法生成 APK 下载地址。'
        }
    }
}

# ---------------------------------------------------------------------------
# DryRun
# ---------------------------------------------------------------------------
if ($DryRun) {
    Write-Step 'DryRun 发布计划'
    Write-PlanLine 'Tag' $tagName
    Write-PlanLine 'Version' "$versionName / $expectedVersionCode"
    Write-PlanLine 'Channel' $Channel
    Write-PlanLine 'Rollout' "$RolloutPercent%"
    Write-PlanLine 'MinVersionCode' "$MinVersionCode"
    if ($Channel -in @('github', 'both')) {
        Write-PlanLine 'GitHub' $(if ($ghAuth) { 'gh release create' } elseif ($githubReady) { 'REST publish-release.py' } else { '缺少凭据（真实发布将失败）' })
    } else {
        Write-PlanLine 'GitHub' '不发布（-Channel cos）'
    }
    if ($Channel -in @('cos', 'both')) {
        Write-PlanLine 'COS' $(if ($cosReady) { "bucket=$cosBucket region=$cosRegion" } else { "缺少 $($cosMissing -join ', ')" })
    } else {
        Write-PlanLine 'COS' '不发布（-Channel github）'
    }
    Write-PlanLine 'APK URL' $apkUrl
    if ($SkipBuild) {
        Write-PlanLine 'Build' '跳过（-SkipBuild）'
    } else {
        Write-PlanLine 'Build' "build.ps1 -Release -VersionPatch $patchId$(if ($SkipTests) { ' -SkipTests' })$(if ($Online) { ' -Online' })"
    }
    Write-PlanLine 'Assets' "$apkExpectedName, .sha256, latest.json, release-notes.md"
    if ($Channel -in @('cos', 'both')) {
        Write-PlanLine 'COS keys' "android/$tagName/{apk,sha256,latest.json,release-notes.md} + android/latest.json"
    }
    Write-PlanLine 'Rollback' '删除本次 GitHub Release + 远端/本地 Tag + 已上传 COS 对象'
    Write-Host ""
    Write-Host '[DRY-RUN] 未构建、未打 Tag、未写远端。' -ForegroundColor Green
    exit 0
}

# ---------------------------------------------------------------------------
# 构建 / 校验已有产物
# ---------------------------------------------------------------------------
try {
    if ($SkipBuild) {
        Write-Step '跳过构建，校验已有 APK'
    } else {
        Write-Step '构建 release APK'
        $buildArgs = @{
            Release = $true
            VersionPatch = $patchId
        }
        if ($SkipTests) { $buildArgs.SkipTests = $true }
        if ($Online) { $buildArgs.Online = $true }
        if ($signingReady) {
            $buildArgs.KeystoreFile = $KeystoreFile
            $buildArgs.KeystorePassword = $KeystorePassword
            $buildArgs.KeyAlias = $KeyAlias
            $buildArgs.KeyPassword = $KeyPassword
        }
        Push-Location -LiteralPath $RepoRoot
        try {
            & $BuildScript @buildArgs
            if ($LASTEXITCODE -ne 0) { throw "build.ps1 失败（退出码 $LASTEXITCODE）。" }
        } finally {
            Pop-Location
        }
    }

    Set-Location -LiteralPath $RepoRoot
    $apk = Find-ReleaseApk $versionName
    if (-not $apk) { throw "未找到 release APK：$apkExpectedName" }
    $infoPath = Join-Path $ReleaseDir 'build-info.json'
    if (-not (Test-Path -LiteralPath $infoPath)) { throw "缺少 build-info.json：$infoPath" }
    $buildInfo = Get-Content -LiteralPath $infoPath -Raw | ConvertFrom-Json
    if ($buildInfo.versionName -ne $versionName) {
        throw "build-info versionName=$($buildInfo.versionName)，期望 $versionName"
    }
    if ([int64]$buildInfo.versionCode -ne $expectedVersionCode) {
        throw "build-info versionCode=$($buildInfo.versionCode)，期望 $expectedVersionCode"
    }
    if ($buildInfo.gitSha -and $buildInfo.gitSha -ne $HeadSha) {
        if ($SkipBuild) { throw "APK 构建 commit=$($buildInfo.gitSha)，当前 HEAD=$HeadSha；拒绝发布旧包。" }
        Write-Warn "build-info gitSha=$($buildInfo.gitSha) 与 HEAD=$HeadSha 不一致（构建期间有提交？）。"
    }
    if ($buildInfo.signed -ne $true) { throw 'release APK 为 unsigned；正式发布必须签名。' }

    Write-Step 'aapt / apksigner / zipalign 校验'
    & $VerifyScript -Apk $apk.FullName -ExpectedVersionName $versionName -ExpectedVersionCode $expectedVersionCode -ExpectedPackageName 'com.morningbrief.app'
    if ($LASTEXITCODE -ne 0) { throw "verify-apk.ps1 失败（退出码 $LASTEXITCODE）。" }
} catch {
    FailRelease $_.Exception.Message
}

# ---------------------------------------------------------------------------
# 生成发布资产
# ---------------------------------------------------------------------------
Write-Step '生成 latest.json / SHA-256 / Release Notes'
$apkHash = (Get-FileHash -LiteralPath $apk.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
$shaPath = Join-Path $ReleaseDir ("MorningBrief-$versionName-universal-release.apk.sha256")
Set-Content -LiteralPath $shaPath -Value "$apkHash  $($apk.Name)" -Encoding utf8
$latestPath = Join-Path $ReleaseDir $latestExpectedName
$notesPath = Join-Path $ReleaseDir 'release-notes.md'
if (-not $Notes) {
    $Notes = @"
# MorningBrief $tagName

- versionName: $versionName
- versionCode: $expectedVersionCode
- build commit: $HeadShort
- APK: $apkExpectedName
- SHA-256: $apkHash
- 发布通道: $Channel
"@
}
Set-Content -LiteralPath $notesPath -Value $Notes -Encoding utf8
$latest = [ordered]@{
    versionCode = [int64]$expectedVersionCode
    versionName = $versionName
    url = $apkUrl
    sha256 = $apkHash
    notes = $(if ($Notes.Length -gt 500) { $Notes.Substring(0, 500) } else { $Notes })
    minVersionCode = [int64]$MinVersionCode
    rolloutPercent = [int]$RolloutPercent
    publishedAt = (Get-Date).ToString('o')
}
$latest | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath $latestPath -Encoding utf8
$assets = @($apk.FullName, $shaPath, $latestPath, $notesPath)
Write-Info "APK SHA-256：$apkHash"
Write-Info "资产：$($assets.Count) 个"

# ---------------------------------------------------------------------------
# Tag + 发布 + 复核
# ---------------------------------------------------------------------------
$script:CosStateFile = Join-Path $BuildStateDir "cos-upload-$tagName.json"
try {
    Write-Step "创建 annotated Tag $tagName"
    & git tag -a $tagName -m "MorningBrief $tagName"
    if ($LASTEXITCODE -ne 0) { throw "git tag 失败：$tagName" }
    $script:LocalTagCreated = $true

    if ($Channel -in @('github', 'both')) {
        Write-Step '发布 GitHub Release'
        Invoke-GitHubPublish -Assets $assets -NotesPath $notesPath
    }

    if ($Channel -in @('cos', 'both')) {
        Write-Step '发布 COS'
        Invoke-CosPublish -ApkPath $apk.FullName -ShaPath $shaPath -LatestPath $latestPath -NotesPath $notesPath

        # 发布后必须真实 GET 一次清单与 APK：COS 默认域名存在 HEAD 200 / GET 403 的坑，
        # 只校验本地文件无法证明线上可下载。失败按发布失败回滚。
        Write-Step 'OTA 清单真实下载校验'
        $otaManifestUrl = "https://$cosBucket.cos.$cosRegion.myqcloud.com/android/latest.json"
        if ($SkipOtaVerify) {
            Write-Warn "-SkipOtaVerify 已指定，跳过真实 GET：$otaManifestUrl（本次发布不作为 OTA 放行证据）。"
        } else {
            & $script:CosPython (Join-Path $PSScriptRoot 'check_ota.py') --manifest $otaManifestUrl --expect-sha256 $apkHash
            if ($LASTEXITCODE -ne 0) { throw "check_ota.py 未通过（退出码 $LASTEXITCODE）：$otaManifestUrl" }
            Write-Info 'OTA 清单与 APK 真实下载校验通过。'
        }
    }
} catch {
    FailRelease $_.Exception.Message
}

Write-Host ""
Write-Host "发布完成：$tagName" -ForegroundColor Green
Write-Host "  APK      : $($apk.FullName)"
Write-Host "  SHA-256  : $apkHash"
Write-Host "  latest   : $latestPath"
Write-Host "  GitHub   : https://github.com/$($script:Repo)/releases/tag/$tagName"
if ($Channel -in @('cos', 'both')) {
    Write-Host "  COS      : android/$tagName/ + android/latest.json"
}
Write-Host "  回滚     : 将 Release 标记 pre-release；latest.json 指回上一版本；必要时提高 minVersionCode"
exit 0
