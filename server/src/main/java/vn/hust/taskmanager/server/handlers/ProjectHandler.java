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
import vn.hust.taskmanager.server.Session;
import vn.hust.taskmanager.server.db.Database;

/** UC-04 GET_PROJECTS and UC-05 CREATE_PROJECT. */
public final class ProjectHandler {
    private final Database db;

    public ProjectHandler(Database db) {
        this.db = db;
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.GET_PROJECTS, this::getProjects);
        dispatcher.register(Command.CREATE_PROJECT, this::createProject);
    }

    /**
     * RES|id|OK|count|projectId,b64 name,role,memberCount|...
     * Only projects where the user has a project_members row (access enforced on the server), ordered by name.
     */
    List<String> getProjects(Session session, Message request) throws ProtocolException {
        List<String> items = db.inTransaction(c -> {
            List<String> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT p.id, p.name, m.role,"
                            + " (SELECT COUNT(*) FROM project_members x WHERE x.project_id = p.id)"
                            + " FROM project_members m JOIN projects p ON p.id = m.project_id"
                            + " WHERE m.user_id = ? ORDER BY p.name, p.id")) {
                ps.setLong(1, session.userId());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(MessageCodec.item(
                                Long.toString(rs.getLong(1)),
                                Base64Url.encodeText(rs.getString(2)),
                                rs.getString(3),
                                Long.toString(rs.getLong(4))));
                    }
                }
            }
            return out;
        });
        return MessageCodec.list(items); // A1: no projects -> RES|id|OK|0
    }

    /** REQ|id|CREATE_PROJECT|b64 name|b64 description -> RES|id|OK|projectId. No event: nobody else is a member yet. */
    List<String> createProject(Session session, Message request) throws ProtocolException {
        String name = Base64Url.decodeText(request.field(0)).trim();
        String description = request.field(1).isEmpty() ? "" : Base64Url.decodeText(request.field(1)).trim();
        long now = System.currentTimeMillis();

        long projectId = db.inTransaction(c -> {
            long id;
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO projects (name, description, owner_id, created_at) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, name);
                ps.setString(2, description);
                ps.setLong(3, session.userId());
                ps.setLong(4, now);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    id = keys.getLong(1);
                }
            }
            // Same transaction (E4): never a project without its owner as a member (rule 2).
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO project_members (project_id, user_id, role, joined_at) VALUES (?, ?, 'OWNER', ?)")) {
                ps.setLong(1, id);
                ps.setLong(2, session.userId());
                ps.setLong(3, now);
                ps.executeUpdate();
            }
            return id;
        });
        return List.of(Long.toString(projectId));
    }
}
