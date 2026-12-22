<#
.SYNOPSIS
    MorningBrief EXE 构建脚本（PyInstaller + Inno Setup）
.DESCRIPTION
    将后端 FastAPI 应用打包为 Windows exe，数据库由 Docker 提供。
    构建流程：
    1. 创建/更新构建虚拟环境（release/venvs/build）
    2. 安装项目依赖 + PyInstaller
    3. 构建 admin-web 前端（SPA 产物）
    4. PyInstaller 打包后端
    5. 复制外置资源（.env 模板 + 前端产物）
    6. 生成安装包（Inno Setup，未安装时自动安装）
.PARAMETER SkipSPA
    跳过 SPA 构建（仅前端无变更时用）。
.PARAMETER SkipDeps
    跳过 pip 依赖安装（仅依赖无变更时用）。
.PARAMETER SkipInstaller
    跳过 Inno Setup 安装包制作。
.PARAMETER SkipPack
    跳过 PyInstaller 打包（release\MorningBrief\MorningBrief.exe 已存在时用，
    例如打包已在其他环境完成、只需补做资源复制/安装包的场景）。
.PARAMETER Clean
    清理所有缓存重新构建（怀疑缓存损坏时用）。
.EXAMPLE
    .\build-exe.ps1
    标准构建：全流程执行。
.EXAMPLE
    .\build-exe.ps1 -SkipSPA -SkipDeps
    快速重建：跳过前端和依赖（仅 Python 代码变更时用）。
.NOTES
    产物：release/MorningBrief/MorningBrief.exe
    V1.2 起单机 exe 部署：SQLite 嵌入式数据库 + TTLCache 进程内缓存，无需 MySQL/Redis/Docker。
#>
[CmdletBinding()]
param(
    [switch]$SkipSPA,
    [switch]$SkipDeps,
    [switch]$SkipInstaller,
    [switch]$SkipPack,
    [switch]$Clean
)

$ErrorActionPreference = "Stop"
$repoRoot = Resolve-Path "$PSScriptRoot\.."
Set-Location $repoRoot

# ============================================================
# 路径常量
# ============================================================

$buildVenv      = "release\venvs\build"
$buildPython    = "$buildVenv\Scripts\python.exe"
$buildPyInstaller = "$buildVenv\Scripts\pyinstaller.exe"
$buildReadyMark = "$buildVenv\.MorningBrief-build-ready"
$distDir        = "release\MorningBrief"
$frontendDir    = "apps/admin-web"
$specFile       = "MorningBrief.spec"
$backendDir     = "backend"

# ============================================================
# 工具函数
# ============================================================

function Write-Step { param([string]$Msg) Write-Host "[MorningBrief-Build] $Msg" -ForegroundColor Cyan }
function Write-OK   { param([string]$Msg) Write-Host "[MorningBrief-Build]   [OK] $Msg" -ForegroundColor Green }
function Write-Warn { param([string]$Msg) Write-Host "[MorningBrief-Build]   [WARN] $Msg" -ForegroundColor Yellow }
function Write-Err  { param([string]$Msg) Write-Host "[MorningBrief-Build]   [FAIL] $Msg" -ForegroundColor Red }

function Find-BuildPython {
    # 构建用 Python 优先 3.12（稳定，依赖兼容性好）
    # Python 3.14 太新，SQLAlchemy 2.0.x 的 TypingOnly / selectolax 0.3.x 存在兼容性问题
    # 查找顺序：uv 管理 → py launcher → 系统 python（回退，可能不兼容）
    $uvCmd = Get-Command uv -ErrorAction SilentlyContinue
    if ($uvCmd) {
        $pyExe = & uv python find 3.12 2>$null
        if ($pyExe) {
            $pyExe = $pyExe.Trim()
            if (Test-Path $pyExe) { return $pyExe }
        }
    }
    $py312 = & py -3.12 -c "import sys; print(sys.executable)" 2>$null
    if ($py312) {
        $py312 = $py312.Trim()
        if (Test-Path $py312) { return $py312 }
    }
    # 本机未装 py launcher / uv 时，项目运行环境（backend\.venv，已锁定 3.12）
    # 可作为创建构建 venv 的稳定基础解释器，避免回退到 3.14 造成依赖不兼容
    $runtimePy = "backend\.venv\Scripts\python.exe"
    if (Test-Path $runtimePy) {
        $ver = & $runtimePy -c "import sys; print('.'.join(map(str, sys.version_info[:2])))" 2>$null
        if ($ver -and $ver.Trim() -eq "3.12") { return (Resolve-Path $runtimePy).Path }
    }
    Write-Warn "未找到 Python 3.12，回退到系统 python（可能与部分依赖不兼容）"
    return "python"
}

