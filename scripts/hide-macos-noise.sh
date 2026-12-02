#!/usr/bin/env sh
# Filter used by run-client.sh: reads the client output on stdin and drops the lines that
# macOS itself prints for the java process, which are not part of our protocol log:
#   2026-12-03 00:37:35.627 java[66145:31909833] ERROR: getApplicationProperty: ...   (AppKit, NSLog format)
#   2026-12-03 00:37:35.628 java[66145:31909833] error messaging the mach port for IMK...  (keyboard input service)
#   objc[61431]: Class ... is implemented in both ...                                  (Objective-C runtime, webcam driver)
# Our WireLog lines start with "HH:mm:ss.SSS [", Java exceptions with "Exception" or a tab:
# neither matches, so they are always shown.
exec grep -v --line-buffered -E \
  -e '^[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9:.]+ java\[[0-9]+:[0-9a-fx]+\] ' \
  -e '^objc\[[0-9]+\]: '
