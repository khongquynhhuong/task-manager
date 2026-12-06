package vn.hust.taskmanager.client.ui;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.client.net.ResponseReader.UnexpectedResponseException;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * One task as the client knows it from GET_TASKS and the TASK_* events (STEP 11).
 * Shared by the task list (TasksTab), the Gantt chart (STEP 12) and the task details (STEP 13).
 * Immutable: an event replaces the item with a changed copy.
 *
 * @param assignee username, or null when the task is not assigned ("-" on the wire)
 */
public record TaskItem(long id, String title, LocalDate start, LocalDate due, String status, String assignee) {

    public static final List<String> STATUSES = List.of("NOT_STARTED", "IN_PROGRESS", "COMPLETED");

    /**
     * One GET_TASKS item: taskId,b64 title,startDate,dueDate,status,assignee or -.
     * UC-11: "dates and status valid; otherwise it treats the request as failed".
     */
    public static TaskItem fromListItem(List<String> f) throws UnexpectedResponseException {
        if (f.size() != 6) throw new UnexpectedResponseException("task with " + f.size() + " sub-fields");
        return parse(f.get(0), f.get(1), f.get(2), f.get(3), f.get(4), f.get(5));
    }

    /** The whole GET_TASKS response: RES|id|OK|count|item|... (used by the task list and the Gantt chart). */
    public static List<TaskItem> fromResponse(Message res) throws UnexpectedResponseException {
        List<TaskItem> out = new ArrayList<>();
        for (List<String> f : ResponseReader.items(res, 6)) {
            out.add(fromListItem(f));
        }
        return out;
    }

    /** Same fields in the same order as the list item and the TASK_CREATED event. */
    public static TaskItem parse(String id, String b64Title, String start, String due, String status, String assignee)
            throws UnexpectedResponseException {
        try {
            long taskId = ResponseReader.number(id);
            if (taskId < 1) throw new UnexpectedResponseException("task id " + id);
            LocalDate s = Validators.date(start);
            LocalDate d = Validators.date(due);
            if (s.isAfter(d)) throw new UnexpectedResponseException("start after due");
            return new TaskItem(taskId, Base64Url.decodeText(b64Title), s, d,
                    ResponseReader.oneOf(status, STATUSES.toArray(String[]::new)), assigneeOf(assignee));
        } catch (ProtocolException e) {
            throw new UnexpectedResponseException(e.getMessage());
        }
    }

    /** "-" -> null, otherwise a valid username. */
    public static String assigneeOf(String value) throws ProtocolException {
        if (Protocol.NO_VALUE.equals(value)) return null;
        Validators.username(value);
        return value;
    }

    public TaskItem withAssignee(String username) {
        return new TaskItem(id, title, start, due, status, username);
    }

    public TaskItem withStatus(String newStatus) {
        return new TaskItem(id, title, start, due, newStatus, assignee);
    }

    /** UC-11 A2: due date before today and not COMPLETED. */
    public boolean isOverdue(LocalDate today) {
        return due.isBefore(today) && !"COMPLETED".equals(status);
    }

    /** NOT_STARTED -> "Not started" (text shown to the user). */
    public static String statusLabel(String status) {
        return switch (status) {
            case "NOT_STARTED" -> "Not started";
            case "IN_PROGRESS" -> "In progress";
            case "COMPLETED" -> "Completed";
            default -> status;
        };
    }

    /** CSS class of the status colour: status-not-started, status-in-progress, status-completed. */
    public static String statusStyle(String status) {
        return "status-" + status.toLowerCase().replace('_', '-');
    }
}
