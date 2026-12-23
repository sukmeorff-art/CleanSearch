# Builds a standalone Windows CleanSearch.exe (portable app-image with bundled JRE)
# Requirements on Windows 10/11: JDK 17+ (with jpackage) and Gradle 8+ on PATH.
param(
    [switch]$Installer
)

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Push-Location $ScriptDir

try {
    if (-not (Get-Command jpackage -ErrorAction SilentlyContinue)) {
        Write-Error "JDK 'jpackage' was not found on PATH. Install Temurin/Oracle JDK 17+ and ensure %JAVA_HOME%\bin is in PATH."
    }

    if (-not (Get-Command gradle -ErrorAction SilentlyContinue)) {
        Write-Error "Gradle was not found on PATH. Install Gradle 8.5+ (e.g., 'winget install Gradle.Gradle') and re-run."
    }

    if ($Installer) {
        Write-Host "Building Windows CleanSearch.exe installer (requires WiX Toolset)..." -ForegroundColor Cyan
        gradle packageWindowsInstaller
        Write-Host "Done! Installer created under: $ScriptDir\build\windows-installer\" -ForegroundColor Green
    } else {
        Write-Host "Building standalone portable Windows CleanSearch.exe..." -ForegroundColor Cyan
        gradle packageWindowsExe
        $ExePath = Join-Path $ScriptDir "build\windows-dist\CleanSearch\CleanSearch.exe"
        Write-Host "Done! Standalone executable created at: $ExePath" -ForegroundColor Green
    }
} finally {
    Pop-Location
}
