#!/usr/bin/env sh
# Raw text client for testing the server: ./scripts/run-console.sh [host] [port]
cd "$(dirname "$0")/.." || exit 1
mvn -q install -DskipTests && mvn -q -pl client exec:java -Dexec.args="${1:-127.0.0.1} ${2:-5000}"
