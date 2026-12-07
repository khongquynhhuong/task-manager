package vn.hust.taskmanager.client.ui;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DateCell;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.client.ui.MembersTab.MemberItem;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * Tasks tab (STEP 11): the task list from GET_TASKS (UC-11 A3), UC-09 Create task and
 * UC-10 Assign task. Create / assign are shown to the owner only (the server still checks: 302).
 *
 * The list of tasks is kept in one ObservableList, updated by the responses and by the
 * TASK_CREATED / TASK_ASSIGNED / TASK_STATUS_CHANGED events, so the Gantt chart (STEP 12) can
 * draw from the same list.
 *
 * STEP 13: opening a task (double click, Open, or a bar in the Gantt chart) shows its
 * TaskDetailView in place of the list; "&lt; All tasks" comes back.
 */
public class TasksTab extends BorderPane {
    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ClientApp app;
    private final long projectId;
    private final boolean owner;
    private final Supplier<List<MemberItem>> members;

    private final ObservableList<TaskItem> tasks = FXCollections.observableArrayList();
    private final ListView<TaskItem> list = new ListView<>(
            tasks.sorted(Comparator.comparing(TaskItem::start).thenComparingLong(TaskItem::id))); // like the server
    private final Label status = new Label();
    private final Button retry = new Button("Retry");
    private final VBox listContent;
    private TaskDetailView detail;                                    // the open task, or null
    private final Map<Long, Integer> newComments = new HashMap<>();   // COMMENT_ADDED for tasks not open

    // UC-09 form (owner)
    private final TextField title = new TextField();
    private final Label titleCounter = new Label("0/200");
    private final TextArea description = new TextArea();
    private final Label descCounter = new Label("0/2000");
    private final DatePicker startDate = new DatePicker();
    private final DatePicker dueDate = new DatePicker();
    private final Button create = new Button("Create task");
    private final Label createResult = new Label();

    // UC-10 (owner)
    private final Label assignTarget = new Label("Select a task in the list");
    private final ComboBox<MemberItem> assignee = new ComboBox<>();
    private final Button assign = new Button("Assign");
    private final Label assignResult = new Label();

    public TasksTab(ClientApp app, long projectId, boolean owner, Supplier<List<MemberItem>> members) {
        this.app = app;
        this.projectId = projectId;
        this.owner = owner;
        this.members = members;
        setPadding(new Insets(16));

        // ---- the task list
        Label header = new Label("Tasks");
        header.getStyleClass().add("section-title");
        list.setPlaceholder(new Label(owner ? "No tasks yet - create the first one below" : "No tasks yet")); // A1
        list.setCellFactory(v -> new TaskCell());
        list.setMinHeight(100);
        list.setPrefHeight(260);
        VBox.setVgrow(list, Priority.ALWAYS);
        retry.setVisible(false);
        retry.managedProperty().bind(retry.visibleProperty());
        retry.setOnAction(e -> reload());
        status.getStyleClass().add("muted");
        list.setOnMouseClicked(e -> {                                 // UC-12 step 1: open a task
            TaskItem t = list.getSelectionModel().getSelectedItem();
            if (e.getClickCount() == 2 && t != null) openTask(t.id());
        });
        Button open = new Button("Open task");
        open.getStyleClass().add("primary");
        open.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        open.setOnAction(e -> openTask(list.getSelectionModel().getSelectedItem().id()));
        HBox statusRow = new HBox(8, open, retry, status);
        statusRow.setAlignment(Pos.CENTER_LEFT);
        VBox listCard = new VBox(10, header, list, statusRow);
        listCard.getStyleClass().add("card");

        VBox content = new VBox(14, listCard);
        if (owner) {
            content.getChildren().addAll(createForm(), assignForm());
        } else {
            Label note = new Label("Only the project owner can create and assign tasks.");
            note.getStyleClass().add("muted");
            content.getChildren().add(note);
        }
        listContent = content;
        setCenter(content);
    }

    /** The shared task list (read by the Gantt chart). JavaFX thread only. */
    public ObservableList<TaskItem> tasks() {
        return tasks;
    }

    public TaskItem find(long taskId) {
        for (TaskItem t : tasks) {
            if (t.id() == taskId) return t;
        }
        return null;
    }

