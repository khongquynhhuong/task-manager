package vn.hust.taskmanager.client.ui;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * What the Gantt chart draws (UC-11 step 3), computed from the task list without any JavaFX,
 * so it can be unit-tested. The server only sends data; time axis, bars and progress are client work.
 *
 *  - time axis: from the earliest startDate to the latest dueDate (both days included)
 *  - one bar per task, ordered like GET_TASKS (startDate, then taskId):
 *    offset = days from the axis start, length = days from start to due (both included, so &gt;= 1)
 *  - progress = completed / all tasks
 *  - overdue (A2) = dueDate before today and not COMPLETED
 */
public final class GanttModel {

    public record Bar(TaskItem task, long offsetDays, long lengthDays, boolean overdue) {}

    private final LocalDate from;
    private final LocalDate to;
    private final LocalDate today;
    private final List<Bar> bars;
    private final long completed;

    private GanttModel(LocalDate from, LocalDate to, LocalDate today, List<Bar> bars, long completed) {
        this.from = from;
        this.to = to;
        this.today = today;
        this.bars = List.copyOf(bars);
        this.completed = completed;
    }

    public static GanttModel of(List<TaskItem> tasks, LocalDate today) {
        if (tasks.isEmpty()) return new GanttModel(today, today, today, List.of(), 0);
        List<TaskItem> sorted = new ArrayList<>(tasks);
        sorted.sort(Comparator.comparing(TaskItem::start).thenComparingLong(TaskItem::id));
        LocalDate from = sorted.get(0).start();
        LocalDate to = sorted.stream().map(TaskItem::due).max(Comparator.naturalOrder()).orElseThrow();
        List<Bar> bars = new ArrayList<>();
        long completed = 0;
        for (TaskItem t : sorted) {
            bars.add(new Bar(t, ChronoUnit.DAYS.between(from, t.start()),
                    ChronoUnit.DAYS.between(t.start(), t.due()) + 1, t.isOverdue(today)));
            if ("COMPLETED".equals(t.status())) completed++;
        }
        return new GanttModel(from, to, today, bars, completed);
    }

    public boolean isEmpty() {
        return bars.isEmpty();
    }

    public LocalDate from() {
        return from;
    }

    public LocalDate to() {
        return to;
    }

    /** Number of days on the axis (both ends included). */
    public long days() {
        return ChronoUnit.DAYS.between(from, to) + 1;
    }

    public List<Bar> bars() {
        return bars;
    }

    public long completed() {
        return completed;
    }

    /** completed / all tasks, 0 when there are none. */
    public double progress() {
        return bars.isEmpty() ? 0 : (double) completed / bars.size();
    }

    /** Day index of today on the axis, or -1 when today is outside it (no "today" line). */
    public long todayOffset() {
        if (isEmpty() || today.isBefore(from) || today.isAfter(to)) return -1;
        return ChronoUnit.DAYS.between(from, today);
    }

    /** Pixels per day so the chart fits availableWidth, kept between min and max (then it scrolls). */
    public double dayWidth(double availableWidth, double min, double max) {
        double w = availableWidth / days();
        return Math.max(min, Math.min(max, w));
    }
}
