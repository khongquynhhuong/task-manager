#!/usr/bin/env sh
# Terminal 1: build once, then start the server (TCP 5000, UDP 5001). Logs also go to logs/server.log.
cd "$(dirname "$0")/.." || exit 1
mvn -q install -DskipTests && mvn -q -pl server exec:java -Dexec.args="--tcp-port 5000 --udp-port 5001 --data ./data"
