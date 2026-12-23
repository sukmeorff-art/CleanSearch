@echo off
setlocal
cd /d "%~dp0"

set "CSC=%SystemRoot%\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if not exist "%CSC%" set "CSC=%SystemRoot%\Microsoft.NET\Framework\v4.0.30319\csc.exe"

if not exist "%CSC%" (
    echo [ERROR] Built-in Windows C# compiler ^(csc.exe^) not found.
    pause
    exit /b 1
)

echo Compiling CleanSearch.exe using built-in Windows compiler (0 downloads)...
"%CSC%" /nologo /target:winexe /optimize+ /out:CleanSearch.exe ^
    /r:System.dll ^
    /r:System.Core.dll ^
    /r:System.Drawing.dll ^
    /r:System.Windows.Forms.dll ^
    /r:System.Web.Extensions.dll ^
    /r:System.Speech.dll ^
    /r:System.IO.Compression.dll ^
    /r:System.IO.Compression.FileSystem.dll ^
    CleanSearch.cs

if errorlevel 1 (
    echo [ERROR] Compilation failed.
    pause
    exit /b 1
)

echo.
echo SUCCESS! Built standalone CleanSearch.exe in %~dp0CleanSearch.exe
start "" "%~dp0CleanSearch.exe"
endlocal
