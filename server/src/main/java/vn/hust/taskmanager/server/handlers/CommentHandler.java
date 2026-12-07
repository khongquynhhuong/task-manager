package vn.hust.taskmanager.server.handlers;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.server.Dispatcher;
import vn.hust.taskmanager.server.OnlineRegistry;
import vn.hust.taskmanager.server.Session;
import vn.hust.taskmanager.server.db.Database;

/**
 * UC-12 GET_TASK_DESCRIPTION, GET_COMMENTS, GET_ATTACHMENTS and UC-14 ADD_COMMENT (STEP 13).
 * Every command names a task: 403 if it does not exist, then 301 if the sender is not a member
 * of its project (Access.requireTaskMember). Description, comments and files are separate requests
 * so the task opens fast and each part can be refreshed on its own (UC-12 design note).
 */
public final class CommentHandler {
    private final Database db;
    private final OnlineRegistry online;

    public CommentHandler(Database db, OnlineRegistry online) {
        this.db = db;
        this.online = online;
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.GET_TASK_DESCRIPTION, this::getDescription);
        dispatcher.register(Command.GET_COMMENTS, this::getComments);
        dispatcher.register(Command.ADD_COMMENT, this::addComment);
        dispatcher.register(Command.GET_ATTACHMENTS, this::getAttachments);
    }

    // ---- UC-12 ----

    /** REQ|id|GET_TASK_DESCRIPTION|taskId -> RES|id|OK|b64 description  (empty field if none, A1) */
    List<String> getDescription(Session session, Message request) throws ProtocolException {
        long taskId = Long.parseLong(request.field(0));
        String description = db.inTransaction(c -> {
            Access.requireTaskMember(c, taskId, session.userId());                 // E1 403, E2 301
            try (PreparedStatement ps = c.prepareStatement("SELECT description FROM tasks WHERE id = ?")) {
                ps.setLong(1, taskId);
                try (ResultSet rs = ps.executeQuery()) {
                    rs.next();                                                      // exists: checked above
                    return rs.getString(1);
                }
            }
        });
        return List.of(description.isEmpty() ? "" : Base64Url.encodeText(description));
    }

    /** REQ|id|GET_COMMENTS|taskId -> RES|id|OK|count|commentId,authorUsername,b64 content,timestamp|...  (oldest first) */
    List<String> getComments(Session session, Message request) throws ProtocolException {
        long taskId = Long.parseLong(request.field(0));
        List<String> items = db.inTransaction(c -> {
            Access.requireTaskMember(c, taskId, session.userId());                 // E1 403, E2 301
            List<String> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT m.id, u.username, m.content, m.created_at FROM comments m"
                            + " JOIN users u ON u.id = m.author_id WHERE m.task_id = ? ORDER BY m.id")) {
                ps.setLong(1, taskId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(MessageCodec.item(Long.toString(rs.getLong(1)), rs.getString(2),
                                Base64Url.encodeText(rs.getString(3)), Long.toString(rs.getLong(4))));
                    }
                }
            }
            return out;
        });
        return MessageCodec.list(items);                                            // A1: OK|0
    }

    /**
     * REQ|id|GET_ATTACHMENTS|taskId
     * -> RES|id|OK|count|fileId,b64 fileName,fileSize,uploaderUsername,timestamp|...  (newest first)
     */
    List<String> getAttachments(Session session, Message request) throws ProtocolException {
        long taskId = Long.parseLong(request.field(0));
        List<String> items = db.inTransaction(c -> {
            Access.requireTaskMember(c, taskId, session.userId());                 // E1 403, E2 301
            List<String> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT a.id, a.file_name, a.file_size, u.username, a.created_at FROM attachments a"
                            + " JOIN users u ON u.id = a.uploader_id WHERE a.task_id = ? ORDER BY a.id DESC")) {
                ps.setLong(1, taskId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(MessageCodec.item(Long.toString(rs.getLong(1)), Base64Url.encodeText(rs.getString(2)),
                                Long.toString(rs.getLong(3)), rs.getString(4), Long.toString(rs.getLong(5))));
                    }
                }
            }
            return out;
        });
        return MessageCodec.list(items);
    }

    // ---- UC-14 ----

    /**
     * REQ|id|ADD_COMMENT|taskId|b64 content -> RES|id|OK|commentId|timestamp
     * + EVT|COMMENT_ADDED|projectId|taskId|commentId|authorUsername|b64 content|timestamp to the other members.
     * The server sets the timestamp, so comment times do not depend on each user's clock.
     */
    List<String> addComment(Session session, Message request) throws ProtocolException {
        long taskId = Long.parseLong(request.field(0));
        String content = Base64Url.decodeText(request.field(1)).trim();             // 1-2000 after trim (E1, E2)
        long timestamp = System.currentTimeMillis();
        long[] projectId = new long[1];

        long commentId = db.inTransaction(c -> {
            projectId[0] = Access.requireTaskMember(c, taskId, session.userId()).projectId(); // E3 403, E4 301
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO comments (task_id, author_id, content, created_at) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, taskId);
                ps.setLong(2, session.userId());
                ps.setString(3, content);
                ps.setLong(4, timestamp);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    return keys.getLong(1);
                }
            }
        });

        online.sendToProjectMembers(projectId[0], session.userId(), MessageCodec.event("COMMENT_ADDED",
                Long.toString(projectId[0]), Long.toString(taskId), Long.toString(commentId),
                session.username(), Base64Url.encodeText(content), Long.toString(timestamp)));
        return List.of(Long.toString(commentId), Long.toString(timestamp));
    }
}
