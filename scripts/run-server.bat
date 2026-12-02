@echo off
rem Terminal 1: build once, then start the server (TCP 5000, UDP 5001).
cd /d "%~dp0.."
call mvn -q install -DskipTests || exit /b 1
call mvn -q -pl server exec:java -Dexec.args="--tcp-port 5000 --udp-port 5001 --data ./data"
