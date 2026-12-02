@echo off
rem Terminal 2 / 3: start one JavaFX client. Run twice for user A and user B.
cd /d "%~dp0.."
call mvn -q install -DskipTests || exit /b 1
call mvn -q -pl client javafx:run
