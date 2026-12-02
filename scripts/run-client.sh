#!/usr/bin/env sh
# Terminal 2 / 3: start one JavaFX client. Run this script twice for user A and user B.
# The server address (default 127.0.0.1:5000) is typed on the login screen.
#   ./scripts/run-client.sh             build first (terminal 2)
#   ./scripts/run-client.sh --no-build  skip the build (terminal 3, while terminal 2 already built)
# Output goes through hide-macos-noise.sh, which drops harmless lines that macOS / Objective-C
# print for the java process (getApplicationProperty, IMKCFRunLoopWakeUpReliable, objc[...]).
# Always start the client with THIS script: a plain "mvn ... javafx:run" shows those lines again.
cd "$(dirname "$0")/.." || exit 1
if [ "$1" != "--no-build" ]; then
  mvn -q install -DskipTests || exit 1
fi
mvn -q -pl client javafx:run 2>&1 | ./scripts/hide-macos-noise.sh