    /** Adds the task, or replaces the one with the same id (an event may repeat what a reload brought). */
    void put(TaskItem t) {
        if (detail != null && detail.taskId() == t.id()) detail.show(t);   // the open task too
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).id() == t.id()) {
                tasks.set(i, t);
                updateStatus();
                return;
            }
        }
        tasks.add(t);
        updateStatus();
    }

    // ---------------------------------------------------------------- task details (STEP 13)

    /** Shows the task's details in place of the list (title, dates, status, assignee already known). */
    public void openTask(long taskId) {
        TaskItem t = find(taskId);
        if (t == null) return;
        newComments.remove(taskId);
        list.refresh();
        detail = new TaskDetailView(app, this, t, owner);
        setCenter(detail);
        detail.reload();                                              // GET_COMMENTS + GET_ATTACHMENTS
    }

    /** "&lt; All tasks": back to the list and ask for the latest tasks (GET_TASKS). */
    void backToList() {
        closeDetail();
        reload();
    }

    void closeDetail() {
        detail = null;
        setCenter(listContent);
    }

    /** UC-12 E1 / UC-13 E3 / UC-14 E3: "This task no longer exists", reload tasks. */
    void taskGone() {
        if (detail == null) return;      // several requests of the same task can fail with 403
        closeDetail();
        reload();
        app.showError("This task no longer exists");
    }

    /** When the project opens and after a reconnect: the list and the open task. */
    public void reloadAll() {
        reload();
        if (detail != null) detail.reload();
    }

    // ---------------------------------------------------------------- GET_TASKS

    /** When the project opens, after a reconnect, and when the Gantt tab is opened. */
    public void reload() {
        status.setText("Loading...");
        retry.setVisible(false);
        app.call(Command.GET_TASKS, null, this::showTasks, fail -> {
            if (fail.code() == 402 || fail.code() == 301) {      // UC-11 E1, E2: back to the project list
                app.showProjects();
                app.showError(fail.text());
                return;
            }
            status.setText(fail.text());                         // E4
            retry.setVisible(true);
        }, Long.toString(projectId));
    }

    private void showTasks(Message res) {
        try {
            setTasks(TaskItem.fromResponse(res));
        } catch (ResponseReader.UnexpectedResponseException e) {
            status.setText("Unexpected server response");        // E3
            retry.setVisible(true);
        }
    }

    /** Replaces the whole list (GET_TASKS answered here or in the Gantt tab). */
    public void setTasks(List<TaskItem> items) {
        tasks.setAll(items);
        retry.setVisible(false);
        updateStatus();
    }

    private void updateStatus() {
        long done = tasks.stream().filter(t -> "COMPLETED".equals(t.status())).count();
        status.setText(tasks.isEmpty() ? "" : tasks.size() + " task(s), " + done + " completed");
    }

    // ---------------------------------------------------------------- events

    /** TASK_* events of the open project (ProjectView routes them here). */
    public void onEvent(Message evt) {
        try {
            if (Long.parseLong(evt.field(0)) != projectId) return;
            switch (evt.head()) {
                // EVT|TASK_CREATED|projectId|taskId|b64 title|startDate|dueDate|NOT_STARTED|-
                case "TASK_CREATED" -> put(TaskItem.parse(evt.field(1), evt.field(2), evt.field(3),
                        evt.field(4), evt.field(5), evt.field(6)));
                // EVT|TASK_ASSIGNED|projectId|taskId|username
                case "TASK_ASSIGNED" -> {
                    TaskItem t = find(Long.parseLong(evt.field(1)));
                    if (t != null) put(t.withAssignee(TaskItem.assigneeOf(evt.field(2))));
                }
                // EVT|TASK_STATUS_CHANGED|projectId|taskId|status|byUsername (UC-13 step 5)
                case "TASK_STATUS_CHANGED" -> {
                    long id = Long.parseLong(evt.field(1));
                    String newStatus = ResponseReader.oneOf(evt.field(2), TaskItem.STATUSES.toArray(String[]::new));
                    Validators.username(evt.field(3));
                    TaskItem t = find(id);
                    if (t != null) put(t.withStatus(newStatus));        // list, Gantt colour, open task
                    if (detail != null && detail.taskId() == id) {
                        detail.showStatusInfo("@" + evt.field(3) + " set it to " + TaskItem.statusLabel(newStatus));
                    }
                }
                // EVT|COMMENT_ADDED|projectId|taskId|commentId|author|b64 content|timestamp (UC-14 step 5)
                case "COMMENT_ADDED" -> {
                    long id = Long.parseLong(evt.field(1));
                    if (detail != null && detail.taskId() == id) {
                        detail.onCommentAdded(evt);                        // viewing the task: append it
                    } else if (find(id) != null) {
                        newComments.merge(id, 1, Integer::sum);           // others: comment counter
                        list.refresh();
                    }
                }
                // EVT|FILE_ATTACHED|projectId|taskId|fileId|b64 fileName|fileSize|uploader (UC-15 step 8)
                case "FILE_ATTACHED" -> {
                    long id = Long.parseLong(evt.field(1));
                    if (detail != null && detail.taskId() == id) detail.onFileAttached(evt);
                }
                // EVT|FILE_DELETED|projectId|taskId|fileId|byUsername (UC-20 step 3)
                case "FILE_DELETED" -> {
                    long id = Long.parseLong(evt.field(1));
                    if (detail != null && detail.taskId() == id) detail.onFileDeleted(evt);
                }
                default -> { }
            }
            updateStatus();
        } catch (RuntimeException | ProtocolException | ResponseReader.UnexpectedResponseException e) {
            status.setText("Unexpected event from the server");
        }
    }

    // ---------------------------------------------------------------- UC-09

    private VBox createForm() {
        title.setPromptText("Task title");
        title.textProperty().addListener((o, a, b) -> titleCounter.setText(b.trim().length() + "/200"));
        description.setPromptText("Description (optional)");
        description.setPrefRowCount(3);
        description.setWrapText(true);
        description.textProperty().addListener((o, a, b) -> descCounter.setText(b.trim().length() + "/2000"));

        // Dates: picker only, no free typing (field table); due cannot be before start.
        startDate.setEditable(false);
        dueDate.setEditable(false);
        startDate.setConverter(dayConverter());                         // dd/MM/yyyy like the list
        dueDate.setConverter(dayConverter());
        startDate.setPromptText("Start date");
        dueDate.setPromptText("Due date");
        startDate.setValue(LocalDate.now());
        dueDate.setDayCellFactory(p -> new DateCell() {
            @Override
            public void updateItem(LocalDate day, boolean empty) {
                super.updateItem(day, empty);
                LocalDate start = startDate.getValue();
                setDisable(empty || (start != null && day.isBefore(start)));   // days before start disabled
            }
        });
        startDate.valueProperty().addListener((o, a, start) -> {
            if (start != null && dueDate.getValue() != null && dueDate.getValue().isBefore(start)) {
                dueDate.setValue(start);
            }
        });

        create.getStyleClass().add("primary");
        create.setOnAction(e -> create());
        createResult.setWrapText(true);
        titleCounter.getStyleClass().add("muted");
        descCounter.getStyleClass().add("muted");
        titleCounter.setMinWidth(Region.USE_PREF_SIZE);
        HBox.setHgrow(title, Priority.ALWAYS);
        HBox titleRow = new HBox(8, title, titleCounter);
        titleRow.setAlignment(Pos.CENTER_LEFT);
        FlowPane dates = new FlowPane(8, 8, new Label("Start"), startDate, new Label("Due"), dueDate);
        dates.setAlignment(Pos.CENTER_LEFT);
        HBox createRow = new HBox(8, create, createResult);
        createRow.setAlignment(Pos.CENTER_LEFT);
        Label formTitle = new Label("New task");
        formTitle.getStyleClass().add("section-title");
        VBox form = new VBox(8, formTitle, titleRow, description, descCounter, dates, createRow);
        form.getStyleClass().add("card");
        return form;
    }

    private void create() {
        setResult(createResult, false, "");
        String t;
        String d;
        try {
            t = Validators.shortText(title.getText(), 1, 200);
            d = Validators.longText(description.getText().replace("\r\n", "\n"), 0, 2000);
        } catch (ProtocolException e) {
            setResult(createResult, false, e.error().code() == 101 ? "Task title is required" : e.getMessage());
            return;
        }
        LocalDate start = startDate.getValue();
        LocalDate due = dueDate.getValue();
        if (start == null || due == null) {
            setResult(createResult, false, "Pick a start date and a due date");
            return;
        }
        if (start.isAfter(due)) {
            setResult(createResult, false, "The start date cannot be after the due date");
            return;
        }
        app.call(Command.CREATE_TASK, create, res -> {
            try {
                ResponseReader.fieldCount(res, 1);
                long id = ResponseReader.number(res.field(0));
                TaskItem created = new TaskItem(id, t, start, due, "NOT_STARTED", null);
                put(created);                                            // step 5: add to the list (and Gantt)
                updateStatus();
                title.clear();
                description.clear();
                list.getSelectionModel().select(created);
                list.scrollTo(created);
                setResult(createResult, true, "Task created - assign it now below");  // step 5: "Assign now"
                assignee.requestFocus();
            } catch (ResponseReader.UnexpectedResponseException e) {
                setResult(createResult, false, e.getMessage());
            }
        }, fail -> {
            if (fail.code() == 402) {                                    // E3
                app.showProjects();
                app.showError("Project no longer exists");
                return;
            }
            setResult(createResult, false, switch (fail.code()) {       // the form is kept (E5)
                case 101 -> "Task title and both dates are required";   // E1
                case 102 -> "Check the title, the description and the dates"; // E2
                case 301, 302 -> "You can no longer manage this project"; // E4
                default -> fail.text();
            });
        }, Long.toString(projectId), Base64Url.encodeText(t), d.isEmpty() ? "" : Base64Url.encodeText(d),
                start.toString(), due.toString());                      // LocalDate.toString() = yyyy-MM-dd
    }

    // ---------------------------------------------------------------- UC-10

    private VBox assignForm() {
        // Chosen from the member list (UC-06), never typed. Refreshed each time it opens.
        assignee.setPromptText("Choose a member");
        assignee.setOnShowing(e -> assignee.getItems().setAll(members.get()));
        assignee.getItems().setAll(members.get());
        assignee.setCellFactory(v -> new MemberCell());
        assignee.setButtonCell(new MemberCell());
        assign.getStyleClass().add("primary");
        assign.setOnAction(e -> assign());
        assignResult.setWrapText(true);
        list.getSelectionModel().selectedItemProperty().addListener((o, a, t) -> {
            assignTarget.setText(t == null ? "Select a task in the list" : "Task: " + t.title());
            setResult(assignResult, false, "");
        });
        Label formTitle = new Label("Assign task");
        formTitle.getStyleClass().add("section-title");
        FlowPane row = new FlowPane(8, 8, assignee, assign);
        row.setAlignment(Pos.CENTER_LEFT);
        VBox form = new VBox(8, formTitle, assignTarget, row, assignResult);
        form.getStyleClass().add("card");
        return form;
    }

    private void assign() {
        TaskItem task = list.getSelectionModel().getSelectedItem();
        MemberItem member = assignee.getValue();
        if (task == null) {
            setResult(assignResult, false, "Select a task in the list first");
            return;
        }
        if (member == null) {
            setResult(assignResult, false, "Choose a member");
            return;
        }
        String user = member.username();
        app.call(Command.ASSIGN_TASK, assign, res -> {
            TaskItem now = find(task.id());
            if (now != null) put(now.withAssignee(user));                // step 5: assignee shown on the task
            setResult(assignResult, true, "Assigned to " + user);
        }, fail -> {
            if (fail.code() == 403) reload();                            // E1: reload tasks
            setResult(assignResult, false, switch (fail.code()) {
                case 403 -> "This task no longer exists";                // E1
                case 301, 302 -> "You can no longer manage this project"; // E2
                case 401 -> "No user with that username";                // E3
                case 304 -> user + " is not a member of this project";   // E4
                default -> fail.text();                                  // E5
            });
        }, Long.toString(task.id()), user);
    }

    private static javafx.util.StringConverter<LocalDate> dayConverter() {
        return new javafx.util.StringConverter<>() {
            @Override
            public String toString(LocalDate d) {
                return d == null ? "" : DAY.format(d);
            }

            @Override
            public LocalDate fromString(String s) {
                return s == null || s.isBlank() ? null : LocalDate.parse(s.trim(), DAY);
            }
        };
    }

    private static void setResult(Label label, boolean ok, String text) {
        label.getStyleClass().setAll("label", ok ? "success-text" : "error-text");
        label.setText(text);
    }

    // ---------------------------------------------------------------- cells

    private static final class MemberCell extends ListCell<MemberItem> {
        @Override
        protected void updateItem(MemberItem m, boolean empty) {
            super.updateItem(m, empty);
            setText(empty || m == null ? null : m.displayName() + "  @" + m.username());
        }
    }

    /** Title, dates, status badge, assignee, overdue mark. */
    private final class TaskCell extends ListCell<TaskItem> {
        @Override
        protected void updateItem(TaskItem t, boolean empty) {
            super.updateItem(t, empty);
            setText(null);
            if (empty || t == null) {
                setGraphic(null);
                return;
            }
            Label name = new Label(t.title());
            name.getStyleClass().add("item-title");
            name.setMinWidth(0);
            Label dates = new Label(DAY.format(t.start()) + "  →  " + DAY.format(t.due()));
            dates.getStyleClass().add("muted");
            Label state = new Label(TaskItem.statusLabel(t.status()));
            state.getStyleClass().addAll("badge", TaskItem.statusStyle(t.status()));
            HBox top = new HBox(8, name, state);
            top.setAlignment(Pos.CENTER_LEFT);
            if (t.isOverdue(LocalDate.now())) {                          // UC-09 A3 / UC-11 A2
                Label late = new Label("Overdue");
                late.getStyleClass().addAll("badge", "overdue");
                top.getChildren().add(late);
            }
            Integer unseen = newComments.get(t.id());
            if (unseen != null) {                                        // UC-14 step 5: comment counter
                Label c = new Label(unseen + " new comment" + (unseen > 1 ? "s" : ""));
                c.getStyleClass().addAll("badge", "new-comments");
                top.getChildren().add(c);
            }
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            Label who = new Label(t.assignee() == null ? "Unassigned" : "@" + t.assignee());
            who.getStyleClass().add(t.assignee() == null ? "muted" : "item-assignee");
            who.setMinWidth(Region.USE_PREF_SIZE);
            HBox row = new HBox(10, new VBox(3, top, dates), gap, who);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
            setPrefWidth(0);                                             // wrap to the list width
        }
    }
}
