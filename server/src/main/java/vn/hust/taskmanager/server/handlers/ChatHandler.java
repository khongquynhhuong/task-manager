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
 * UC-17 SEND_CHAT and GET_CHAT_HISTORY. One chat room per project.
 * Messages are stored first, then pushed (EVT|CHAT_MESSAGE) to the other online members,
 * so an offline member reads them later from history (A2). The server sets the timestamp,
 * and the AUTOINCREMENT id gives every client the same order (E5).
 */
public final class ChatHandler {
    private final Database db;
    private final OnlineRegistry online;

    public ChatHandler(Database db, OnlineRegistry online) {
        this.db = db;
        this.online = online;
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.SEND_CHAT, this::send);
        dispatcher.register(Command.GET_CHAT_HISTORY, this::history);
    }

    /** REQ|id|SEND_CHAT|projectId|b64 content -> RES|id|OK|messageId|timestamp (+ EVT|CHAT_MESSAGE to the others) */
    List<String> send(Session session, Message request) throws ProtocolException {
        long projectId = Long.parseLong(request.field(0));
        // Dispatcher already checked 1-2000 after trim; store the trimmed text
        String content = Base64Url.decodeText(request.field(1)).trim();
        long timestamp = System.currentTimeMillis();

        long messageId = db.inTransaction(c -> {
            Access.requireMember(c, projectId, session.userId()); // E3: 402 / 301
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO chat_messages (project_id, sender_id, content, created_at) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, projectId);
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

        // After commit: project event to every other online member (sender gets the RES instead)
        online.sendToProjectMembers(projectId, session.userId(), MessageCodec.event("CHAT_MESSAGE",
                Long.toString(projectId), Long.toString(messageId), session.username(),
                Base64Url.encodeText(content), Long.toString(timestamp)));
        return List.of(Long.toString(messageId), Long.toString(timestamp));
    }

    /**
     * REQ|id|GET_CHAT_HISTORY|projectId|beforeMessageId|limit
     * -> RES|id|OK|count|messageId,senderUsername,b64 content,timestamp|...  (newest first)
     * beforeMessageId 0 = newest; otherwise only ids below it (A1: paging by id stays correct
     * while new messages keep arriving).
     */
    List<String> history(Session session, Message request) throws ProtocolException {
        long projectId = Long.parseLong(request.field(0));
        long before = Long.parseLong(request.field(1));
        int limit = Integer.parseInt(request.field(2));

        List<String> items = db.inTransaction(c -> {
            Access.requireMember(c, projectId, session.userId()); // E3: 402 / 301
            List<String> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT m.id, u.username, m.content, m.created_at FROM chat_messages m"
                            + " JOIN users u ON u.id = m.sender_id"
                            + " WHERE m.project_id = ? AND (? = 0 OR m.id < ?)"
                            + " ORDER BY m.id DESC LIMIT ?")) {
                ps.setLong(1, projectId);
                ps.setLong(2, before);
                ps.setLong(3, before);
                ps.setInt(4, limit);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(MessageCodec.item(Long.toString(rs.getLong(1)), rs.getString(2),
                                Base64Url.encodeText(rs.getString(3)), Long.toString(rs.getLong(4))));
                    }
                }
            }
            return out;
        });
        return MessageCodec.list(items);
    }
}
