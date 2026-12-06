package vn.hust.taskmanager.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.client.net.ResponseReader.UnexpectedResponseException;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.MessageCodec;

/** UC-11: the client checks every GET_TASKS item (6 sub-fields, valid dates and status). */
class TaskItemTest {

    @Test
    void readsTheDesignExample() throws Exception {
        var res = MessageCodec.parse("RES|9|OK|2|12,RGVzaWduIERC,2026-12-01,2026-12-05,IN_PROGRESS,alice"
                + "|13,QnVpbGQgc2VydmVy,2026-12-06,2026-12-15,NOT_STARTED,-");
        List<List<String>> items = ResponseReader.items(res, 6);
        TaskItem a = TaskItem.fromListItem(items.get(0));
        TaskItem b = TaskItem.fromListItem(items.get(1));
        assertEquals(new TaskItem(12, "Design DB", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5),
                "IN_PROGRESS", "alice"), a);
        assertEquals("Build server", b.title());
        assertNull(b.assignee());                                       // "-" = not assigned
    }

    @Test
    void rejectsBadItems() {
        String t = Base64Url.encodeText("T");
        assertThrows(UnexpectedResponseException.class,
                () -> TaskItem.parse("1", t, "2026-02-30", "2026-03-01", "NOT_STARTED", "-"));  // impossible date
        assertThrows(UnexpectedResponseException.class,
                () -> TaskItem.parse("1", t, "2026-03-05", "2026-03-01", "NOT_STARTED", "-"));  // start > due
        assertThrows(UnexpectedResponseException.class,
                () -> TaskItem.parse("1", t, "2026-03-01", "2026-03-02", "DONE", "-"));         // status
        assertThrows(UnexpectedResponseException.class,
                () -> TaskItem.parse("x", t, "2026-03-01", "2026-03-02", "NOT_STARTED", "-"));  // id
        assertThrows(UnexpectedResponseException.class,
                () -> TaskItem.parse("1", t, "2026-03-01", "2026-03-02", "NOT_STARTED", "Bob")); // username
        assertThrows(UnexpectedResponseException.class,
                () -> TaskItem.fromListItem(List.of("1", t, "2026-03-01", "2026-03-02", "NOT_STARTED")));
    }

    @Test
    void overdueOnlyWhenPastDueAndNotCompleted() {
        LocalDate today = LocalDate.of(2026, 12, 10);
        TaskItem t = new TaskItem(1, "T", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 9), "IN_PROGRESS", null);
        assertTrue(t.isOverdue(today));
        assertFalse(t.withStatus("COMPLETED").isOverdue(today));
        assertFalse(t.isOverdue(LocalDate.of(2026, 12, 9)));            // due today is not overdue yet
        assertEquals("status-in-progress", TaskItem.statusStyle("IN_PROGRESS"));
        assertEquals("bob", t.withAssignee("bob").assignee());
    }
}
