@echo off
chcp 936 >nul 2>&1
setlocal enabledelayedexpansion

cd /d "%~dp0.."

echo ========================================
echo   MorningBrief One-Click Publish
echo ========================================
echo.
echo Steps:
echo   0. Preflight: token / git / PowerShell / Python / remote / worktree / Android
echo   1. Build EXE + Inno Setup installer (strict version lock; skip with MB_SKIP_BUILD=1)
echo   2. Verify/select release\MorningBrief-Setup-v<version>.exe
echo   3. Build signed Android APK + AAB (skip with MB_SKIP_ANDROID=1)
echo   4. Generate release notes (git log, if missing)
echo   5. Create GitHub Release + upload installer / APK / AAB
echo.
echo Output: GitHub Release tag = installer version
echo Env   : MB_SKIP_BUILD=1 MB_SKIP_ANDROID=1 MB_ANDROID_RUN_TESTS=1 MB_ANDROID_ONLINE=1 MB_ALLOW_DIRTY=1 MB_NO_PAUSE=1 GH_DRY_RUN=1
echo.

REM ---------- paths ----------
set "ROOT=%CD%"
set "ENV_FILE=%ROOT%\.env"
set "RELEASE_DIR=%ROOT%\release"
set "PUBLISH_PY=%~dp0publish-release.py"
set "SETUP_EXE="
set "ANDROID_APK="
set "ANDROID_AAB="

REM ---------- 0) preflight checks (fail fast before any write) ----------
echo [0/5] Preflight checks...

REM 0.1 git
where git >nul 2>nul
if errorlevel 1 ( echo [FAIL] git not found in PATH & goto :fail )
for /f "tokens=*" %%v in ('git --version 2^>nul') do echo   [OK]   %%v

REM 0.2 PowerShell: version bump and build steps are PowerShell scripts
where powershell >nul 2>nul
if errorlevel 1 ( echo [FAIL] PowerShell not found in PATH & goto :fail )
echo   [OK]   PowerShell available

REM 0.3 Python: publish-release.py is the REST fallback when gh is absent
set "PYEXE="
where python >nul 2>nul
if not errorlevel 1 set "PYEXE=python"
if defined PYEXE goto :python_ready
where python3 >nul 2>nul
if not errorlevel 1 set "PYEXE=python3"
:python_ready
if defined PYEXE ( echo   [OK]   Python: !PYEXE! ) else ( echo [FAIL] Python not found in PATH & goto :fail )

REM 0.4 token: environment first, then repo-root .env; never echo the value
if not defined GH_TOKEN (
    for /f "tokens=1,* delims==" %%a in ('findstr /i "^GH_TOKEN=" "%ENV_FILE%" 2^>nul') do set "GH_TOKEN=%%b"
)
if not defined GITHUB_TOKEN (
    for /f "tokens=1,* delims==" %%a in ('findstr /i "^GITHUB_TOKEN=" "%ENV_FILE%" 2^>nul') do set "GITHUB_TOKEN=%%b"
)
if defined GH_TOKEN set "GH_TOKEN=!GH_TOKEN:"=!"
if defined GITHUB_TOKEN set "GITHUB_TOKEN=!GITHUB_TOKEN:"=!"
if not defined GH_TOKEN if defined GITHUB_TOKEN set "GH_TOKEN=!GITHUB_TOKEN!"
if defined GH_TOKEN (
    echo   [OK]   GitHub token loaded from environment or .env
) else (
    echo   [WARN] no GH_TOKEN found - git credential store will be tried
)

REM 0.5 gh CLI is optional: publish-release.py falls back to GitHub REST
where gh >nul 2>nul
if not errorlevel 1 (
    echo   [OK]   gh CLI available
) else (
    echo   [OK]   gh CLI absent - will use GitHub REST with token
)

REM 0.6 remote must be a GitHub repository
set "ORIGIN="
for /f "tokens=*" %%u in ('git -C "%ROOT%" remote get-url origin 2^>nul') do set "ORIGIN=%%u"
if not defined ORIGIN ( echo [FAIL] git remote origin is missing & goto :fail )
echo "!ORIGIN!" | findstr /i "github.com" >nul
if errorlevel 1 ( echo [FAIL] origin is not github.com: !ORIGIN! & goto :fail )
echo   [OK]   GitHub remote: !ORIGIN!

