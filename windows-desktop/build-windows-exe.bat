@echo off
setlocal
cd /d "%~dp0"

where jpackage >nul 2>&1
if errorlevel 1 (
    echo [ERROR] JDK 'jpackage' was not found on PATH. Install Temurin/Oracle JDK 17+ and reopen your terminal.
    exit /b 1
)

where gradle >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Gradle was not found on PATH. Install Gradle 8+ (e.g. winget install Gradle.Gradle) and reopen your terminal.
    exit /b 1
)

if /I "%~1"=="--installer" (
    echo Building Windows CleanSearch.exe installer (requires WiX Toolset)...
    call gradle packageWindowsInstaller
    if errorlevel 1 exit /b %errorlevel%
    echo Done! Installer created under: %~dp0build\windows-installer\
) else (
    echo Building standalone portable Windows CleanSearch.exe...
    call gradle packageWindowsExe
    if errorlevel 1 exit /b %errorlevel%
    echo Done! Standalone executable created at: %~dp0build\windows-dist\CleanSearch\CleanSearch.exe
)
endlocal
