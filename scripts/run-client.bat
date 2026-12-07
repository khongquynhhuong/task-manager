@echo off
rem Terminal 2 / 3: start one JavaFX client. Run twice for user A and user B.
rem   scripts\run-client.bat                              build first (terminal 2), server 127.0.0.1:5000
rem   scripts\run-client.bat --no-build                   skip the build (terminal 3, terminal 2 already built)
rem   scripts\run-client.bat --server 192.168.1.10:5000   server on another machine (LAN demo)
rem The options can be combined in any order. The server address is not shown on the login screen.
setlocal
cd /d "%~dp0.."
set BUILD=1
set SERVER=
:args
if "%~1"=="" goto done
if /i "%~1"=="--no-build" (
  set BUILD=0
  shift
  goto args
)
if /i "%~1"=="--server" (
  set SERVER=%~2
  shift
  shift
  goto args
)
echo unknown option: %~1 (use --no-build, --server ip:port)
exit /b 1
:done
if "%BUILD%"=="1" (
  call mvn -q install -DskipTests || exit /b 1
)
if defined SERVER (
  call mvn -q -pl client javafx:run "-Djavafx.args=--server=%SERVER%"
) else (
  call mvn -q -pl client javafx:run
)
