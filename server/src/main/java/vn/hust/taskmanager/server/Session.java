package vn.hust.taskmanager.server;

/**
 * State kept for ONE TCP connection (the protocol is stateful: log in once,
 * later commands carry no credentials).
 *
 *  - loggedIn user: userId + username, or none (logged out)
 *  - link to its ClientHandler (to send responses/events)
 *  - open uploads of this session (step 14), current call id (step 17)
 *
 * Read by the connection's own thread and by other threads (events, logs),
 * so the fields are volatile.
 */
public class Session {
    private final ClientHandler handler; // null in unit tests
    private volatile long userId;         // 0 = logged out
    private volatile String username;     // null = logged out

    public Session(ClientHandler handler) {
        this.handler = handler;
    }

    public boolean isLoggedIn() {
        return username != null;
    }

    /** Called by the LOGIN handler (step 07) after the password is checked. */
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
}
