package vn.hust.taskmanager.client.ui;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.util.Duration;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.common.Command;

/**
 * Gantt tab: UC-11 View Gantt chart (STEP 12).
 *
 *  - opening the tab sends GET_TASKS (main flow 1) and puts the answer in the shared task list
 *    of the Tasks tab (A3: same command, same data)
 *  - one bar per task from startDate to dueDate, coloured by status, red when overdue (A2),
 *    assignee written on the bar; progress = completed / all tasks (step 3)
 *  - kept live WITHOUT asking again (step 4): the TASK_* events change the shared list and
 *    a listener on that list redraws the chart
 *
 * Drawn with plain JavaFX nodes in a Pane (no chart library): a Region per bar gives
 * a tooltip and CSS colours for free. The layout numbers come from GanttModel.
 */
public class GanttTab extends VBox {
    private static final double LABEL_W = 210;   // task titles on the left
    private static final double AXIS_H = 44;     // month + day numbers on top
    private static final double ROW_H = 34;
    private static final double BAR_H = 22;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);
    private static final Font BAR_FONT = Font.font(null, FontWeight.BOLD, 11); // same as .gantt-bar-label
    private static final double MONTH_LABEL_W = 64;

    private final ClientApp app;
    private final long projectId;
    private final TasksTab tasksTab;

    private final Label status = new Label();
    private final Button retry = new Button("Retry");
    private final ProgressBar progress = new ProgressBar(0);
    private final Label progressText = new Label();
    private final Pane chart = new Pane();
    private final ScrollPane chartScroll = new ScrollPane(chart);
    private final VBox empty = new VBox(10);
    private double lastWidth = -1;
    private java.util.function.Consumer<TaskItem> onOpenTask = t -> { };

    /** onCreateTask: switches to the Tasks tab (A1: "owner also sees Create task"). */
    public GanttTab(ClientApp app, long projectId, boolean owner, TasksTab tasksTab, Runnable onCreateTask) {
        this.app = app;
        this.projectId = projectId;
        this.tasksTab = tasksTab;
        setSpacing(10);
        setPadding(new Insets(16));

        Label header = new Label("Gantt chart");
        header.getStyleClass().add("section-title");
        retry.setVisible(false);
        retry.managedProperty().bind(retry.visibleProperty());
        retry.setOnAction(e -> reload());
        status.getStyleClass().add("muted");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox top = new HBox(8, header, gap, status, retry);
        top.setAlignment(Pos.CENTER_LEFT);

        progress.setPrefWidth(220);
        progressText.getStyleClass().add("muted");
        HBox progressRow = new HBox(10, new Label("Progress"), progress, progressText);
        progressRow.setAlignment(Pos.CENTER_LEFT);

        FlowPane legend = new FlowPane(14, 6,
                legendItem("Not started", "status-not-started"), legendItem("In progress", "status-in-progress"),
                legendItem("Completed", "status-completed"), legendItem("Overdue", "overdue"),
                todayLegend());

        // A1: no tasks
        Label none = new Label("No tasks yet");
        none.getStyleClass().add("muted");
        empty.getChildren().add(none);
        if (owner) {
            Button create = new Button("Create task");
            create.getStyleClass().add("primary");
            create.setOnAction(e -> onCreateTask.run());
            empty.getChildren().add(create);
        }
        empty.setAlignment(Pos.CENTER);
        empty.setPadding(new Insets(30));

        chart.getStyleClass().add("gantt-chart");
        chartScroll.getStyleClass().add("gantt-scroll");
        chartScroll.setPannable(true);
        chartScroll.setMinHeight(120);
        chartScroll.viewportBoundsProperty().addListener((o, a, b) -> {
            if (Math.abs(b.getWidth() - lastWidth) > 4) redraw();             // window resized: refit days
        });

        VBox card = new VBox(10, progressRow, legend, chartScroll, empty);
        card.getStyleClass().add("card");
        getChildren().addAll(top, card);

        // step 4: TASK_CREATED / TASK_ASSIGNED / TASK_STATUS_CHANGED change the shared list -> redraw
        tasksTab.tasks().addListener((ListChangeListener<TaskItem>) c -> redraw());
        redraw();
    }

    private static HBox legendItem(String text, String style) {
        Region box = new Region();
        box.getStyleClass().addAll("gantt-bar", style);
        box.setPrefSize(16, 12);
        box.setMinSize(16, 12);
        HBox item = new HBox(5, box, new Label(text));
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }

    private static HBox todayLegend() {
        Line l = new Line(0, 0, 0, 14);
        l.getStyleClass().add("gantt-today");
        HBox item = new HBox(5, l, new Label("Today"));
        item.setAlignment(Pos.CENTER_LEFT);
        return item;
    }

    /** Clicking a bar opens that task's details (STEP 13). */
    public void setOnOpenTask(java.util.function.Consumer<TaskItem> handler) {
        this.onOpenTask = handler;
    }

    // ---------------------------------------------------------------- GET_TASKS

    /** Main flow 1: the Gantt tab was opened (also used by Retry). */
    public void reload() {
        status.setText("Loading...");
        retry.setVisible(false);
        app.call(Command.GET_TASKS, null, res -> {
            try {
                tasksTab.setTasks(TaskItem.fromResponse(res));   // the list listener redraws the chart
                status.setText("");
            } catch (ResponseReader.UnexpectedResponseException e) {
                status.setText("Unexpected server response");    // E3
                retry.setVisible(true);
            }
        }, fail -> {
            if (fail.code() == 402 || fail.code() == 301) {       // E1, E2: back to the project list
                app.showProjects();
                app.showError(fail.text());
                return;
            }
            status.setText(fail.text());                          // E4
            retry.setVisible(true);
        }, Long.toString(projectId));
    }

    // ---------------------------------------------------------------- drawing

    private void redraw() {
        GanttModel model = GanttModel.of(tasksTab.tasks(), LocalDate.now());
        progress.setProgress(model.progress());
        progressText.setText(model.completed() + "/" + model.bars().size() + " completed ("
                + Math.round(model.progress() * 100) + "%)");

        empty.setVisible(model.isEmpty());
        empty.setManaged(model.isEmpty());
        chartScroll.setVisible(!model.isEmpty());
        chartScroll.setManaged(!model.isEmpty());
        chart.getChildren().clear();
        if (model.isEmpty()) return;

        double viewport = chartScroll.getViewportBounds().getWidth();
        lastWidth = viewport;
        double available = (viewport > 0 ? viewport : 700) - LABEL_W - 4;
        double dw = model.dayWidth(available, 6, 44);                   // too many days -> horizontal scroll
        double width = LABEL_W + model.days() * dw;
        double height = AXIS_H + model.bars().size() * ROW_H;
        chart.setPrefSize(width, height);
        chart.setMinSize(width, height);
        chartScroll.setPrefViewportHeight(height);                       // as tall as the chart, no empty space

        drawRows(model, width);
        drawAxis(model, dw, height);
        drawBars(model, dw);
        drawToday(model, dw, height);
    }

    /** Alternate row backgrounds and the task titles on the left. */
    private void drawRows(GanttModel model, double width) {
        for (int i = 0; i < model.bars().size(); i++) {
            double y = AXIS_H + i * ROW_H;
            if (i % 2 == 1) {
                Rectangle bg = new Rectangle(0, y, width, ROW_H);
                bg.getStyleClass().add("gantt-row-alt");
                chart.getChildren().add(bg);
            }
            TaskItem t = model.bars().get(i).task();
            Label name = new Label(t.title());
            name.setTextOverrun(OverrunStyle.ELLIPSIS);
            name.setPrefWidth(LABEL_W - 16);
            name.setMaxWidth(LABEL_W - 16);
            name.relocate(8, y + (ROW_H - 18) / 2);
            name.setTooltip(new Tooltip(t.title()));
            chart.getChildren().add(name);
        }
        Line split = new Line(LABEL_W - 0.5, 0, LABEL_W - 0.5, AXIS_H + model.bars().size() * ROW_H);
        split.getStyleClass().add("gantt-axis-line");
        chart.getChildren().add(split);
    }

    /** Month names, day numbers, weekend shading and grid lines. */
    private void drawAxis(GanttModel model, double dw, double height) {
        for (long d = 0; d < model.days(); d++) {
            LocalDate day = model.from().plusDays(d);
            double x = LABEL_W + d * dw;
            boolean weekend = day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
            if (weekend && dw >= 10) {
                Rectangle we = new Rectangle(x, AXIS_H, dw, height - AXIS_H);
                we.getStyleClass().add("gantt-weekend");
                chart.getChildren().add(we);
            }
            if (d == 0 || day.getDayOfMonth() == 1) {                          // month name where it starts
                Line sep = new Line(x + 0.5, 0, x + 0.5, height);
                sep.getStyleClass().add("gantt-axis-line");
                chart.getChildren().add(sep);
                // the first month's name is skipped when the next month starts too close (names would overlap)
                long daysLeft = day.lengthOfMonth() - day.getDayOfMonth() + 1;
                boolean room = day.getDayOfMonth() == 1 || d + daysLeft >= model.days() || daysLeft * dw >= MONTH_LABEL_W;
                if (room) {
                    Label month = new Label(MONTH.format(day));
                    month.getStyleClass().add("gantt-month");
                    month.relocate(x + 3, 4);
                    chart.getChildren().add(month);
                }
            }
            // every day when there is room, otherwise only Mondays
            boolean showDay = dw >= 20 || (day.getDayOfWeek() == DayOfWeek.MONDAY);
            if (showDay) {
                Label num = new Label(Integer.toString(day.getDayOfMonth()));
                num.getStyleClass().add("gantt-day");
                num.relocate(x + 3, 24);
                Line grid = new Line(x + 0.5, AXIS_H, x + 0.5, height);
                grid.getStyleClass().add("gantt-grid");
                chart.getChildren().addAll(grid, num);
            }
        }
        Line bottom = new Line(0, AXIS_H - 0.5, LABEL_W + model.days() * dw, AXIS_H - 0.5);
        bottom.getStyleClass().add("gantt-axis-line");
        chart.getChildren().add(bottom);
    }

    /** One bar per task, coloured by status (red if overdue), assignee written on it. */
    private void drawBars(GanttModel model, double dw) {
        for (int i = 0; i < model.bars().size(); i++) {
            GanttModel.Bar b = model.bars().get(i);
            TaskItem t = b.task();
            double x = LABEL_W + b.offsetDays() * dw + 1;
            double y = AXIS_H + i * ROW_H + (ROW_H - BAR_H) / 2;
            double w = Math.max(4, b.lengthDays() * dw - 2);

            StackPane bar = new StackPane();
            bar.getStyleClass().addAll("gantt-bar", b.overdue() ? "overdue" : TaskItem.statusStyle(t.status()));
            bar.setPrefSize(w, BAR_H);
            bar.setMinSize(w, BAR_H);
            bar.setMaxSize(w, BAR_H);
            bar.relocate(x, y);

            String who = t.assignee() == null ? "unassigned" : "@" + t.assignee();
            Label label = new Label(who);
            label.getStyleClass().add("gantt-bar-label");
            label.setMinWidth(Region.USE_PREF_SIZE);
            Text measure = new Text(who);                                   // CSS is not applied yet: measure
            measure.setFont(BAR_FONT);                                      // with the label's real font
            if (measure.getLayoutBounds().getWidth() + 12 <= w) {
                bar.getChildren().add(label);                               // fits on the bar
                chart.getChildren().add(bar);
            } else {
                label.getStyleClass().setAll("label", "gantt-bar-label-outside"); // narrow bar: name after it
                label.relocate(x + w + 4, y + 3);
                chart.getChildren().addAll(bar, label);
            }

            Tooltip tip = new Tooltip(t.title() + "\n"
                    + TasksTab.DAY.format(t.start()) + " → " + TasksTab.DAY.format(t.due())
                    + " (" + b.lengthDays() + " day" + (b.lengthDays() > 1 ? "s" : "") + ")\n"
                    + TaskItem.statusLabel(t.status()) + (b.overdue() ? " - OVERDUE" : "") + "\n"
                    + (t.assignee() == null ? "Not assigned" : "Assigned to " + t.assignee()));
            tip.setShowDelay(Duration.millis(200));
            Tooltip.install(bar, tip);
            bar.setOnMouseClicked(e -> onOpenTask.accept(t));
        }
    }

    /** Vertical "today" line when today is inside the axis. */
    private void drawToday(GanttModel model, double dw, double height) {
        long d = model.todayOffset();
        if (d < 0) return;
        double x = LABEL_W + d * dw + dw / 2;
        Line today = new Line(x, AXIS_H - 6, x, height);
        today.getStyleClass().add("gantt-today");
        chart.getChildren().add(today);
    }
}
