#!/usr/bin/env sh
# Terminal 2 / 3: start one JavaFX client. Run this script twice for user A and user B.
# The server address (default 127.0.0.1:5000) is typed on the login screen.
cd "$(dirname "$0")/.." || exit 1
mvn -q install -DskipTests && mvn -q -pl client javafx:run
