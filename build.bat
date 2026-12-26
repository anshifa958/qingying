@echo off
setlocal
pushd "%~dp0" || exit /b 1
set "QY_PS=%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
if exist "%ProgramFiles%\PowerShell\7\pwsh.exe" set "QY_PS=%ProgramFiles%\PowerShell\7\pwsh.exe"
"%QY_PS%" -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0scripts\package-apk.ps1"
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" echo [FAIL] APK build failed. See the error above.
popd
if /I not "%~1"=="--ci" pause
exit /b %RC%