REM 0.7 worktree: build-hook version files are generated on every build,
REM     so they are allow-listed; any other uncommitted change blocks publish.
set "DIRTY_COUNT=0"
for /f "delims=" %%l in ('git -C "%ROOT%" status --porcelain ^| findstr /v /c:"backend/VERSION" /c:"backend/app/_build_info.py" /c:"package.json" 2^>nul') do set /a DIRTY_COUNT+=1
if !DIRTY_COUNT! EQU 0 (
    echo   [OK]   worktree clean
) else (
    echo   [WARN] worktree has !DIRTY_COUNT! unexpected uncommitted files
    if not defined GH_DRY_RUN if not defined MB_ALLOW_DIRTY (
        echo [FAIL] commit or stash changes first, or set MB_ALLOW_DIRTY=1
        goto :fail
    )
)

REM 0.8 branch warning
set "BRANCH="
for /f "tokens=*" %%b in ('git -C "%ROOT%" rev-parse --abbrev-ref HEAD 2^>nul') do set "BRANCH=%%b"
if defined BRANCH if /i not "!BRANCH!"=="main" echo   [WARN] current branch is !BRANCH!, not main

REM 0.9 desktop build scripts must exist when a build is requested
if defined MB_SKIP_BUILD goto :desktop_checked
if not exist "%~dp0prebuild-version.ps1" ( echo [FAIL] missing prebuild-version.ps1 & goto :fail )
if not exist "%~dp0build-exe.ps1" ( echo [FAIL] missing build-exe.ps1 & goto :fail )
echo   [OK]   build scripts present
:desktop_checked

REM 0.10 Android toolchain: skipped only when MB_SKIP_ANDROID is set
if defined MB_SKIP_ANDROID goto :android_checked
if not exist "%~dp0build-android-release.ps1" ( echo [FAIL] missing build-android-release.ps1 & goto :fail )
if not exist "%ROOT%\apps\android\gradlew.bat" ( echo [FAIL] missing apps\android\gradlew.bat & goto :fail )
echo   [OK]   Android build script + gradlew present
set "JDK17_FOUND="
if exist "D:\Tools\Android\jdk17\bin\java.exe" set "JDK17_FOUND=D:\Tools\Android\jdk17"
if not defined JDK17_FOUND for /d %%d in ("D:\tools\Java\*17*") do if not defined JDK17_FOUND if exist "%%~fd\bin\java.exe" set "JDK17_FOUND=%%~fd"
if not defined JDK17_FOUND for /d %%d in ("D:\Tools\Java\*17*") do if not defined JDK17_FOUND if exist "%%~fd\bin\java.exe" set "JDK17_FOUND=%%~fd"
if defined JDK17_FOUND (
    echo   [OK]   JDK 17 toolchain found: !JDK17_FOUND!
) else (
    echo   [WARN] JDK 17 not found under D:\Tools\Android\jdk17 or D:\tools\Java - build-android-release.ps1 will try JAVA_HOME
)
:android_checked
echo.

REM ---------- 1) build (optional, skipped when MB_SKIP_BUILD is set) ----------
if defined MB_SKIP_BUILD goto :skip_desktop_build
echo [1/5] Building EXE + installer...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0prebuild-version.ps1"
if errorlevel 1 ( echo [ERROR] version bump failed & goto :fail )
set "BUILD_VER="
set /p "BUILD_VER="<"backend\VERSION"
if not defined BUILD_VER ( echo [ERROR] cannot read version from backend\VERSION & goto :fail )
echo   Build version : !BUILD_VER!
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build-exe.ps1" %*
if errorlevel 1 ( echo [ERROR] build failed & goto :fail )
REM Never fall back to a stale installer when a build was requested.
set "VER=!BUILD_VER!"
set "SETUP_EXE=%RELEASE_DIR%\MorningBrief-Setup-v!VER!.exe"
if not exist "!SETUP_EXE!" ( echo [ERROR] installer not produced for !VER!: !SETUP_EXE! & goto :fail )
echo   Installer: !SETUP_EXE!
echo   Version : !VER!
goto :desktop_ready

:skip_desktop_build
echo [1/5] MB_SKIP_BUILD set - reusing newest existing installer
REM ---------- 2) locate newest installer (skip-build path only) ----------
echo [2/5] Locating installer...
for /f "delims=" %%f in ('dir /b /o:-d "%RELEASE_DIR%\MorningBrief-Setup-v*.exe" 2^>nul') do (
    if not defined SETUP_EXE set "SETUP_EXE=%RELEASE_DIR%\%%f"
)
if not defined SETUP_EXE ( echo [ERROR] no MorningBrief-Setup-v*.exe found in release\ & goto :fail )
echo   Installer: %SETUP_EXE%
echo   [WARN] MB_SKIP_BUILD=1: publishing an existing installer without a freshness check