function New-BuildVenv {
    # 重建 venv：仅在 venv 不存在、损坏或 -Clean 时调用
    if (Test-Path $buildVenv) {
        Write-Host "  删除旧的 $buildVenv..." -ForegroundColor DarkGray
        Remove-Item -Recurse -Force $buildVenv -ErrorAction SilentlyContinue
    }
    $pyExe = Find-BuildPython
    Write-Host "  创建新 venv ($pyExe)...（约 10 秒）" -ForegroundColor DarkGray
    New-Item -ItemType Directory -Force -Path (Split-Path -Parent $buildVenv) | Out-Null
    & $pyExe -m venv $buildVenv
    if ($LASTEXITCODE -ne 0) { throw "venv 创建失败，请确认 Python 可用: $pyExe" }
}

function Test-BuildPip {
    # 检查 build venv 的 pip 是否可用
    if (-not (Test-Path $buildPython)) { return $false }
    & $buildPython -m pip --version *> $null
    return ($LASTEXITCODE -eq 0)
}

function Invoke-BuildPip {
    # 封装 pip 调用：失败先原地重试一次（网络抖动），仍失败再按需重建 venv
    param(
        [Parameter(Mandatory)][string[]]$PipArgs,
        [Parameter(Mandatory)][string]$FailureMessage,
        [switch]$RetryAfterRebuild
    )
    $effectiveArgs = @($PipArgs)
    if ($PipArgs[0] -eq "install") {
        # jieba / cos-python-sdk-v5 / crcmod / sgmllib3k 只发 sdist，准备 metadata 时要
        # 临时拉起隔离环境下载 setuptools——PyPI 抖一下就会报
        # "Preparing metadata (pyproject.toml) ... error" / subprocess-exited-with-error，
        # 放大 pip 自带的重试与超时，别让一次抖动打断整轮构建
        $effectiveArgs += @("--retries", "5", "--timeout", "60")
    }
    # 2>&1 把 pip 的 stderr 并进来才看得到报错，但 Windows PowerShell 5.1 会把这些行
    # 变成 ErrorRecord，脚本级 $ErrorActionPreference=Stop 一碰上就抛 NativeCommandError
    # 终止——后面的退出码判定、原地重试、FailureMessage 全成死代码（实际表现：pip 一报错，
    # 脚本就停在 & $buildPython 那行，连 "重建 venv 后重试" 都没打印）。调用期间降为
    # Continue，只按 $LASTEXITCODE 判定。
    $parentEap = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        & $buildPython -m pip @effectiveArgs 2>&1
        if ($LASTEXITCODE -eq 0) { return }
        Write-Warn "pip 命令失败，原地重试一次..."
        & $buildPython -m pip @effectiveArgs 2>&1
        if ($LASTEXITCODE -eq 0) { return }
        if ($RetryAfterRebuild) {
            Write-Warn "pip 命令仍失败，重建 build venv 后重试..."
            New-BuildVenv
            & $buildPython -m pip @effectiveArgs 2>&1
            if ($LASTEXITCODE -eq 0) { return }
        }
    } finally {
        $ErrorActionPreference = $parentEap
    }
    throw $FailureMessage
}

# ============================================================
# -Clean：清理所有缓存
# ============================================================

if ($Clean) {
    Write-Step "[Clean] 清理所有缓存..."
    # node_modules 实体已集中到 $env:NODE_MODULES_HOME（apps/admin-web 处只留 Junction），
    # 清理目标随之改到仓库位置；未设置该变量时退化为只清项目内路径。
    $cleanTargets = @("release\venvs\build", "apps/admin-web\node_modules", "release/MorningBrief", "release/build")
    if ($env:NODE_MODULES_HOME) {
        $cleanTargets += (Join-Path $env:NODE_MODULES_HOME 'otherProjects\MorningBrief\apps\admin-web\node_modules')
    }
    foreach ($p in $cleanTargets) {
        if (Test-Path $p) {
            Write-Host "  删除 $p" -ForegroundColor DarkGray
            Remove-Item -Recurse -Force $p -ErrorAction SilentlyContinue
        }
    }
}

# ============================================================
# 主流程
# ============================================================

Write-Host ""
Write-Host "========================================" -ForegroundColor Cyan
Write-Host "  MorningBrief EXE Build" -ForegroundColor Cyan
Write-Host "========================================" -ForegroundColor Cyan
Write-Host "Repo: $repoRoot"
if ($SkipDeps)      { Write-Host "Mode: SkipDeps（跳过依赖安装）" }
if ($SkipSPA)       { Write-Host "Mode: SkipSPA（跳过 SPA 构建）" }
if ($SkipInstaller) { Write-Host "Mode: SkipInstaller（跳过安装包制作）" }
if ($Clean)         { Write-Host "Mode: Clean（清理缓存重建）" }

# ============== 1. 构建虚拟环境 ==============

Write-Step "[1/6] 准备构建虚拟环境 (release/venvs/build)"
# 不每次删除重建：pip install 对已安装包自动跳过，删除重建会让所有包重新解压
$buildVenvCreated = $false
if (-not (Test-Path $buildPython)) {
    # release/venvs/build 不再长期保留（清理后按需重建）；首次构建需联网安装依赖
    Write-Host "  venv 不存在，首次构建将创建并安装依赖（需联网）" -ForegroundColor DarkGray
    New-BuildVenv
    $buildVenvCreated = $true
} else {
    Write-Host "  venv 已存在，增量更新" -ForegroundColor DarkGray
}

