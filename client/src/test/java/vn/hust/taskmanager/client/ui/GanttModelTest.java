package vn.hust.taskmanager.client.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.common.MessageCodec;

/** UC-11 step 3 / A2: axis, bars, progress and overdue, without JavaFX. */
class GanttModelTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 7);

    private static TaskItem task(long id, String start, String due, String status) {
        return new TaskItem(id, "T" + id, LocalDate.parse(start), LocalDate.parse(due), status, null);
    }

    @Test
    void axisFromEarliestStartToLatestDue() {
        GanttModel m = GanttModel.of(List.of(
                task(13, "2026-12-06", "2026-12-15", "NOT_STARTED"),
                task(12, "2026-12-01", "2026-12-05", "IN_PROGRESS")), TODAY);
        assertEquals(LocalDate.of(2026, 12, 1), m.from());
        assertEquals(LocalDate.of(2026, 12, 15), m.to());
        assertEquals(15, m.days());
        assertEquals(6, m.todayOffset());                       // 7 Dec is the 7th day
    }

    @Test
    void barsOrderedByStartThenIdWithOffsetAndLength() {
        GanttModel m = GanttModel.of(List.of(
                task(3, "2026-12-03", "2026-12-03", "NOT_STARTED"),
                task(2, "2026-12-01", "2026-12-04", "COMPLETED"),
                task(1, "2026-12-03", "2026-12-10", "IN_PROGRESS")), TODAY);
        List<GanttModel.Bar> bars = m.bars();
        assertEquals(List.of(2L, 1L, 3L), bars.stream().map(b -> b.task().id()).toList());
        assertEquals(0, bars.get(0).offsetDays());
        assertEquals(4, bars.get(0).lengthDays());              // 1..4 Dec, both days included
        assertEquals(2, bars.get(2).offsetDays());
        assertEquals(1, bars.get(2).lengthDays());              // A2 of UC-09: one-day task
    }

    @Test
    void progressIsCompletedOverAll() {
        GanttModel m = GanttModel.of(List.of(
                task(1, "2026-12-01", "2026-12-02", "COMPLETED"),
                task(2, "2026-12-01", "2026-12-02", "IN_PROGRESS"),
                task(3, "2026-12-01", "2026-12-02", "NOT_STARTED"),
                task(4, "2026-12-01", "2026-12-02", "COMPLETED")), TODAY);
        assertEquals(2, m.completed());
        assertEquals(0.5, m.progress(), 1e-9);
    }

    @Test
    void overdueBarsAreMarked() {
        GanttModel m = GanttModel.of(List.of(
                task(1, "2026-12-01", "2026-12-06", "IN_PROGRESS"),    // due yesterday, not done -> overdue
                task(2, "2026-12-01", "2026-12-06", "COMPLETED"),      // done -> not overdue
                task(3, "2026-12-01", "2026-12-07", "NOT_STARTED")),   // due today -> not yet
                TODAY);
        assertEquals(List.of(true, false, false), m.bars().stream().map(GanttModel.Bar::overdue).toList());
    }

    @Test
    void emptyAndTodayOutsideTheAxis() {
        GanttModel none = GanttModel.of(List.of(), TODAY);       // A1: no tasks
        assertTrue(none.isEmpty());
        assertEquals(0, none.progress());
        assertEquals(-1, none.todayOffset());
        GanttModel past = GanttModel.of(List.of(task(1, "2025-01-01", "2025-01-10", "COMPLETED")), TODAY);
        assertEquals(-1, past.todayOffset());                    // no "today" line
    }

    @Test
    void dayWidthFitsThenClamps() {
        GanttModel m = GanttModel.of(List.of(task(1, "2026-12-01", "2026-12-10", "NOT_STARTED")), TODAY);
        assertEquals(30, m.dayWidth(300, 6, 44), 1e-9);          // 10 days in 300 px
        assertEquals(44, m.dayWidth(1000, 6, 44), 1e-9);         // never wider than max
        assertEquals(6, m.dayWidth(20, 6, 44), 1e-9);            // never narrower: the chart scrolls
    }

    @Test
    void readsAWholeGetTasksResponse() throws Exception {
        var res = MessageCodec.parse("RES|9|OK|2|12,RGVzaWduIERC,2026-12-01,2026-12-05,IN_PROGRESS,alice"
                + "|13,QnVpbGQgc2VydmVy,2026-12-06,2026-12-15,NOT_STARTED,-");
        GanttModel m = GanttModel.of(TaskItem.fromResponse(res), TODAY);
        assertEquals(2, m.bars().size());
        assertEquals("alice", m.bars().get(0).task().assignee());
    }
}
