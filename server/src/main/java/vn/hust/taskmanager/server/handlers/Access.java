package vn.hust.taskmanager.server.handlers;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.ProtocolException;

/**
 * Business checks shared by every handler (14.0 step 4), always in this order:
 * project exists (402) -> sender is a member (301) -> sender is the owner (302).
 * Call them inside db.inTransaction(...) with the same Connection.
 *
 * Access is checked HERE on the server, never only by hiding a button in the UI:
 * a raw client (console, netcat) can send any command.
 */
public final class Access {
    private Access() {}

    /** 402 if the project does not exist, 301 if the user is not a member. Returns "OWNER" or "MEMBER". */
    public static String requireMember(Connection c, long projectId, long userId)
            throws SQLException, ProtocolException {
        requireProject(c, projectId);
        String role = roleOf(c, projectId, userId);
        if (role == null) {
            throw new ProtocolException(ErrorCode.NOT_PROJECT_MEMBER, "not a member of this project");
        }
        return role;
    }

    /** 402 / 301 as above, then 302 if the user is not the OWNER. */
    public static void requireOwner(Connection c, long projectId, long userId)
            throws SQLException, ProtocolException {
        if (!"OWNER".equals(requireMember(c, projectId, userId))) {
            throw new ProtocolException(ErrorCode.NOT_PROJECT_OWNER, "only the project owner can do this");
        }
    }

    public static void requireProject(Connection c, long projectId) throws SQLException, ProtocolException {
        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM projects WHERE id = ?")) {
            ps.setLong(1, projectId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ProtocolException(ErrorCode.PROJECT_NOT_FOUND, "project not found");
            }
        }
    }

    /** "OWNER", "MEMBER" or null if not a member. */
    public static String roleOf(Connection c, long projectId, long userId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT role FROM project_members WHERE project_id = ? AND user_id = ?")) {
            ps.setLong(1, projectId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /** A task's project, assignee (assigneeId 0 = not assigned) and current status. */
    public record TaskRef(long taskId, long projectId, long assigneeId, String status) {}

    /** 403 if the task does not exist. Used before the membership check of task commands. */
    public static TaskRef requireTask(Connection c, long taskId) throws SQLException, ProtocolException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT project_id, assignee_id, status FROM tasks WHERE id = ?")) {
            ps.setLong(1, taskId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new ProtocolException(ErrorCode.TASK_NOT_FOUND, "task not found");
                return new TaskRef(taskId, rs.getLong(1), rs.getLong(2), rs.getString(3)); // getLong of NULL = 0
            }
        }
    }

    /** 403 if the task does not exist, then 402 / 301 like requireMember. For every command on one task. */
    public static TaskRef requireTaskMember(Connection c, long taskId, long userId)
            throws SQLException, ProtocolException {
        TaskRef task = requireTask(c, taskId);
        requireMember(c, task.projectId(), userId);
        return task;
    }

    /**
     * 403 / 402 / 301 like requireTaskMember, then 303 unless the user is the task's assignee
     * or the project owner. Rule 5: who may attach files (UC-15 E10).
     */
    public static TaskRef requireAssigneeOrOwner(Connection c, long taskId, long userId)
            throws SQLException, ProtocolException {
        TaskRef task = requireTask(c, taskId);
        String role = requireMember(c, task.projectId(), userId);
        if (!"OWNER".equals(role) && task.assigneeId() != userId) {
            throw new ProtocolException(ErrorCode.NOT_ASSIGNEE_OR_OWNER,
                    "only the task's assignee or the owner can attach files");
        }
        return task;
    }

    /** User id for a username, or 0 if there is no such user. */
    public static long userId(Connection c, String username) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM users WHERE username = ?")) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }
}
