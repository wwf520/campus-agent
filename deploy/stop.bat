@echo off
REM Campus Agent - stop backend by port (P6-03)
REM Usage: deploy\stop.bat [port, default 8080]
setlocal
set PORT=%1
if "%PORT%"=="" set PORT=8080

set FOUND=0
for /f "tokens=5" %%a in ('netstat -ano ^| findstr ":%PORT%" ^| findstr "LISTENING"') do (
  echo [deploy] killing PID %%a on port %PORT%
  taskkill /F /PID %%a >nul 2>&1
  set FOUND=1
)
if "%FOUND%"=="0" echo [deploy] no listener on port %PORT%
endlocal
