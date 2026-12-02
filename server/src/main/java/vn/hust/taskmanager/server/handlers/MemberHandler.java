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

/**
 * UC-06 GET_MEMBERS, UC-07 INVITE_MEMBER, UC-08 RESPOND_INVITE.
 * Events: INVITATION goes only to the invitee (personal event); MEMBER_JOINED goes to the
 * other online members of the project (project event); INVITATION_DECLINED only to the owner.
 * Events are sent AFTER the transaction has committed.
 */
public final class MemberHandler {
    private final Database db;
    private final OnlineRegistry online;

    public MemberHandler(Database db, OnlineRegistry online) {
        this.db = db;
        this.online = online;
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.GET_MEMBERS, this::getMembers);
        dispatcher.register(Command.INVITE_MEMBER, this::invite);
        dispatcher.register(Command.RESPOND_INVITE, this::respond);
    }

    // ---- UC-06 ----

    /** RES|id|OK|count|username,b64 displayName,role,online|...  (owner first, then by username) */
    List<String> getMembers(Session session, Message request) throws ProtocolException {
        long projectId = Long.parseLong(request.field(0));
        record Row(String username, String displayName, String role) {}

        List<Row> rows = db.inTransaction(c -> {
            Access.requireMember(c, projectId, session.userId()); // E1 402, E2 301
            List<Row> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT u.username, u.display_name, m.role FROM project_members m"
                            + " JOIN users u ON u.id = m.user_id WHERE m.project_id = ?"
                            + " ORDER BY CASE m.role WHEN 'OWNER' THEN 0 ELSE 1 END, u.username")) {
                ps.setLong(1, projectId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) out.add(new Row(rs.getString(1), rs.getString(2), rs.getString(3)));
                }
            }
            return out;
        });

        List<String> items = new ArrayList<>();
        for (Row r : rows) {
            // online flag = the same online map the server uses to push events and route calls
            items.add(MessageCodec.item(r.username(), Base64Url.encodeText(r.displayName()), r.role(),
                    online.isOnline(r.username()) ? "1" : "0"));
        }
        return MessageCodec.list(items);
    }

    // ---- UC-07 ----

    /** REQ|id|INVITE_MEMBER|projectId|username -> RES|id|OK|invitationId (+ EVT|INVITATION to the invitee) */
    List<String> invite(Session session, Message request) throws ProtocolException {
        long projectId = Long.parseLong(request.field(0));
        String invitee = request.field(1);
        String[] projectName = new String[1];

        long invitationId = db.inTransaction(c -> {
            Access.requireOwner(c, projectId, session.userId());           // E1 402, E2 301 / 302
            projectName[0] = projectName(c, projectId);
            long inviteeId = Access.userId(c, invitee);
            if (inviteeId == 0) {
                throw new ProtocolException(ErrorCode.USER_NOT_FOUND, "no user with that username");   // E4
            }
            if (inviteeId == session.userId()) {
                throw new ProtocolException(ErrorCode.CANNOT_TARGET_SELF, "you cannot invite yourself"); // E3
            }
            if (Access.roleOf(c, projectId, inviteeId) != null) {
                throw new ProtocolException(ErrorCode.ALREADY_MEMBER, invitee + " is already a member"); // E5
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO invitations (project_id, invitee_id, status, created_at) VALUES (?, ?, 'PENDING', ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, projectId);
                ps.setLong(2, inviteeId);
                ps.setLong(3, System.currentTimeMillis());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    return keys.getLong(1);
                }
            } catch (SQLException e) {
                // E6 / E7: unique index one_pending_invitation (also catches a double click)
                if (Database.isUniqueViolation(e)) {
                    throw new ProtocolException(ErrorCode.INVITATION_ALREADY_PENDING,
                            invitee + " already has a pending invitation");
                }
                throw e;
            }
        });

        // Personal event, only if the invitee is online (A1: otherwise pushed at their next login)
        online.sendToUser(invitee, MessageCodec.event("INVITATION",
                Long.toString(invitationId), Long.toString(projectId),
                Base64Url.encodeText(projectName[0]), session.username()));
        return List.of(Long.toString(invitationId));
    }

    // ---- UC-08 ----

    private record Invitation(long projectId, String ownerUsername) {}

    /** REQ|id|RESPOND_INVITE|invitationId|ACCEPT or DECLINE -> RES|id|OK|projectId */
    List<String> respond(Session session, Message request) throws ProtocolException {
        long invitationId = Long.parseLong(request.field(0));
        boolean accept = "ACCEPT".equals(request.field(1));
        String[] displayName = new String[1];

        Invitation inv = db.inTransaction(c -> {
            Invitation found = pendingInvitationFor(c, invitationId, session.userId()); // E1 / E3: 404
            if (accept) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO project_members (project_id, user_id, role, joined_at) VALUES (?, ?, 'MEMBER', ?)")) {
                    ps.setLong(1, found.projectId());
                    ps.setLong(2, session.userId());
                    ps.setLong(3, System.currentTimeMillis());
                    ps.executeUpdate();
                }
                displayName[0] = displayNameOf(c, session.userId());
            }
            try (PreparedStatement ps = c.prepareStatement("UPDATE invitations SET status = ? WHERE id = ?")) {
                ps.setString(1, accept ? "ACCEPTED" : "DECLINED");
                ps.setLong(2, invitationId);
                ps.executeUpdate();
            }
            return found;
        });

        if (accept) {
            // Project event: every other online member adds the new name (UC-06 A1)
            online.sendToProjectMembers(inv.projectId(), session.userId(), MessageCodec.event("MEMBER_JOINED",
                    Long.toString(inv.projectId()), session.username(), Base64Url.encodeText(displayName[0])));
        } else {
            // A1: only the owner hears about a decline
            online.sendToUser(inv.ownerUsername(), MessageCodec.event("INVITATION_DECLINED",
                    Long.toString(invitationId), Long.toString(inv.projectId()), session.username()));
        }
        return List.of(Long.toString(inv.projectId()));
    }

    /**
     * The invitation if it exists, is PENDING and is addressed to userId; otherwise 404.
     * One code for all three cases, so other users' invitations cannot be probed.
     */
    private static Invitation pendingInvitationFor(Connection c, long invitationId, long userId)
            throws SQLException, ProtocolException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT i.project_id, o.username FROM invitations i"
                        + " JOIN projects p ON p.id = i.project_id JOIN users o ON o.id = p.owner_id"
                        + " WHERE i.id = ? AND i.invitee_id = ? AND i.status = 'PENDING'")) {
            ps.setLong(1, invitationId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new ProtocolException(ErrorCode.INVITATION_NOT_FOUND, "invitation is no longer valid");
                }
                return new Invitation(rs.getLong(1), rs.getString(2));
            }
        }
    }

    private static String projectName(Connection c, long projectId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT name FROM projects WHERE id = ?")) {
            ps.setLong(1, projectId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }

    private static String displayNameOf(Connection c, long userId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT display_name FROM users WHERE id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getString(1);
            }
        }
    }
}
