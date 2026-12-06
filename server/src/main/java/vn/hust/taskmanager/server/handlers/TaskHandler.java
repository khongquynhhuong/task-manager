package vn.hust.taskmanager.server.handlers;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.server.Dispatcher;
import vn.hust.taskmanager.server.OnlineRegistry;
import vn.hust.taskmanager.server.Session;
import vn.hust.taskmanager.server.db.Database;

/**
 * UC-09 CREATE_TASK, UC-10 ASSIGN_TASK, UC-11 GET_TASKS (STEP 11) and UC-13 UPDATE_TASK_STATUS (STEP 13).
 *
 * The Dispatcher has already checked every field rule, including startDate &lt;= dueDate,
 * so only the business checks are left: task / project exists, member, owner, assignee is a member.
 * Events (TASK_CREATED, TASK_ASSIGNED) go to the OTHER online members, after the commit;
 * the sender learns the result from its RES.
 */
public final class TaskHandler {
    private final Database db;
    private final OnlineRegistry online;

    public TaskHandler(Database db, OnlineRegistry online) {
        this.db = db;
        this.online = online;
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.CREATE_TASK, this::createTask);
        dispatcher.register(Command.ASSIGN_TASK, this::assignTask);
        dispatcher.register(Command.GET_TASKS, this::getTasks);
        dispatcher.register(Command.UPDATE_TASK_STATUS, this::updateStatus);
    }

    // ---- UC-09 ----

    /**
     * REQ|id|CREATE_TASK|projectId|b64 title|b64 description|startDate|dueDate -> RES|id|OK|taskId
     * + EVT|TASK_CREATED|projectId|taskId|b64 title|startDate|dueDate|NOT_STARTED|- to the other members.
     */
    List<String> createTask(Session session, Message request) throws ProtocolException {
        long projectId = Long.parseLong(request.field(0));
        String title = Base64Url.decodeText(request.field(1)).trim();          // stored trimmed (1-200 after trim)
        String description = request.field(2).isEmpty() ? ""                    // A1: empty description
                : Base64Url.decodeText(request.field(2)).trim();
        String startDate = request.field(3);                                     // A2 / A3: same day, past: accepted
        String dueDate = request.field(4);

        long taskId = db.inTransaction(c -> {
            Access.requireOwner(c, projectId, session.userId());                 // E3 402, E4 301 / 302
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO tasks (project_id, title, description, start_date, due_date, status, assignee_id, created_at)"
                            + " VALUES (?, ?, ?, ?, ?, 'NOT_STARTED', NULL, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, projectId);
                ps.setString(2, title);
                ps.setString(3, description);
                ps.setString(4, startDate);
                ps.setString(5, dueDate);
                ps.setLong(6, System.currentTimeMillis());
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    return keys.getLong(1);
                }
            }
        });

        // Step 4: the event carries everything the Gantt chart needs, so nobody has to ask again.
        online.sendToProjectMembers(projectId, session.userId(), MessageCodec.event("TASK_CREATED",
                Long.toString(projectId), Long.toString(taskId), Base64Url.encodeText(title),
                startDate, dueDate, "NOT_STARTED", Protocol.NO_VALUE));
        return List.of(Long.toString(taskId));
    }

    // ---- UC-10 ----

    private record Assigned(long projectId, boolean changed) {}

    /**
     * REQ|id|ASSIGN_TASK|taskId|username -> RES|id|OK|taskId
     * + EVT|TASK_ASSIGNED|projectId|taskId|username to the other members (only if the assignee changed).
     */
    List<String> assignTask(Session session, Message request) throws ProtocolException {
        long taskId = Long.parseLong(request.field(0));
        String username = request.field(1);

        Assigned result = db.inTransaction(c -> {
            Access.TaskRef task = Access.requireTask(c, taskId);                     // E1 403
            Access.requireOwner(c, task.projectId(), session.userId());             // E2 301 / 302
            long assigneeId = Access.userId(c, username);
            if (assigneeId == 0) {
                throw new ProtocolException(ErrorCode.USER_NOT_FOUND, "no user with that username");   // E3
            }
            if (Access.roleOf(c, task.projectId(), assigneeId) == null) {
                throw new ProtocolException(ErrorCode.TARGET_NOT_PROJECT_MEMBER,
                        username + " is not a member of this project");                                // E4
            }
            if (task.assigneeId() == assigneeId) {
                return new Assigned(task.projectId(), false);                       // A3: nothing changed
            }
            // A1: reassigning keeps the status; A2: the owner may assign the task to themselves
            try (PreparedStatement ps = c.prepareStatement("UPDATE tasks SET assignee_id = ? WHERE id = ?")) {
                ps.setLong(1, assigneeId);
                ps.setLong(2, taskId);
                ps.executeUpdate();
            }
            return new Assigned(task.projectId(), true);
        });

        if (result.changed()) {
            online.sendToProjectMembers(result.projectId(), session.userId(), MessageCodec.event("TASK_ASSIGNED",
                    Long.toString(result.projectId()), Long.toString(taskId), username));
        }
        return List.of(Long.toString(taskId));
    }

    // ---- UC-13 ----

    /**
     * REQ|id|UPDATE_TASK_STATUS|taskId|status -> RES|id|OK|taskId|status (the stored value)
     * + EVT|TASK_STATUS_CHANGED|projectId|taskId|status|byUsername to the other members (only if it changed).
     */
    List<String> updateStatus(Session session, Message request) throws ProtocolException {
        long taskId = Long.parseLong(request.field(0));
        String status = request.field(1);                                          // enum already checked (E2)

        Access.TaskRef before = db.inTransaction(c -> {
            Access.TaskRef task = Access.requireTask(c, taskId);                    // E3 403
            String role = Access.requireMember(c, task.projectId(), session.userId()); // E4 301
            // Rule 4: only the assignee or the owner. A3: no assignee -> only the owner.
            boolean allowed = "OWNER".equals(role) || task.assigneeId() == session.userId();
            if (!allowed) {
                throw new ProtocolException(ErrorCode.NOT_ASSIGNEE_OR_OWNER,
                        "only the assignee or the owner can change this task");    // E1
            }
            if (!status.equals(task.status())) {                                    // A1: any change allowed
                try (PreparedStatement ps = c.prepareStatement("UPDATE tasks SET status = ? WHERE id = ?")) {
                    ps.setString(1, status);
                    ps.setLong(2, taskId);
                    ps.executeUpdate();
                }
            }
            return task;
        });

        if (!status.equals(before.status())) {                                      // A2: same status -> no event
            online.sendToProjectMembers(before.projectId(), session.userId(), MessageCodec.event("TASK_STATUS_CHANGED",
                    Long.toString(before.projectId()), Long.toString(taskId), status, session.username()));
        }
        return List.of(Long.toString(taskId), status);
    }

    // ---- UC-11 (also used by the task list, A3) ----

    /**
     * REQ|id|GET_TASKS|projectId
     * -> RES|id|OK|count|taskId,b64 title,startDate,dueDate,status,assignee or -|...  (by startDate, then taskId)
     * Descriptions are left out on purpose: they can be long (UC-11 design note).
     */
    List<String> getTasks(Session session, Message request) throws ProtocolException {
        long projectId = Long.parseLong(request.field(0));
        List<String> items = db.inTransaction(c -> {
            Access.requireMember(c, projectId, session.userId());                   // E1 402, E2 301
            List<String> out = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT t.id, t.title, t.start_date, t.due_date, t.status, u.username FROM tasks t"
                            + " LEFT JOIN users u ON u.id = t.assignee_id"
                            + " WHERE t.project_id = ? ORDER BY t.start_date, t.id")) {
                ps.setLong(1, projectId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String assignee = rs.getString(6);
                        out.add(MessageCodec.item(
                                Long.toString(rs.getLong(1)),
                                Base64Url.encodeText(rs.getString(2)),
                                rs.getString(3),
                                rs.getString(4),
                                rs.getString(5),
                                assignee == null ? Protocol.NO_VALUE : assignee));
                    }
                }
            }
            return out;
        });
        return MessageCodec.list(items);                                             // A1: no tasks -> OK|0
    }
}