# 健康检查：缺少标记文件说明上次构建中断
# 刚新建的 venv 本就无标记，跳过，避免首次构建连续重建两次
if ((-not $SkipDeps) -and (-not $buildVenvCreated) -and (Test-Path $buildPython) -and (-not (Test-Path $buildReadyMark))) {
    Write-Warn "build venv 缺少健康标记，可能是上次构建中断，重建..."
    New-BuildVenv
}

# pip 可用性检查与修复
if (-not (Test-BuildPip)) {
    Write-Warn "pip 不可用，尝试 ensurepip 修复..."
    & $buildPython -m ensurepip --upgrade *> $null
    if (-not (Test-BuildPip)) {
        Write-Warn "ensurepip 修复失败，重建 build venv..."
        New-BuildVenv
    }
}

# ============== 2. 安装依赖 ==============

if (-not $SkipDeps) {
    Write-Step "[2/6] 安装项目依赖 + PyInstaller"

    # 不再 --upgrade setuptools：PyInstaller 6.22.3 的 Windows 二进制依赖分析会在
    # 隔离子进程里逐个 import 收集到的包，setuptools 84.x 的 _distutils_hack 曾让
    # 子进程原生崩溃（SubprocessDiedError / exit 0xC0020043）。每次构建都拉最新版
    # 还会让工具链版本不可复现；setuptools 随 venv 的原生版本走，运行时也不需要它
    # （已在 MorningBrief.spec 的 excludes 中排除）。
    Invoke-BuildPip -PipArgs @("install", "--upgrade", "pip", "wheel") `
        -FailureMessage "pip 升级失败" -RetryAfterRebuild

    # 安装项目依赖
    $reqFile = "$backendDir\requirements.txt"
    if (Test-Path $reqFile) {
        Invoke-BuildPip -PipArgs @("install", "-r", $reqFile) `
            -FailureMessage "项目依赖安装失败" -RetryAfterRebuild
    } else {
        throw "requirements.txt 不存在: $reqFile"
    }

    # 锁 PyInstaller 版本：打包行为对版本敏感，禁止每次构建隐式升级到未验证版本
    Invoke-BuildPip -PipArgs @("install", "pyinstaller==6.22.3") `
        -FailureMessage "PyInstaller 安装失败"

    # 写入健康标记
    Set-Content -Path $buildReadyMark -Value (Get-Date -Format o) -Encoding UTF8
    Write-OK "依赖安装完成"
} else {
    Write-Step "[2/6] 跳过依赖安装（-SkipDeps）"
}

# 验证 PyInstaller 可用（即使 -SkipDeps 也要确保）
if (-not (Test-Path $buildPyInstaller)) {
    Write-Warn "PyInstaller 未安装，强制安装..."
    Invoke-BuildPip -PipArgs @("install", "pyinstaller==6.22.3") -FailureMessage "PyInstaller 安装失败"
}

# ============== 3. 构建前端 SPA ==============

Write-Step "[3/6] 构建前端 SPA（admin-web）"

$spaIndex = "$frontendDir\dist\index.html"
if ($SkipSPA -and (Test-Path $spaIndex)) {
    Write-Host "  SPA 已存在且 -SkipSPA 已指定，跳过构建" -ForegroundColor DarkGray
} else {
    # 调用独立的前端构建脚本
    $buildFrontendScript = "$PSScriptRoot\build-frontend.ps1"
    if (Test-Path $buildFrontendScript) {
        # T01715：改用 hashtable splatting。数组 splatting 会把元素当 positional value
        # 传递（'-SkipInstall' 不会按参数名解析），而 build-frontend.ps1 带
        # [CmdletBinding()] 且无位置参数 → 「A positional parameter cannot be found
        # that accepts argument '-SkipInstall'」。hashtable 的键才会绑定到具名参数。
        $frontendArgs = @{}
        if ($SkipDeps) { $frontendArgs.SkipInstall = $true }
        & $buildFrontendScript @frontendArgs
        if ($LASTEXITCODE -ne 0) { throw "前端构建失败" }
    } else {
        Write-Warn "build-frontend.ps1 不存在，跳过前端构建"
    }
}

# ============== 3.5 生成构建元信息（git_sha / build_date / version） ==============

Write-Step "[3.5/6] 生成构建元信息（_build_info.py）"

# 在 PyInstaller 打包前刷新版本/日期/SHA，避免「关于」页显示过期的
# git_sha=unknown 与固定 build_date。生成器优先读 backend/VERSION，
# 否则取最近 git tag，再否则兜底 1.0.0；SHA 取自 git rev-parse。
$buildInfoScript = "$backendDir\build_info.py"
if (Test-Path $buildInfoScript) {
    # 2>&1：python 脚本的 warning 走 stderr，Stop 首选项下不合并会被当终止错误
    & $buildPython $buildInfoScript 2>&1
    if ($LASTEXITCODE -ne 0) {
        Write-Warn "build_info.py 执行失败，继续使用 _build_info.py 默认值"
    } else {
        Write-OK "构建元信息已刷新"
    }
} else {
    Write-Warn "build_info.py 不存在，跳过元信息生成（关于页 SHA/日期将为默认值）"
}

# ============== 3.6 确保产品图标存在 ==============
# MorningBrief.spec 的 exe 图标与 installer.iss 的 SetupIconFile 都引用
# release/assets/MorningBrief.ico。首次克隆或 -Clean 后该文件缺失，
# spec 会静默降级为 PyInstaller 默认图标，但 installer.iss 会直接编译失败。
# 缺失时调用 generate-icons.ps1（Windows 自带 .NET GDI+ 绘制，无需额外依赖）。

$setupIconPath = "release\assets\MorningBrief.ico"
if (-not (Test-Path $setupIconPath)) {
    Write-Step "[3.6/6] 产品图标缺失，调用 generate-icons.ps1 生成..."
    $iconScript = Join-Path $PSScriptRoot "generate-icons.ps1"
    if (Test-Path $iconScript) {
        & $iconScript
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $setupIconPath)) {
            Write-Warn "图标生成失败，安装包将回退到 Inno Setup 默认图标（exe 图标不受影响）"
        } else {
            Write-OK "产品图标已生成: $setupIconPath"
        }
    } else {
        Write-Warn "generate-icons.ps1 不存在，跳过图标生成"
    }
}

# ============== 3.7 解析 FFmpeg 公共目录 ==============
# ffmpeg 二进制已从仓库迁至公共目录（多项目共用，约 210MB），MorningBrief.spec
# 通过环境变量 FFMPEG_HOME 定位。旧终端/CI 可能未继承该变量，此处回退读取
# backend/.env 的 FFMPEG_HOME；仍缺失则直接失败，避免打包出无 ffmpeg 的安装包。

if (-not $env:FFMPEG_HOME) {
    Write-Step "[3.7/6] 解析 FFmpeg 公共目录（FFMPEG_HOME）"

    $envPath = Join-Path $backendDir ".env"
    if (Test-Path $envPath) {
        $hit = Select-String -Path $envPath -Pattern '^\s*FFMPEG_HOME\s*=\s*(.+?)\s*$' |
            Select-Object -First 1
        if ($hit) {
            $env:FFMPEG_HOME = $hit.Matches[0].Groups[1].Value.Trim().Trim('"')
        }
    }
    # 兼容历史布局：仓库内仍保留 ffmpeg 时直接使用（home 即 backend/ffmpeg）
    if (-not $env:FFMPEG_HOME -and (Test-Path "$backendDir\ffmpeg\bin\ffmpeg.exe")) {
        $env:FFMPEG_HOME = (Resolve-Path "$backendDir\ffmpeg").Path
    }
    if (-not $env:FFMPEG_HOME -or -not (Test-Path (Join-Path $env:FFMPEG_HOME "bin\ffmpeg.exe"))) {
        Write-Err "未找到 ffmpeg：请设置系统环境变量 FFMPEG_HOME 指向公共 ffmpeg 目录（其下 bin/ 含 ffmpeg.exe）"
        exit 1
    }
    Write-OK "FFMPEG_HOME=$env:FFMPEG_HOME"
}

# ============== 4. PyInstaller 打包 ==============

if ($SkipPack -and (Test-Path "$distDir\MorningBrief.exe")) {
    Write-Step "[4/6] 跳过 PyInstaller 打包（-SkipPack，$distDir\MorningBrief.exe 已存在）"
} else {
    Write-Step "[4/6] 执行 PyInstaller 打包"
    Write-Host "  预计耗时：约 2-5 分钟" -ForegroundColor DarkGray

    # 清理旧产物（dist 每次重建）
    if (Test-Path $distDir) {
        Remove-Item -Recurse -Force $distDir -ErrorAction SilentlyContinue
    }
    if (Test-Path "build") {
        Remove-Item -Recurse -Force "build" -ErrorAction SilentlyContinue
    }
    # 清理 PyInstaller 默认 dist/（历史构建残留）：spec 已改输出到 release/，
    # 旧默认 dist\MorningBrief 不再使用，避免与 release/ 混淆占用空间
    if (Test-Path "dist") {
        Remove-Item -Recurse -Force "dist" -ErrorAction SilentlyContinue
    }

    # 执行 PyInstaller，使用 spec 文件
    # 关键：--distpath "release" 让 COLLECT 输出到 release/MorningBrief，
    # 与 $distDir / installer.iss / start.ps1 完全一致。PyInstaller 6.x 的 COLLECT 不接受
    # distpath 参数，输出目录只能由 --distpath 命令行参数（全局 CONF['distpath']）决定。
    # 关键：PyInstaller 的全部 INFO/Warning 都写 stderr，量很大（数百行）。
    # 原先用 `& pyinstaller ... 2>&1` 把 stderr 并入 PS 管道，会被反压彻底阻塞：子进程 CPU 与磁盘
    # I/O 双双归零、日志停在半句话、不报任何错（实测卡死 88 分钟，且输出接控制台时同样中招）。
    # 改成由操作系统做文件重定向、完全不经过 PowerShell 管道，任何工况都不会阻塞。
    $pyiOutLog = Join-Path $repoRoot "release\build\pyinstaller.stdout.log"
    $pyiErrLog = Join-Path $repoRoot "release\build\pyinstaller.stderr.log"
    New-Item -ItemType Directory -Force -Path (Split-Path $pyiErrLog -Parent) | Out-Null
    Write-Host "  日志输出: release\build\pyinstaller.stderr.log" -ForegroundColor DarkGray

    # 必须用 `python -m PyInstaller` 而不是 Scripts\pyinstaller.exe：
    # venv 的 console-script 入口（pip.exe/pyinstaller.exe 等）把解释器绝对路径
    # 硬编码在 exe 尾部。若 release/venvs/build 是从别的目录/项目拷来的（本机实际发生过，
    # shebang 指向已删除的 20_News 项目），启动器找不到 python 就直接 exit 1
    # 且不打印任何内容——stdout/stderr 全空，只剩脚本抛出的一句打包失败，极难定位。
    # -m 走当前 venv 的 python.exe，与入口路径无关，任何情况下都可靠。

    # 禁用 setuptools 的 distutils shim：84.x 默认 SETUPTOOLS_USE_DISTUTILS=local，
    # 会安装 _distutils_hack 这个 meta_path finder；PyInstaller 的隔离子进程在
    # 导入包列表时它是第一个被导入的模块，是下列原生崩溃的已知不稳定源。
    $env:SETUPTOOLS_USE_DISTUTILS = "stdlib"

    # Windows 的二进制依赖分析会拉起隔离子进程逐个 import 已收集的包，偶发
    # 原生崩溃（SubprocessDiedError，无 Python traceback，exit 0xC0020043）。
    # 这类失败与项目代码无关，清理分析缓存后有界重试一次通常即可通过，
    # 避免整轮发布（含 7 分钟前端构建）前功尽弃。
    $pyiAttempt = 0
    $pyiOk = $false
    while (-not $pyiOk -and $pyiAttempt -lt 2) {
        $pyiAttempt++
        if ($pyiAttempt -gt 1) {
            Write-Warn "隔离子进程崩溃，清理 PyInstaller 分析缓存后重试（第 $pyiAttempt 次）..."
            $pyiWork = Join-Path $repoRoot "release\build\MorningBrief"
            if (Test-Path $pyiWork) { Remove-Item -Recurse -Force $pyiWork -ErrorAction SilentlyContinue }
        }

        # 直接调用而非 Start-Process：Windows PowerShell 5.1 在进程环境存在大小写重复的
        # path 键时（本机实测 Path/path/PATH 三份，由多层 shell 注入累积），
        # Start-Process 内部建字典会抛「已添加项。字典中的关键字"Path"所添加的关键字"path"」，
        # 与构建内容无关却会中断整轮发布。直接调用 + 文件重定向可完全避开，日志同样保留。
        $prevEap = $ErrorActionPreference
        $ErrorActionPreference = 'Continue'
        & $buildPython -m PyInstaller (Join-Path $repoRoot $specFile) --noconfirm --distpath release --workpath (Join-Path $repoRoot "release\build") 1> $pyiOutLog 2> $pyiErrLog
        $pyiExitCode = $LASTEXITCODE
        $ErrorActionPreference = $prevEap

        if ($pyiExitCode -eq 0) {
            $pyiOk = $true
            break
        }

        $pyiCrashed = (Select-String -Path $pyiErrLog -Pattern "SubprocessDiedError" -Quiet -ErrorAction SilentlyContinue)
        if ($pyiCrashed -and $pyiAttempt -lt 2) {
            continue
        }

        Write-Host "  PyInstaller 失败输出（尾部 20 行）:" -ForegroundColor Red
        Get-Content $pyiErrLog -Tail 20 -ErrorAction SilentlyContinue | ForEach-Object {
            Write-Host "    $_" -ForegroundColor DarkGray
        }
        if ($pyiCrashed) {
            Write-Warn "隔离子进程在二进制依赖分析阶段原生崩溃（非代码错误），重试后仍失败：请检查杀软/EDR 拦截与系统内存"
        }
        throw "PyInstaller 打包失败（exit $pyiExitCode，完整日志: $pyiErrLog）"
    }
    Write-OK "PyInstaller 打包完成"
}

# ============== 5. 复制外置资源 ==============

Write-Step "[5/6] 复制外置资源"

# 5.1 .env 配置文件
# 外置到 exe 同目录，优先使用 .env 中的真实密钥
Write-Host "  [5.1] 复制 .env 模板..."
$envTemplate = "$backendDir\.env"
if (Test-Path $envTemplate) {
    Copy-Item -Force $envTemplate "$distDir\.env"
    Write-OK ".env 配置文件已复制"

    # V1.2 起 .env 已无 MYSQL_*/REDIS_* 配置（改为 SQLITE_*/CACHE_*），无需替换
    $envContent = Get-Content "$distDir\.env" -Raw -Encoding UTF8
    # 日志目录改为相对路径（exe 同目录下的 logs）
    $envContent = $envContent -replace 'LOG_DIR=/app/logs', 'LOG_DIR=./logs'
    # 必须以 UTF-8（无 BOM）写回：显式指定编码，否则 PowerShell 默认按系统 ANSI/GBK 读取，
    # 会把 UTF-8 中文误判为 GBK，写出后 .env 中文注释变成乱码
    [System.IO.File]::WriteAllText("$distDir\.env", $envContent, (New-Object System.Text.UTF8Encoding($false)))
    Write-OK ".env 已适配 exe 模式"

    # 去除 .env 的隐藏属性：Windows 下 .env 可能被标记为隐藏，导致资源管理器手动复制
    # 或个别打包方式漏掉该文件，部署后 exe 同级无 .env，WX_APPID 落空
    # （小程序微信登录报 appid missing）。installer.iss 已显式 Source 包含 .env，
    # 此处再去掉隐藏属性作为双保险。
    attrib -H "$distDir\.env" 2>$null
    Write-Host "  [5.1b] 已去除 .env 隐藏属性" -ForegroundColor DarkGray
} else {
    Write-Warn ".env 不存在，跳过 .env 复制"
}

# 5.2 前端 SPA 产物
# 外置到 exe 同目录的 admin-web/dist/，由 FastAPI StaticFiles 服务
Write-Host "  [5.2] 复制前端 SPA 产物..."
$spaSource = "$frontendDir\dist"
$spaTarget = "$distDir\admin-web\dist"
if (Test-Path "$spaSource\index.html") {
    New-Item -ItemType Directory -Force (Split-Path $spaTarget) | Out-Null
    Copy-Item -Recurse -Force $spaSource $spaTarget
    Write-OK "前端 SPA 产物已复制"
} else {
    Write-Warn "前端 SPA 产物不存在（$spaSource），跳过。exe 将无法服务运营后台"
}

# 5.3 数据目录
# 创建空的 logs 和 data 目录，避免首次运行时路径不存在
Write-Host "  [5.3] 创建运行时目录..."
foreach ($d in @("$distDir\logs", "$distDir\data\audio_cache")) {
    New-Item -ItemType Directory -Force $d | Out-Null
}
Write-OK "运行时目录已创建"

# 5.3.0 Sync DB from backend to dist
Write-Host "  [5.3.0] Sync DB..."
$dbSrc = "$repoRoot\\backend\\data\\news.db"
$dbDst = "$distDir\\data\\news.db"
if ((Test-Path $dbSrc) -and (Test-Path "$distDir\\data")) {
    $srcLen = (Get-Item $dbSrc).Length
    if (Test-Path $dbDst) {
        $dstLen = (Get-Item $dbDst).Length
    } else {
        $dstLen = 0
    }
    if ($srcLen -ge 1MB -and $srcLen -ne $dstLen) {
        Copy-Item $dbSrc $dbDst -Force
        Write-OK "DB synced ($([math]::Round($srcLen/1MB,1)) MB)"
    }
}

# 5.3.2 Copy BGM preset files
Write-Host "  [5.3.2] Copy BGM preset files..."
$bgmSrc = "$repoRoot\\backend\\data\\bgm\\preset"
$bgmDst = "$distDir\\data\\bgm\\preset"
if (Test-Path $bgmSrc) {
    # 移除历史bug遗留：目标路径可能被错误创建为同名 FILE（之前
    # Split-Path $bgmDst 仅创建父目录 data/bgm，未创建 preset/，
    # Copy-Item 把源首文件直接写成了叫 "preset" 的文件）。
    # 此处无论 Leaf 还是错误目录，一律强制删除后重建，确保一致。
    if (Test-Path $bgmDst) { Remove-Item -Recurse -Force $bgmDst -ErrorAction SilentlyContinue }
    # 直接创建 $bgmDst（preset 目录），不是它的父目录——Split-Path
    # 取的是 data/bgm，目标不存在时 Copy-Item 会把 source 内容重命名
    # 成叫 $bgmDst 的文件（非目录），这是 bug 根因。
    New-Item -ItemType Directory -Force $bgmDst | Out-Null
    Copy-Item -Path "$bgmSrc\\*" -Destination $bgmDst -Recurse -Force
    $bgmCount = (Get-ChildItem $bgmDst -File).Count
    if ($bgmCount -eq 0) { throw "BGM preset copied 0 files, source=$bgmSrc" }
    Write-OK "BGM preset copied ($bgmCount files)"
} else {
    Write-Warn "BGM preset source not found: $bgmSrc"
}

# 5.3.3 Copy channel assets (T00731 频道预制封面/图标)
# 出厂资产：12 个频道封面等，装入 exe 同级 data/channel_assets，
# 使全新安装的实例 /channel-assets 立即可用（否则频道卡片封面 404）。
# 同一份资产亦由 MorningBrief.spec 打入 _internal（打包态只读源），
# 运行时 lifespan 按需补齐到 data/（升级安装不覆盖已有文件时的兜底）。
Write-Host "  [5.3.3] Copy channel assets..."
$assetSrc = Join-Path $backendDir "data\channel_assets"
$assetDst = Join-Path $distDir "data\channel_assets"
if (Test-Path $assetSrc) {
    New-Item -ItemType Directory -Force $assetDst | Out-Null
    # 仅取图片资产：排除 .backup-*/ 备份目录与 .gitignore 等非资产文件
    $assetFiles = Get-ChildItem -Path $assetSrc -File |
        Where-Object { $_.Extension -match '^\.(jpg|jpeg|png|webp)$' }
    if ($assetFiles.Count -gt 0) {
        $assetFiles | Copy-Item -Destination $assetDst -Force
        $copiedCount = (Get-ChildItem $assetDst -File).Count
        Write-OK "channel assets copied ($copiedCount files)"
    } else {
        Write-Warn "channel_assets 目录内无图片资产，跳过：$assetSrc"
    }
} else {
    Write-Warn "channel assets source not found: $assetSrc"
}

# 5.3.1 Seed 默认管理员（首次启动即可登录）
Write-Host "  [5.3.1] 初始化默认管理员..."
$dbPath = "$distDir\data\news.db"
$seedScript = "$backendDir\seed_admin.py"
if (Test-Path $seedScript) {
    # 必须用 build venv 的 python（bcrypt 等依赖仅装在 release/venvs/build），
    # 不能用裸 python（走系统 python，缺 bcrypt 会 ModuleNotFoundError）。
    # 2>&1：python seed 脚本的 stderr 合并，避免 Stop 首选项误杀
    & $buildPython "$seedScript" "$dbPath" 2>&1
    if ($LASTEXITCODE -eq 0) {
        Write-OK "默认管理员已初始化（口令取 ADMIN_INITIAL_PASSWORD，留空为 admin123）"
    } else {
        Write-Warn "默认管理员初始化失败（seed_admin.py 退出码 $LASTEXITCODE），请检查 release/venvs/build 依赖是否完整"
    }
} else {
    Write-Warn "seed_admin.py 不存在，跳过管理员初始化"
}



# 5.4 数据库启动脚本（V1.2 起已移除：SQLite 嵌入式无需独立启动）

# ============== 6. 生成安装包（Inno Setup） ==============

if ($SkipInstaller) {
    Write-Step "[6/6] 跳过安装包制作（-SkipInstaller）"
} else {
    Write-Step "[6/6] 生成安装包（Inno Setup）"

    # 6.1 查找 ISCC.exe
    function Find-ISCC {
        $cmd = Get-Command iscc -ErrorAction SilentlyContinue
        if ($cmd) { return $cmd.Source }
        $paths = @(
            "C:\Program Files (x86)\Inno Setup 6\ISCC.exe",
            "C:\Program Files\Inno Setup 6\ISCC.exe",
            "$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe"
        )
        foreach ($p in $paths) { if (Test-Path $p) { return $p } }
        return $null
    }

    function Refresh-Path {
        $env:Path = [System.Environment]::GetEnvironmentVariable("Path", "Machine") + ";" + [System.Environment]::GetEnvironmentVariable("Path", "User")
    }

    $iscc = Find-ISCC

    # 6.2 自动安装 Inno Setup（如未安装）
    if (-not $iscc) {
        Write-Host "  Inno Setup 未安装，尝试自动安装..." -ForegroundColor DarkGray

        if (Get-Command winget -ErrorAction SilentlyContinue) {
            Write-Host "  使用 winget 安装..." -ForegroundColor DarkGray
            winget install --id JRSoftware.InnoSetup --silent --accept-package-agreements --accept-source-agreements
            Refresh-Path
            $iscc = Find-ISCC
        }

        if (-not $iscc) {
            Write-Host "  直接下载 Inno Setup 安装包..." -ForegroundColor DarkGray
            $installerUrl = "https://jrsoftware.org/download.php/is.exe"
            $installerFile = "$env:TEMP\innosetup-install.exe"
            try {
                Invoke-WebRequest -Uri $installerUrl -OutFile $installerFile -UseBasicParsing
                Start-Process -FilePath $installerFile -ArgumentList "/VERYSILENT","/SUPPRESSMSGBOXES","/NORESTART","/SP-" -Wait -NoNewWindow
                Refresh-Path
                $iscc = Find-ISCC
            } catch {
                Write-Warn "下载安装失败：$_"
            } finally {
                if (Test-Path $installerFile) { Remove-Item $installerFile -Force -ErrorAction SilentlyContinue }
            }
        }
    }

    # 6.3 自动创建 installer.iss（如不存在）
    if ($iscc -and -not (Test-Path "installer.iss")) {
        Write-Host "  自动创建 installer.iss..." -ForegroundColor DarkGray
        $issTemplate = @"
; Auto-generated by build-exe.ps1
; MorningBrief Inno Setup 安装包配置
#ifndef MyAppVersion
  #define MyAppVersion "1.0.0.0"
#endif
[Setup]
AppName=MorningBrief
AppVersion={#MyAppVersion}
AppPublisher=MorningBrief
DefaultDirName={autopf}\MorningBrief
DefaultGroupName=MorningBrief
; 复用产品图标（release\assets\MorningBrief.ico，与 exe 同源），避免安装包显示 Inno 默认图标
; 若仓库未生成该 ICO（首次克隆），请先运行生成脚本或注释下行，ISCC 会使用默认图标
SetupIconFile=release\assets\MorningBrief.ico
UninstallDisplayIcon={app}\MorningBrief.exe
OutputDir=release
OutputBaseFilename=MorningBrief-Setup-v{#MyAppVersion}
Compression=lzma2
SolidCompression=yes
ArchitecturesAllowed=x64
ArchitecturesInstallIn64BitMode=x64
PrivilegesRequired=admin
DisableProgramGroupPage=yes
[Tasks]
Name: "desktopicon"; Description: "创建桌面快捷方式"; GroupDescription: "附加:"
[Files]
; 打包 release/MorningBrief/ 下所有文件（排除日志和数据）
Source: "release\MorningBrief\*"; DestDir: "{app}"; Excludes: "*.log,logs\*,data\*"; Flags: ignoreversion recursesubdirs createallsubdirs
[Icons]
Name: "{group}\MorningBrief"; Filename: "{app}\MorningBrief.exe"
Name: "{commondesktop}\MorningBrief"; Filename: "{app}\MorningBrief.exe"; Tasks: desktopicon
[Run]
Filename: "{app}\MorningBrief.exe"; Description: "启动 MorningBrief"; Flags: nowait postinstall skipifsilent
"@
        # ISCC 需要 UTF-8 BOM 才能正确解析中文
        [System.IO.File]::WriteAllText("installer.iss", $issTemplate, (New-Object System.Text.UTF8Encoding($true)))
    }

    # 6.4 编译安装包
    if (-not $iscc) {
        # 静默跳过会让一键发布继续挑到 release\ 下旧的 Setup exe，
        # 最终把旧安装包当成本次版本发布。这里必须失败关闭；
        # 只需构建目录的场景应显式传 -SkipInstaller。
        throw "Inno Setup 不可用，无法生成安装包（如需仅构建目录请显式加 -SkipInstaller）"
    } else {
        # 版本号：优先读取 backend/VERSION（与关于页/检查更新同源），缺失时兜底 1.0.0
        $versionFile = "$backendDir\VERSION"
        $version = "1.0.0"
        if (Test-Path $versionFile) {
            $verLine = (Get-Content $versionFile -Encoding UTF8 | Where-Object { $_.Trim() -and -not $_.Trim().StartsWith('#') } | Select-Object -First 1)
            if ($verLine) { $version = $verLine.Trim() }
        }
        Write-Host "  版本号: $version"
        Write-Host "  编译安装包..."
        $setupExe = "release\MorningBrief-Setup-v$version.exe"
        $setupExeFull = Join-Path $repoRoot $setupExe
        $compileStartedAt = Get-Date
        # 2>&1：ISCC 的输出可能走 stderr，ErrorActionPreference=Stop 下不合并会被当终止错误
        & $iscc /DMyAppVersion=$version installer.iss 2>&1
        if ($LASTEXITCODE -ne 0) {
            throw "安装包编译失败（ISCC exit $LASTEXITCODE）"
        }
        if (-not (Test-Path -LiteralPath $setupExeFull)) {
            throw "安装包编译成功但未找到产物: $setupExe"
        }
        $setupItem = Get-Item -LiteralPath $setupExeFull
        if ($setupItem.Length -le 0) {
            throw "安装包产物为空: $setupExe"
        }
        if ($setupItem.LastWriteTime -lt $compileStartedAt.AddSeconds(-5)) {
            throw "安装包产物不是本次编译生成（可能沿用了旧文件）: $setupExe ($($setupItem.LastWriteTime.ToString('yyyy-MM-dd HH:mm:ss')))"
        }
        Write-OK "安装包已生成: $setupExe ($($setupItem.Length) bytes)"
    }
}

# ============== 完成 ==============

$size = (Get-ChildItem -Recurse $distDir | Measure-Object -Property Length -Sum).Sum / 1MB
Write-Host ""
Write-Host "========================================" -ForegroundColor Green
Write-Host "  Build Complete!" -ForegroundColor Green
Write-Host "========================================" -ForegroundColor Green
Write-Host "  产物目录: $distDir"
Write-Host ("  目录大小: {0:N1} MB" -f $size)
Write-Host "  EXE:      $distDir\MorningBrief.exe"
Write-Host ""
Write-Host "  使用方式:" -ForegroundColor Cyan
Write-Host "    1. 编辑 release\MorningBrief\.env 填入实际密钥（JWT_SECRET / LLM_API_KEY / COS_* 等）"
Write-Host "    2. 双击 release\MorningBrief\MorningBrief.exe 启动服务（SQLite 嵌入式，无需外部数据库）"
Write-Host "    3. 访问 http://127.0.0.1:8000/docs"
Write-Host "========================================" -ForegroundColor Green



