@echo off
rem Raw text client: scripts\run-console.bat [host] [port]
cd /d "%~dp0.."
set HOST=%1
if "%HOST%"=="" set HOST=127.0.0.1
set PORT=%2
if "%PORT%"=="" set PORT=5000
call mvn -q install -DskipTests || exit /b 1
call mvn -q -pl client exec:java -Dexec.args="%HOST% %PORT%"
