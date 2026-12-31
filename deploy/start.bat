@echo off
REM Campus Agent - backend one-click start (P6-03, native jar deployment)
REM Usage: deploy\start.bat [port, default 8080]
setlocal
cd /d "%~dp0.."

set PORT=%1
if "%PORT%"=="" set PORT=8080

if "%JAVA_HOME%"=="" (
  if exist "C:\Program Files\Java\jdk-21.0.12.1\bin\java.exe" (
    set "JAVA_HOME=C:\Program Files\Java\jdk-21.0.12.1"
  ) else (
    echo [deploy] JAVA_HOME not found. Install JDK 21 first.
    exit /b 1
  )
)

if not exist "target\campus-agent-0.1.0-SNAPSHOT.jar" (
  echo [deploy] jar not found, building...
  call mvn -q -DskipTests package
  if errorlevel 1 (
    echo [deploy] build failed, check Maven.
    exit /b 1
  )
)

echo [deploy] starting backend on http://localhost:%PORT%  (stop: deploy\stop.bat %PORT%)
start "campus-backend-%PORT%" "%JAVA_HOME%\bin\java.exe" -jar "target\campus-agent-0.1.0-SNAPSHOT.jar" --server.port=%PORT%

echo [deploy] frontend: serve frontend/dist via Nginx (frontend/nginx.conf),
echo [deploy]           or dev mode: cd frontend ^&^& npm run dev
endlocal
