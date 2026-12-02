package vn.hust.taskmanager.server;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.server.db.Database;

/**
 * username -> Session of every logged-in user (shared by all client threads,
 * so use a ConcurrentHashMap).
 *
 * Used for:
 *  - one session per user: a new LOGIN replaces the old one (EVT|SESSION_REPLACED, UC-02 A2)
 *  - pushing events: sendToProjectMembers(projectId, exceptUserId, line) and sendToUser(username, line)
 *    (14.0 "Events": other online members of the project; invitations and calls only to the user concerned)
 *  - USER_OFFLINE / USER_BUSY checks for calls (step 17)
 *
 * Feature steps only call it. Build event lines with MessageCodec.event(...), and send them
 * AFTER db.inTransaction(...) has returned, so nobody hears about a change that was rolled back.
 */
public class OnlineRegistry {
    private final ConcurrentHashMap<String, Session> online = new ConcurrentHashMap<>();
    private final Database db;
    private final List<Consumer<Session>> logoutListeners = new CopyOnWriteArrayList<>();

    public OnlineRegistry(Database db) {
        this.db = db;
    }

    /** Clean-up that must run when a session ends (CallManager: end its call). */
    public void addLogoutListener(Consumer<Session> listener) {
        logoutListeners.add(listener);
    }

    /**
     * THE shared clean-up for UC-19 step 2, used in 3 cases: LOGOUT, the app closed (read() = -1)
     * and the connection lost (45 s idle). Ends the session's call (peer gets PEER_DISCONNECTED),
     * removes the user from the online map, sets the session to logged out.
     * Open uploads (UC-15, step 14) are added here as another listener.
     */
    public void logout(Session session) {
        if (!session.isLoggedIn()) return;
        for (Consumer<Session> l : logoutListeners) {
            l.accept(session);
        }
        remove(session.username(), session); // only if not already replaced by a newer login
        session.logout();
    }

    /** Marks the user online on this session. Returns the session it replaced, or null. */
    public Session put(String username, Session session) {
        return online.put(username, session); // atomic: two LOGINs at once still leave exactly one
    }

    /**
     * Removes the user ONLY if the map still points to this session. When an old session is
     * replaced and then closes, it must not remove the NEW session of the same user.
     */
    public void remove(String username, Session session) {
        if (username != null) online.remove(username, session);
    }

    public Session get(String username) {
        return online.get(username);
    }

    public boolean isOnline(String username) {
        return online.containsKey(username);
    }

    /** Push one line to one user if online (invitation, call events). Offline -> nothing. */
    public void sendToUser(String username, String line) {
        Session s = online.get(username);
        if (s != null) s.send(line);
    }

    /** Push one line to every ONLINE member of the project except exceptUserId (usually the sender). */
    public void sendToProjectMembers(long projectId, long exceptUserId, String line) throws ProtocolException {
        for (String username : memberUsernames(projectId, exceptUserId)) {
            sendToUser(username, line);
        }
    }

    private List<String> memberUsernames(long projectId, long exceptUserId) throws ProtocolException {
        return db.inTransaction(c -> {
            List<String> names = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT u.username FROM project_members m JOIN users u ON u.id = m.user_id"
                            + " WHERE m.project_id = ? AND m.user_id <> ?")) {
                ps.setLong(1, projectId);
                ps.setLong(2, exceptUserId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) names.add(rs.getString(1));
                }
            }
            return names;
        });
    }
}
