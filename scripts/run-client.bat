@echo off
rem Terminal 2 / 3: start one JavaFX client. Run twice for user A and user B.
rem   scripts\run-client.bat             build first (terminal 2)
rem   scripts\run-client.bat --no-build  skip the build (terminal 3, while terminal 2 already built)
rem The server address (default 127.0.0.1:5000) is typed on the login screen.
cd /d "%~dp0.."
if /i "%~1"=="--no-build" goto run
call mvn -q install -DskipTests || exit /b 1
:run
call mvn -q -pl client javafx:run
