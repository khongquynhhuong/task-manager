package vn.hust.taskmanager.server.handlers;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.server.Dispatcher;
import vn.hust.taskmanager.server.OnlineRegistry;
import vn.hust.taskmanager.server.Session;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.security.PasswordHasher;

/**
 * UC-01 REGISTER and UC-02 LOGIN.
 * The Dispatcher has already checked format, session state (204) and every field rule,
 * so here only the business checks remain (201, 202) and the database work.
 */
public final class AuthHandler {
    /** Used when the username does not exist, so a wrong user costs the same time as a wrong password. */
    private static final byte[] DUMMY_SALT = PasswordHasher.newSalt();

    private final Database db;
    private final OnlineRegistry online;

    public AuthHandler(Database db, OnlineRegistry online) {
        this.db = db;
        this.online = online;
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.REGISTER, this::register);
        dispatcher.register(Command.LOGIN, this::login);
        dispatcher.register(Command.LOGOUT, this::logout);
    }

    // ---- UC-19 ----

    /**
     * REQ|id|LOGOUT -> RES|id|OK. Same clean-up as a closed connection (OnlineRegistry.logout):
     * the call ends (peer gets CALL_ENDED|...|PEER_DISCONNECTED), user leaves the online map,
     * session back to logged out. The TCP connection stays open, so another user can log in (A2).
     */
    List<String> logout(Session session, Message request) {
        online.logout(session);
        return List.of();
    }

    // ---- UC-01 ----

    /** REQ|id|REGISTER|username|b64 password|b64 displayName -> RES|id|OK|userId */
    List<String> register(Session session, Message request) throws ProtocolException {
        String username = request.field(0);
        String password = Base64Url.decodeText(request.field(1));
        String displayName = Base64Url.decodeText(request.field(2)).trim(); // stored trimmed (rule: 1-50 after trim)

        // Hash OUTSIDE the transaction: it takes ~0.1 s and SQLite allows only one writer at a time.
        byte[] salt = PasswordHasher.newSalt();
        byte[] hash = PasswordHasher.hash(password, salt);

        long userId = db.inTransaction(c -> {
            if (findUserId(c, username) != 0) {
                throw new ProtocolException(ErrorCode.USERNAME_EXISTS, "username already taken"); // E1
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO users (username, display_name, password_hash, password_salt, created_at)"
                            + " VALUES (?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, username);
                ps.setString(2, displayName);
                ps.setBytes(3, hash);
                ps.setBytes(4, salt);
                ps.setLong(5, System.currentTimeMillis());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    return keys.getLong(1);
                }
            } catch (SQLException e) {
                // E2: someone registered the same name between our SELECT and INSERT -> 201, not 900
                if (Database.isUniqueViolation(e)) {
                    throw new ProtocolException(ErrorCode.USERNAME_EXISTS, "username already taken");
                }
                throw e;
            }
        });
        return List.of(Long.toString(userId)); // the session stays logged out (postcondition)
    }

    // ---- UC-02 ----

    private record UserRow(long id, String displayName, byte[] hash, byte[] salt) {}

    /** REQ|id|LOGIN|username|b64 password -> RES|id|OK|userId|b64 displayName (+ INVITATION events) */
    List<String> login(Session session, Message request) throws ProtocolException {
        String username = request.field(0);
        String password = Base64Url.decodeText(request.field(1));

        UserRow user = db.inTransaction(c -> loadUser(c, username));

        // E1: same code 202 whether the user is missing or the password is wrong,
        // and the same work (one PBKDF2) in both cases, so usernames cannot be probed.
        boolean ok;
        if (user == null) {
            PasswordHasher.hash(password, DUMMY_SALT); // result ignored: only spends the same time
            ok = false;
        } else {
            ok = PasswordHasher.verify(password, user.salt(), user.hash());
        }
        if (!ok) {
            throw new ProtocolException(ErrorCode.INVALID_CREDENTIALS, "wrong username or password");
        }

        // Main flow 3: session AUTHENTICATED + username -> connection in the online map
        session.login(user.id(), username);
        Session old = online.put(username, session);
        if (old != null && old != session) {
            // A2: newest login wins. Step 14/17 clean-up (uploads, call) runs when the old connection closes.
            old.send(MessageCodec.event("SESSION_REPLACED"));
            old.close("session replaced by a new login");
        }

        // A1: one INVITATION event per pending invitation, sent right AFTER the OK
        for (String event : pendingInvitationEvents(user.id())) {
            session.sendAfterResponse(event);
        }
        return List.of(Long.toString(user.id()), Base64Url.encodeText(user.displayName()));
    }

    private static UserRow loadUser(Connection c, String username) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT id, display_name, password_hash, password_salt FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return new UserRow(rs.getLong(1), rs.getString(2), rs.getBytes(3), rs.getBytes(4));
            }
        }
    }

    /** EVT|INVITATION|invitationId|projectId|b64 projectName|ownerUsername (UC-02 A1, same format as UC-07). */
    private List<String> pendingInvitationEvents(long userId) throws ProtocolException {
        return db.inTransaction(c -> {
            List<String> events = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT i.id, p.id, p.name, o.username FROM invitations i"
                            + " JOIN projects p ON p.id = i.project_id"
                            + " JOIN users o ON o.id = p.owner_id"
                            + " WHERE i.invitee_id = ? AND i.status = 'PENDING' ORDER BY i.id")) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        events.add(MessageCodec.event("INVITATION",
                                Long.toString(rs.getLong(1)),
                                Long.toString(rs.getLong(2)),
                                Base64Url.encodeText(rs.getString(3)),
                                rs.getString(4)));
                    }
                }
            }
            return events;
        });
    }

    private static long findUserId(Connection c, String username) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }
}
