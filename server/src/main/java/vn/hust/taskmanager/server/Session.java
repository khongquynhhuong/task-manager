package vn.hust.taskmanager.server;

import java.util.ArrayList;
import java.util.List;

/**
 * State kept for ONE TCP connection (the protocol is stateful: log in once,
 * later commands carry no credentials).
 *
 *  - loggedIn user: userId + username, or none (logged out)
 *  - link to its ClientHandler (to send responses/events)
 *  - lines to send right AFTER the current response (UC-02 A1: INVITATION events follow the OK)
 *  - open uploads of this session (step 14), current call id (step 17)
 *
 * Read by the connection's own thread and by other threads (events, logs),
 * so the fields are volatile. send() and close() are overridable for unit tests.
 */
public class Session {
    private final ClientHandler handler; // null in unit tests
    private volatile long userId;         // 0 = logged out
    private volatile String username;     // null = logged out
    private final List<String> afterResponse = new ArrayList<>(); // only touched by the own thread

    public Session(ClientHandler handler) {
        this.handler = handler;
    }

    public boolean isLoggedIn() {
        return username != null;
    }

    /** Called by the LOGIN handler after the password is checked. */
    public void login(long userId, String username) {
        this.userId = userId;
        this.username = username;
    }

    /** Called by LOGOUT (step 20) and when the connection closes. */
    public void logout() {
        this.username = null;
        this.userId = 0;
    }

    public long userId() {
        return userId;
    }

    /** Username, or null when logged out. */
    public String username() {
        return username;
    }

    public ClientHandler handler() {
        return handler;
    }

    /** Sends one line (event or response) to this connection. */
    public void send(String line) {
        if (handler != null) handler.send(line);
    }

    /** Closes this connection (e.g. replaced by a newer login). */
    public void close(String reason) {
        if (handler != null) handler.close(reason);
    }

    /**
     * Queues a line that must be sent right after the response of the request being handled.
     * A handler cannot send it itself: its OK is only written once it returns.
     */
    public void sendAfterResponse(String line) {
        afterResponse.add(line);
    }

    /** Called by ClientHandler after writing the response. Returns and clears the queue. */
    public List<String> takeAfterResponse() {
        List<String> lines = List.copyOf(afterResponse);
        afterResponse.clear();
        return lines;
    }
}
