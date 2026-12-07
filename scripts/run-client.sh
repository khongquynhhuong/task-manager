#!/usr/bin/env sh
# Terminal 2 / 3: start one JavaFX client. Run this script twice for user A and user B.
#   ./scripts/run-client.sh                                build first (terminal 2), server 127.0.0.1:5000
#   ./scripts/run-client.sh --no-build                     skip the build (terminal 3, terminal 2 already built)
#   ./scripts/run-client.sh --server 192.168.1.10:5000     server on another machine (LAN demo)
# The options can be combined in any order. The server address is not shown on the login screen.
# Output goes through hide-macos-noise.sh, which drops harmless lines that macOS / Objective-C
# print for the java process (getApplicationProperty, IMKCFRunLoopWakeUpReliable, objc[...]).
# Always start the client with THIS script: a plain "mvn ... javafx:run" shows those lines again.
cd "$(dirname "$0")/.." || exit 1
BUILD=1
SERVER=""
while [ $# -gt 0 ]; do
  case "$1" in
    --no-build) BUILD=0 ;;
    --server) shift; SERVER="$1" ;;
    --server=*) SERVER="${1#--server=}" ;;
    *) echo "unknown option: $1 (use --no-build, --server ip:port)"; exit 1 ;;
  esac
  shift
done
if [ "$BUILD" = 1 ]; then
  mvn -q install -DskipTests || exit 1
fi
if [ -n "$SERVER" ]; then
  mvn -q -pl client javafx:run -Djavafx.args="--server=$SERVER" 2>&1 | ./scripts/hide-macos-noise.sh
else
  mvn -q -pl client javafx:run 2>&1 | ./scripts/hide-macos-noise.sh
fi
