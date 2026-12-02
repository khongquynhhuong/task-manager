package vn.hust.taskmanager.server;

import java.util.ArrayList;
import java.util.List;

/** A Session without a socket that records what would be written to it. For unit tests. */
class TestSession extends Session {
    final List<String> sent = java.util.Collections.synchronizedList(new ArrayList<>()); // ring timer thread writes too
    String closedReason; // null = still open

    TestSession() {
        super(null);
    }

    TestSession(long userId, String username) {
        super(null);
        login(userId, username);
    }

    @Override
    public void send(String line) {
        sent.add(line);
    }

    @Override
    public void close(String reason) {
        closedReason = reason;
    }
}