REM ---------- extract version from installer filename ----------
for %%f in ("%SETUP_EXE%") do set "SETUP_BASE=%%~nf"
for /f "delims=" %%v in ('powershell -NoProfile -Command "$b='%SETUP_BASE%' -replace '^MorningBrief-Setup-v','' -replace '\.exe$',''; $b"') do set "VER=%%v"
if not defined VER ( echo [ERROR] cannot parse version from %SETUP_BASE% & goto :fail )
echo   Version : %VER%

:desktop_ready

REM ---------- 3) Android release build (optional) ----------
echo [3/5] Building Android release...
set "ANDROID_APK=%RELEASE_DIR%\MorningBrief-Android-v%VER%.apk"
set "ANDROID_AAB=%RELEASE_DIR%\MorningBrief-Android-v%VER%.aab"
if defined MB_SKIP_ANDROID (
    echo   MB_SKIP_ANDROID set - reusing existing APK / AAB
) else (
    if defined GH_DRY_RUN (
        echo   [DRY-RUN] skip Android Gradle build
    ) else (
        set "ANDROID_FLAGS="
        if defined MB_ANDROID_RUN_TESTS set "ANDROID_FLAGS=!ANDROID_FLAGS! -RunTests"
        if defined MB_ANDROID_ONLINE set "ANDROID_FLAGS=!ANDROID_FLAGS! -Online"
        powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build-android-release.ps1" -Version "%VER%" !ANDROID_FLAGS!
        if errorlevel 1 ( echo [ERROR] Android build failed & goto :fail )
    )
)
if exist "%ANDROID_APK%" ( echo   APK     : %ANDROID_APK% ) else ( echo   APK     : not built )
if exist "%ANDROID_AAB%" ( echo   AAB     : %ANDROID_AAB% ) else ( echo   AAB     : not built )

REM ---------- 4) release notes ----------
echo [4/5] Preparing release notes...
set "NOTES=%CD%\release-notes-%VER%.md"
set "AUTO_NOTES=%CD%\release-notes-%VER%.auto.md"
if not exist "%NOTES%" (
    set "NOTES=%AUTO_NOTES%"
    echo   notes missing, generating from git log...
    (
        echo # MorningBrief %VER%
        echo.
        echo Auto-generated release notes from git history. Replace with release-notes-%VER%.md for curated notes.
        echo.
        git -C "%CD%" log --no-merges --oneline -20 2>nul
    ) > "%AUTO_NOTES%"
)
echo   Notes   : %NOTES%

REM ---------- DRY RUN notice ----------
if defined GH_DRY_RUN ( echo   [DRY-RUN] will NOT create Release or upload assets )

REM ---------- 5) publish ----------
echo [5/5] Publishing to GitHub Releases...
set "GH_TAG=%VER%"
"!PYEXE!" "%PUBLISH_PY%" "%SETUP_EXE%" "%NOTES%" "MorningBrief-Setup-v%VER%.exe"
if errorlevel 1 ( echo [ERROR] publish failed - check GH_TOKEN / git credential for github.com & goto :fail )
if exist "%ANDROID_APK%" (
    echo   Uploading APK...
    "!PYEXE!" "%PUBLISH_PY%" "%ANDROID_APK%" "%NOTES%" "MorningBrief-Android-v%VER%.apk"
    if errorlevel 1 ( echo [ERROR] APK upload failed & goto :fail )
)
if exist "%ANDROID_AAB%" (
    echo   Uploading AAB...
    "!PYEXE!" "%PUBLISH_PY%" "%ANDROID_AAB%" "%NOTES%" "MorningBrief-Android-v%VER%.aab"
    if errorlevel 1 ( echo [ERROR] AAB upload failed & goto :fail )
)

echo.
echo ========================================
echo   Publish Complete!
echo ========================================
echo   Release: https://github.com/wangnan05563/MorningBrief/releases/tag/%VER%
echo   Assets : MorningBrief-Setup-v%VER%.exe
if exist "%ANDROID_APK%" echo            MorningBrief-Android-v%VER%.apk
if exist "%ANDROID_AAB%" echo            MorningBrief-Android-v%VER%.aab
echo.
if not defined MB_NO_PAUSE pause >nul
exit /b 0

:fail
if not defined MB_NO_PAUSE pause
exit /b 1
