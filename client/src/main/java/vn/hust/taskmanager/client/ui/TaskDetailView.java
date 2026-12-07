package vn.hust.taskmanager.client.ui;

import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.net.Connection;
import vn.hust.taskmanager.client.net.FileTransfer;
import vn.hust.taskmanager.client.net.FileTransfer.CancelledException;
import vn.hust.taskmanager.client.net.FileTransfer.TransferException;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.client.net.ResponseReader.UnexpectedResponseException;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * Details of one task, shown inside the Tasks tab (STEP 13):
 *  - UC-12 View task details: title, dates, assignee (already known from GET_TASKS) +
 *    GET_TASK_DESCRIPTION, GET_COMMENTS and GET_ATTACHMENTS (three separate requests)
 *  - UC-13 Update task status: dropdown, enabled only for the assignee and the owner
 *  - UC-14 Add comment, kept live by EVT|COMMENT_ADDED
 *  - UC-15 Attach file (STEP 14): Select file -> (optional) Open to check it locally -> Attach;
 *    upload on a background thread with a progress bar and Cancel; FILE_ATTACHED from other
 *    members adds their files live
 *  - UC-20 Delete file: Delete (uploader or owner) after a confirmation; FILE_DELETED removes it live
 *  - UC-16 Download file (STEP 15): Download button on each file, save dialog, progress bar,
 *    Cancel; a download cut by a lost connection resumes after the reconnect (missing chunks only)
 */
public class TaskDetailView extends VBox {
    static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault());

    enum State { SENT, SENDING, FAILED }

    /** One comment. id = 0 while it is still ours and unsent. */
    record CommentLine(long id, String author, String content, long timestamp, State state) {}

    protected final ClientApp app;
    private final TasksTab parent;
    private final boolean owner;
    private TaskItem task;

    // ---- info + status (UC-13)
    private final Label title = new Label();
    private final Label dates = new Label();
    private final Label assignee = new Label();
    private final Label overdue = new Label("Overdue");
    private final ComboBox<String> statusBox = new ComboBox<>();
    private final Label statusResult = new Label();
    private boolean updating = false;     // true while the dropdown is set by code, not by the user
    private final Label description = new Label();
    private final Button descriptionRetry = new Button("Retry");

    // ---- comments (UC-12, UC-14)
    private final TreeMap<Long, CommentLine> comments = new TreeMap<>();   // by commentId: same order everywhere
    private final List<CommentLine> pending = new ArrayList<>();
    private final ListView<CommentLine> commentList = new ListView<>();
    private final Label commentStatus = new Label();
    private final Button commentRetry = new Button("Retry");
    private final TextArea input = new TextArea();
    private final Label counter = new Label("0/2000");
    private final Button send = new Button("Send");

    // ---- attachments (UC-12; upload STEP 14, download STEP 15)
    protected final ListView<AttachmentItem> fileList = new ListView<>();
    protected final Label fileStatus = new Label();
    private final Button fileRetry = new Button("Retry");
    protected final HBox fileActions = new HBox(8);

    // ---- upload (UC-15, STEP 14)
    private final Button selectFile = new Button("Select file...");
    private final Label selectedName = new Label("No file selected");
    private final Button openFile = new Button("Open");
    private final Button attach = new Button("Attach");
    private Path selected;                      // picked and checked, not sent yet (step 1)
    private final HBox selectRow = new HBox(8);
    private final Label attachRule = new Label();
    private final ProgressBar uploadBar = new ProgressBar(0);
    private final Button cancelUpload = new Button("Cancel");
    private final Button retryUpload = new Button("Retry upload");
    private volatile boolean cancelRequested = false;
    private Path lastUpload;                    // for "Retry upload" after a failure

    // ---- download (UC-16, STEP 15)
    private final BooleanProperty downloading = new SimpleBooleanProperty(false);
    private final ProgressBar downloadBar = new ProgressBar(0);
    private final Button cancelDownload = new Button("Cancel");
    private final Button retryDownload = new Button("Retry download");
    private final Label downloadStatus = new Label();
    private final HBox downloadActions = new HBox(8);
    private volatile boolean cancelDownloadRequested = false;
    private FileTransfer.Download job;          // a download that stopped and can be resumed (A1), or null
    private String jobName;
    private boolean jobInterrupted = false;     // connection lost: resumed by itself after the reconnect

    TaskDetailView(ClientApp app, TasksTab parent, TaskItem task, boolean owner) {
        this.app = app;
        this.parent = parent;
        this.task = task;
        this.owner = owner;
        setSpacing(14);

        // ---- header + info
        Button back = new Button("< All tasks");
        back.setOnAction(e -> parent.backToList());
        title.getStyleClass().add("title");
        title.setWrapText(true);
        HBox header = new HBox(12, back, title);
        header.setAlignment(Pos.CENTER_LEFT);

        overdue.getStyleClass().addAll("badge", "overdue");
        overdue.managedProperty().bind(overdue.visibleProperty());
        dates.getStyleClass().add("muted");
        statusBox.getItems().setAll(TaskItem.STATUSES);
        statusBox.setCellFactory(v -> new StatusCell());
        statusBox.setButtonCell(new StatusCell());
        statusBox.valueProperty().addListener((o, before, now) -> {
            if (!updating && now != null && !now.equals(this.task.status())) changeStatus(now);
        });
        statusResult.setWrapText(true);
        FlowPane info = new FlowPane(16, 8, dates, assignee, overdue);
        info.setAlignment(Pos.CENTER_LEFT);
        HBox statusRow = new HBox(8, new Label("Status"), statusBox, statusResult);
        statusRow.setAlignment(Pos.CENTER_LEFT);
        description.setWrapText(true);
        description.setMaxWidth(Double.MAX_VALUE);
        descriptionRetry.setOnAction(e -> loadDescription());
        descriptionRetry.managedProperty().bind(descriptionRetry.visibleProperty());
        description.setMinHeight(Region.USE_PREF_SIZE);              // long text wraps over several lines
        VBox descriptionRow = new VBox(6, description, descriptionRetry);   // a VBox lets the Label wrap
        VBox infoCard = new VBox(10, info, descriptionRow, statusRow);
        infoCard.getStyleClass().add("card");

        getChildren().addAll(header, infoCard, commentsCard(), filesCard());
        show(task);
    }

    public long taskId() {
        return task.id();
    }

    /** Description and both lists (when the task is opened, after a reconnect). */
    public void reload() {
        loadDescription();
        loadComments();
        loadAttachments();
        if (job != null && jobInterrupted && !downloading.get()) {
            download(job, jobName);                                       // UC-16 A1: only the missing chunks
        }
    }

    // ---------------------------------------------------------------- info, UC-13

    /** The task changed (own RES, TASK_ASSIGNED, TASK_STATUS_CHANGED): redraw without sending anything. */
    void show(TaskItem t) {
        this.task = t;
        title.setText(t.title());
        dates.setText(TasksTab.DAY.format(t.start()) + "  →  " + TasksTab.DAY.format(t.due()));
        assignee.setText(t.assignee() == null ? "Not assigned" : "Assigned to @" + t.assignee());
        overdue.setVisible(t.isOverdue(LocalDate.now()));
        updating = true;
        statusBox.setValue(t.status());
        updating = false;
        // Rule 4 / UC-13 field table: dropdown enabled only for the assignee and the owner
        // (UC-10 step 5: becomes enabled for the new assignee when TASK_ASSIGNED arrives).
        boolean mayChange = owner || (t.assignee() != null && t.assignee().equals(app.username()));
        statusBox.setDisable(!mayChange);
        // Rule 5 / UC-15 field table: Select file only for the assignee and the owner (server: 303)
        selectRow.setVisible(mayChange);
        attachRule.setVisible(!mayChange);
        attachRule.setText(t.assignee() == null ? "Only the owner can attach files to an unassigned task"
                : "Only @" + t.assignee() + " or the owner can attach files");
        if (!mayChange) setSelected(null);
        if (!mayChange && t.assignee() == null) {
            setResult(statusResult, false, "Only the owner can change an unassigned task");   // A3
        } else if (!mayChange) {
            setResult(statusResult, false, "Only @" + t.assignee() + " or the owner can change the status");
        }
    }

    /** Text next to the dropdown, e.g. "bob changed the status" (from TASK_STATUS_CHANGED). */
    void showStatusInfo(String text) {
        setResult(statusResult, true, text);
    }

    private void changeStatus(String status) {
        setResult(statusResult, false, "");
        TaskItem before = task;
        app.call(Command.UPDATE_TASK_STATUS, statusBox, res -> {
            try {
                ResponseReader.fieldCount(res, 2);                          // OK|taskId|status
                // the RES repeats the stored status: always show what the server saved
                String stored = ResponseReader.oneOf(res.field(1), TaskItem.STATUSES.toArray(String[]::new));
                parent.put(before.withStatus(stored));                      // list + Gantt + this view
                setResult(statusResult, true, "Saved");
            } catch (UnexpectedResponseException e) {
                show(before);
                setResult(statusResult, false, e.getMessage());
            }
        }, fail -> {
            switch (fail.code()) {
                case 403 -> parent.taskGone();                              // E3
                case 301, 402 -> {                                          // E4: back to the project list
                    app.showProjects();
                    app.showError(fail.text());
                }
                default -> {
                    show(task);                                             // dropdown reset (E1, E6)
                    setResult(statusResult, false, switch (fail.code()) {
                        case 303 -> "Only the assignee or the owner can change this task";  // E1
                        case 900 -> "Not saved, please try again";                         // E6
                        default -> fail.text();                                            // timeout, lost
                    });
                }
            }
        }, Long.toString(before.id()), status);
    }

    // ---------------------------------------------------------------- comments, UC-12 / UC-14

    private VBox commentsCard() {
        Label header = new Label("Comments");
        header.getStyleClass().add("section-title");
        commentList.setPlaceholder(new Label("No comments yet"));             // UC-12 A1
        commentList.setCellFactory(v -> new CommentCell());
        commentList.setMinHeight(90);
        commentList.setPrefHeight(220);
        commentList.setOnMouseClicked(e -> {                                   // UC-14 E5: click to retry
            CommentLine c = commentList.getSelectionModel().getSelectedItem();
            if (c != null && c.state() == State.FAILED) {
                pending.remove(c);
                deliver(c.content());
            }
        });
        commentRetry.setVisible(false);
        commentRetry.managedProperty().bind(commentRetry.visibleProperty());
        commentRetry.setOnAction(e -> loadComments());
        commentStatus.getStyleClass().add("muted");

        input.setPrefRowCount(2);
        input.setWrapText(true);
        input.setPromptText("Write a comment (Ctrl/Cmd+Enter to send)");
        send.setDisable(true);                                                 // E1: disabled when empty
        send.getStyleClass().add("primary");
        send.setMinWidth(Region.USE_PREF_SIZE);
        send.setMaxWidth(Double.MAX_VALUE);
        counter.getStyleClass().add("muted");
        counter.setMinWidth(Region.USE_PREF_SIZE);
        input.textProperty().addListener((o, a, b) -> {
            counter.setText(b.trim().length() + "/2000");
            send.setDisable(b.trim().isEmpty());
        });
        input.setOnKeyPressed(e -> {
            if (e.isShortcutDown() && e.getCode() == javafx.scene.input.KeyCode.ENTER && !send.isDisable()) {
                sendInput();
            }
        });
        send.setOnAction(e -> sendInput());
        HBox.setHgrow(input, Priority.ALWAYS);
        HBox inputRow = new HBox(8, input, new VBox(4, send, counter));
        HBox statusRow = new HBox(8, commentRetry, commentStatus);
        statusRow.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(10, header, commentList, statusRow, inputRow);
        card.getStyleClass().add("card");
        return card;
    }

    /** UC-12: RES|id|OK|b64 description (empty field = no description, A1). */
    private void loadDescription() {
        description.getStyleClass().setAll("label", "muted");
        description.setText("Loading...");
        descriptionRetry.setVisible(false);
        app.call(Command.GET_TASK_DESCRIPTION, null, res -> {
            try {
                ResponseReader.fieldCount(res, 1);
                String text = res.field(0).isEmpty() ? ""
                        : Validators.longText(Base64Url.decodeText(res.field(0)), 0, 2000);
                if (text.isEmpty()) {
                    description.setText("No description");
                } else {
                    description.getStyleClass().setAll("label", "task-description");
                    description.setText(text);
                }
            } catch (UnexpectedResponseException | ProtocolException e) {
                description.setText("Unexpected server response");
                descriptionRetry.setVisible(true);
            }
        }, fail -> onLoadFail(fail, description, descriptionRetry), Long.toString(task.id()));
    }

    private void loadComments() {
        commentStatus.setText("Loading...");
        commentRetry.setVisible(false);
        app.call(Command.GET_COMMENTS, null, res -> {
            try {
                List<CommentLine> rows = new ArrayList<>();
                for (List<String> f : ResponseReader.items(res, 4)) {        // commentId,author,b64 content,timestamp
                    Validators.username(f.get(1));
                    rows.add(new CommentLine(ResponseReader.number(f.get(0)), f.get(1),
                            Base64Url.decodeText(f.get(2)), ResponseReader.number(f.get(3)), State.SENT));
                }
                for (CommentLine c : rows) comments.put(c.id(), c);         // events may already have added some
                commentStatus.setText("");
                refreshComments();
                commentList.scrollTo(commentList.getItems().size() - 1);
            } catch (UnexpectedResponseException | ProtocolException e) {
                commentStatus.setText("Unexpected server response");
                commentRetry.setVisible(true);
            }
        }, fail -> onLoadFail(fail, commentStatus, commentRetry), Long.toString(task.id()));
    }

    private void sendInput() {
        String text;
        try {
            // same rule as the server: long text 1-2000 after trim, only line break / tab allowed
            text = Validators.longText(input.getText().replace("\r\n", "\n"), 1, 2000);
        } catch (ProtocolException e) {
            commentStatus.setText(e.error().code() == 101 ? "" : "Comment is too long");   // E2
            return;
        }
        input.clear();
        deliver(text);
    }

    /** Shows the comment as "sending", sends ADD_COMMENT, then marks it sent or "not sent - retry". */
    private void deliver(String text) {
        CommentLine line = new CommentLine(0, app.username(), text, 0, State.SENDING);
        pending.add(line);
        refreshComments();
        commentList.scrollTo(commentList.getItems().size() - 1);
        long taskId = task.id();
        app.call(Command.ADD_COMMENT, null, res -> {
            pending.remove(line);
            try {
                ResponseReader.fieldCount(res, 2);                          // OK|commentId|timestamp
                long id = ResponseReader.number(res.field(0));
                comments.put(id, new CommentLine(id, line.author(), text, ResponseReader.number(res.field(1)),
                        State.SENT));
            } catch (UnexpectedResponseException e) {
                pending.add(failed(line));
            }
            refreshComments();
        }, fail -> {
            pending.remove(line);
            switch (fail.code()) {
                case 403 -> parent.taskGone();                              // E3
                case 301, 402 -> {                                          // E4
                    app.showProjects();
                    app.showError(fail.text());
                }
                default -> {
                    if (fail.code() == 102) commentStatus.setText("Comment is too long");  // E2
                    pending.add(failed(line));                              // E5 lost / timeout, E6 900
                    refreshComments();
                }
            }
        }, Long.toString(taskId), Base64Url.encodeText(text));
    }

    private static CommentLine failed(CommentLine c) {
        return new CommentLine(0, c.author(), c.content(), 0, State.FAILED);
    }

    /** EVT|COMMENT_ADDED|projectId|taskId|commentId|authorUsername|b64 content|timestamp for this task. */
    void onCommentAdded(Message evt) throws ProtocolException {
        long id = Long.parseLong(evt.field(2));
        Validators.username(evt.field(3));
        comments.putIfAbsent(id, new CommentLine(id, evt.field(3), Base64Url.decodeText(evt.field(4)),
                Long.parseLong(evt.field(5)), State.SENT));                 // A2: ordered by commentId
        refreshComments();
        commentList.scrollTo(commentList.getItems().size() - 1);
    }

    private void refreshComments() {
        List<CommentLine> all = new ArrayList<>(comments.values());         // oldest first
        all.addAll(pending);
        commentList.getItems().setAll(all);
    }

    // ---------------------------------------------------------------- attachments, UC-12

    private VBox filesCard() {
        Label header = new Label("Files");
        header.getStyleClass().add("section-title");
        fileList.setPlaceholder(new Label("No files"));                        // UC-12 A1
        fileList.setCellFactory(v -> new FileCell());
        fileList.setMinHeight(70);
        fileList.setPrefHeight(150);
        fileRetry.setVisible(false);
        fileRetry.managedProperty().bind(fileRetry.visibleProperty());
        fileRetry.setOnAction(e -> loadAttachments());
        fileStatus.getStyleClass().add("muted");
        fileStatus.setWrapText(true);
        fileActions.setAlignment(Pos.CENTER_LEFT);
        // step 1 split in three: pick a file, optionally open it locally to check it, then Attach
        selectFile.setOnAction(e -> chooseFile());
        selectFile.setMinWidth(Region.USE_PREF_SIZE);
        selectedName.getStyleClass().add("muted");
        selectedName.setMinWidth(0);
        openFile.setOnAction(e -> openSelected());
        openFile.setMinWidth(Region.USE_PREF_SIZE);
        attach.getStyleClass().add("primary");
        attach.setOnAction(e -> {
            if (selected != null) upload(selected);
        });
        attach.setMinWidth(Region.USE_PREF_SIZE);
        setSelected(null);
        selectRow.getChildren().setAll(selectFile, selectedName, openFile, attach);
        selectRow.setAlignment(Pos.CENTER_LEFT);
        selectRow.managedProperty().bind(selectRow.visibleProperty());
        attachRule.getStyleClass().add("muted");
        attachRule.setWrapText(true);
        attachRule.managedProperty().bind(attachRule.visibleProperty());
        uploadBar.setPrefWidth(160);
        cancelUpload.setOnAction(e -> cancelRequested = true);           // A1: UPLOAD_ABORT before the next chunk
        retryUpload.setOnAction(e -> {
            if (lastUpload != null) upload(lastUpload);
        });
        for (javafx.scene.Node n : List.of(uploadBar, cancelUpload, retryUpload)) {
            n.setVisible(false);
            n.managedProperty().bind(n.visibleProperty());
        }
        fileActions.getChildren().addAll(uploadBar, cancelUpload, retryUpload, fileRetry, fileStatus);

        downloadBar.setPrefWidth(160);
        cancelDownload.setOnAction(e -> cancelDownloadRequested = true);    // A2: stop asking, delete the temp file
        retryDownload.setOnAction(e -> {
            if (job != null) download(job, jobName);
        });
        downloadStatus.setWrapText(true);
        downloadActions.setAlignment(Pos.CENTER_LEFT);
        downloadActions.getChildren().addAll(downloadBar, cancelDownload, retryDownload, downloadStatus);
        for (javafx.scene.Node n : List.of(downloadBar, cancelDownload, retryDownload, downloadActions)) {
            n.setVisible(false);
            n.managedProperty().bind(n.visibleProperty());
        }
        VBox card = new VBox(10, header, fileList, selectRow, attachRule, fileActions, downloadActions);
        card.getStyleClass().add("card");
        return card;
    }

    protected void loadAttachments() {
        fileStatus.setText("Loading...");
        fileRetry.setVisible(false);
        app.call(Command.GET_ATTACHMENTS, null, res -> {
            try {
                List<AttachmentItem> rows = new ArrayList<>();
                for (List<String> f : ResponseReader.items(res, 5)) {        // fileId,b64 name,size,uploader,timestamp
                    rows.add(AttachmentItem.parse(f.get(0), f.get(1), f.get(2), f.get(3), f.get(4)));
                }
                fileList.getItems().setAll(rows);                           // newest first, as sent
                fileStatus.setText("");
            } catch (UnexpectedResponseException e) {
                fileStatus.setText("Unexpected server response");
                fileRetry.setVisible(true);
            }
        }, fail -> onLoadFail(fail, fileStatus, fileRetry), Long.toString(task.id()));
    }

    // ---------------------------------------------------------------- upload, UC-15 (STEP 14)

    /** Step 1a: pick a file. The client checks (name, 1 byte .. 10 MB) run now, before Attach. */
    private void chooseFile() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Select a file for \"" + task.title() + "\" (max 10 MB)");
        File f = chooser.showOpenDialog(getScene() == null ? null : getScene().getWindow());
        if (f == null) return;
        try {
            FileTransfer.checkUpload(f.getName(), f.length());           // picker refuses > 10 MB (E1), empty (E2)
        } catch (TransferException e) {
            setSelected(null);
            setResult(fileStatus, false, e.getMessage());
            return;
        }
        setSelected(f.toPath());
        fileStatus.setText("");
    }

    /** Shows the picked file; Open and Attach work only when there is one. */
    private void setSelected(Path file) {
        selected = file;
        selectedName.setText(file == null ? "No file selected"
                : file.getFileName() + " (" + AttachmentItem.humanSize(file.toFile().length()) + ")");
        openFile.setDisable(file == null);
        attach.setDisable(file == null);
    }

    /** Step 1b: open the picked file with the computer's default app. Local only: nothing is sent. */
    private void openSelected() {
        if (selected != null) app.getHostServices().showDocument(selected.toUri().toString());
    }

    /** Steps 1-8 on a background thread; the screen is only touched through Platform.runLater. */
    private void upload(Path file) {
        String name = file.getFileName().toString();
        retryUpload.setVisible(false);
        try {
            FileTransfer.checkUpload(name, file.toFile().length());       // picker refuses > 10 MB (E1), empty (E2)
        } catch (TransferException e) {
            setResult(fileStatus, false, e.getMessage());
            return;
        }
        Connection conn = app.connection();
        if (conn == null || !conn.isConnected()) {
            setResult(fileStatus, false, "Not connected to the server");
            return;
        }
        lastUpload = file;
        cancelRequested = false;
        attach.setDisable(true);
        selectFile.setDisable(true);
        uploadBar.setProgress(0);
        uploadBar.setVisible(true);
        cancelUpload.setVisible(true);
        fileStatus.getStyleClass().setAll("label", "muted");
        fileStatus.setText("Uploading " + name + "...");
        app.uploadStarted();
        long taskId = task.id();

        Thread worker = new Thread(() -> {
            String error = null;
            int code = 0;
            try {
                FileTransfer.upload(conn, taskId, file, (done, total) -> Platform.runLater(() -> {
                    uploadBar.setProgress((double) done / total);         // step 3: (i + 1) / totalChunks
                    fileStatus.setText("Uploading " + name + ": " + done + "/" + total + " chunks");
                }), () -> cancelRequested);
            } catch (TransferException e) {
                code = e.code();
                error = e.getMessage();
            } catch (CancelledException e) {
                code = -1;
            }
            int failCode = code;
            String detail = error;
            Platform.runLater(() -> uploadFinished(name, failCode, detail));
        }, "upload");
        worker.setDaemon(true);
        worker.start();
    }

    /** failCode 0 with detail null = success, -1 = cancelled, otherwise the server code (0 = no code). */
    private void uploadFinished(String name, int failCode, String detail) {
        app.uploadFinished();
        selectFile.setDisable(false);
        attach.setDisable(selected == null);
        uploadBar.setVisible(false);
        cancelUpload.setVisible(false);
        if (failCode == 0 && detail == null) {
            setResult(fileStatus, true, "Uploaded " + name);
            lastUpload = null;
            setSelected(null);                                            // ready for the next file
            loadAttachments();                                            // step 8: the file is listed
            return;
        }
        if (failCode == -1) {
            setResult(fileStatus, false, "Upload cancelled");               // A1
            return;
        }
        if (failCode == 403) {                                            // E3
            parent.taskGone();
            return;
        }
        if (failCode == 301 || failCode == 402) {
            app.showProjects();
            app.showError(ErrorMessages.text(failCode));
            return;
        }
        setResult(fileStatus, false, switch (failCode) {
            case 601 -> "File is larger than 10 MB";                        // E1
            case 102 -> "Invalid file";                                     // E2
            case 602 -> "Upload error (bad chunk), please try again";       // E4
            case 406 -> "Upload expired, please try again";                 // E5
            case 604 -> "Upload incomplete, please try again";              // E6
            case 603 -> "File was corrupted in transfer";                   // E7
            case 900 -> "Server error, please try again";                   // E9
            case 303 -> "Only the assignee or the owner can attach files";  // E10: reassigned meanwhile
            case 0 -> detail + " - please try again";                       // E8 connection lost, timeout
            default -> ErrorMessages.text(failCode);
        });
        retryUpload.setVisible(true);                                      // starts again from UPLOAD_START
    }

    // ---------------------------------------------------------------- download, UC-16 (STEP 15)

    /** Step 1: the user presses Download and chooses where to save. */
    private void chooseSaveFile(AttachmentItem f) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save \"" + f.name() + "\"");
        chooser.setInitialFileName(f.name());
        // The Windows save dialog can drop the extension (e.g. "report" instead of "report.pdf"):
        // the bytes are right (SHA-256 checked) but Windows no longer knows how to open the file.
        String ext = extensionOf(f.name());
        if (!ext.isEmpty()) {
            chooser.getExtensionFilters().addAll(
                    new FileChooser.ExtensionFilter(ext.toUpperCase() + " file (*." + ext + ")", "*." + ext),
                    new FileChooser.ExtensionFilter("All files", "*.*"));
        }
        File target = chooser.showSaveDialog(getScene() == null ? null : getScene().getWindow());
        if (target == null) return;
        if (!ext.isEmpty() && !target.getName().toLowerCase().endsWith("." + ext.toLowerCase())) {
            target = new File(target.getParentFile(), target.getName() + "." + ext);   // put it back
        }
        download(new FileTransfer.Download(f.id(), target.toPath()), f.name());
    }

    /** "report.pdf" -> "pdf"; "" when there is none ("README", ".hidden", "name."). */
    static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot <= 0 || dot == fileName.length() - 1 ? "" : fileName.substring(dot + 1);
    }

    /** Steps 2-5 on a background thread; also Retry and the resume after a reconnect (same Download). */
    private void download(FileTransfer.Download d, String name) {
        job = d;
        jobName = name;
        jobInterrupted = false;
        downloadActions.setVisible(true);
        retryDownload.setVisible(false);
        Connection conn = app.connection();
        if (conn == null || !conn.isConnected()) {
            jobInterrupted = true;                                        // tried again after the reconnect
            setResult(downloadStatus, false, "Not connected to the server");
            retryDownload.setVisible(true);
            return;
        }
        cancelDownloadRequested = false;
        downloading.set(true);
        downloadBar.setProgress(d.totalChunks() == 0 ? 0 : (double) d.received() / d.totalChunks());
        downloadBar.setVisible(true);
        cancelDownload.setVisible(true);
        downloadStatus.getStyleClass().setAll("label", "muted");
        downloadStatus.setText((d.received() > 0 ? "Resuming " : "Downloading ") + name + "...");

        Thread worker = new Thread(() -> {
            int code = 0;
            String error = null;
            try {
                FileTransfer.download(conn, d, (done, total) -> Platform.runLater(() -> {
                    downloadBar.setProgress((double) done / total);           // step 3: progress bar
                    downloadStatus.setText("Downloading " + name + ": " + done + "/" + total + " chunks");
                }), () -> cancelDownloadRequested);
            } catch (TransferException e) {
                code = e.code();
                error = e.getMessage();
            } catch (CancelledException e) {
                code = -1;
            }
            int failCode = code;
            String detail = error;
            Platform.runLater(() -> downloadFinished(d, name, failCode, detail));
        }, "download");
        worker.setDaemon(true);
        worker.start();
    }

    /** failCode 0 with detail null = saved, -1 = cancelled, otherwise the server code (0 = no code). */
    private void downloadFinished(FileTransfer.Download d, String name, int failCode, String detail) {
        downloading.set(false);
        downloadBar.setVisible(false);
        cancelDownload.setVisible(false);
        if (failCode == 0 && detail == null) {
            job = null;
            setResult(downloadStatus, true, "Saved " + d.target);           // step 5: verified and renamed
            return;
        }
        boolean resumable = failCode == 0 || failCode == 900 || failCode == 603;
        if (!resumable || getScene() == null) {
            // stopped for good, or this screen was closed (log out...): nobody will resume it
            d.discard();
            job = null;
        }
        switch (failCode) {
            case -1 -> setResult(downloadStatus, false, "Download cancelled");                  // A2
            case 405 -> {                                                                        // E1
                setResult(downloadStatus, false, "This file no longer exists");
                loadAttachments();
            }
            case 301, 402 -> {                                                                   // E2
                app.showProjects();
                app.showError(ErrorMessages.text(failCode));
            }
            case 602 -> setResult(downloadStatus, false, "Download error (bad chunk index): " + detail); // E3
            case 900 -> setResult(downloadStatus, false, "Server error, please try again");      // E4
            case 603 -> setResult(downloadStatus, false, "Download corrupted");                  // E5: temp deleted
            case 0 -> {                                                                          // A1, E6
                jobInterrupted = job != null;          // resumed by itself when the screen reloads after a reconnect
                setResult(downloadStatus, false, detail + (d.received() > 0
                        ? " - " + d.received() + "/" + d.totalChunks() + " chunks kept" : ""));
            }
            default -> setResult(downloadStatus, false, ErrorMessages.text(failCode));
        }
        retryDownload.setVisible(job != null);
    }

    /** EVT|FILE_ATTACHED|projectId|taskId|fileId|b64 fileName|fileSize|uploaderUsername for this task (step 8). */
    void onFileAttached(Message evt) throws UnexpectedResponseException {
        // the event carries no time: the moment it arrives is shown until the next GET_ATTACHMENTS
        AttachmentItem f = AttachmentItem.parse(evt.field(2), evt.field(3), evt.field(4), evt.field(5),
                Long.toString(System.currentTimeMillis()));
        if (fileList.getItems().stream().noneMatch(x -> x.id() == f.id())) {
            fileList.getItems().add(0, f);                                // newest first
        }
    }

    // ---------------------------------------------------------------- delete, UC-20

    /** Steps 1-4: confirm, DELETE_ATTACHMENT, remove the row on OK. */
    private void deleteFile(AttachmentItem f, Button button) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete \"" + f.name() + "\"? This cannot be undone.", ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(null);
        if (getScene() != null) confirm.initOwner(getScene().getWindow());
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        app.call(Command.DELETE_ATTACHMENT, button, res -> {
            removeFile(f.id());
            setResult(fileStatus, true, "Deleted " + f.name());
        }, fail -> {
            switch (fail.code()) {
                case 405 -> {                                                    // E1, A2
                    removeFile(f.id());
                    setResult(fileStatus, false, "This file no longer exists");
                }
                case 301, 402 -> {                                               // E2
                    app.showProjects();
                    app.showError(fail.text());
                }
                default -> setResult(fileStatus, false, fail.text());           // E3 305, E4 900
            }
        }, Long.toString(f.id()));
    }

    private void removeFile(long fileId) {
        fileList.getItems().removeIf(x -> x.id() == fileId);
    }

    /** EVT|FILE_DELETED|projectId|taskId|fileId|byUsername for this task (UC-20 step 4). */
    void onFileDeleted(Message evt) {
        removeFile(Long.parseLong(evt.field(2)));
    }

    // ---------------------------------------------------------------- shared

    /** UC-12 exceptions: E1 403 task gone, E2 301 back to the project list, E3 900 Retry. */
    private void onLoadFail(ErrorMessages.Failure fail, Label status, Button retry) {
        switch (fail.code()) {
            case 403 -> parent.taskGone();
            case 301, 402 -> {
                app.showProjects();
                app.showError(fail.text());
            }
            default -> {
                status.setText(fail.text());
                retry.setVisible(true);
            }
        }
    }

    static void setResult(Label label, boolean ok, String text) {
        label.getStyleClass().setAll("label", ok ? "success-text" : "error-text");
        label.setText(text);
    }

    // ---------------------------------------------------------------- cells

    private static final class StatusCell extends ListCell<String> {
        @Override
        protected void updateItem(String s, boolean empty) {
            super.updateItem(s, empty);
            setText(empty || s == null ? null : TaskItem.statusLabel(s));
        }
    }

    private final class CommentCell extends ListCell<CommentLine> {
        @Override
        protected void updateItem(CommentLine c, boolean empty) {
            super.updateItem(c, empty);
            setText(null);
            if (empty || c == null) {
                setGraphic(null);
                return;
            }
            Label author = new Label(c.author().equals(app.username()) ? "You" : "@" + c.author());
            author.getStyleClass().add("item-title");
            Label meta = new Label(switch (c.state()) {
                case SENT -> TIME.format(Instant.ofEpochMilli(c.timestamp()));
                case SENDING -> "sending...";
                case FAILED -> "not sent - click to retry";                    // UC-14 E5
            });
            meta.getStyleClass().add(c.state() == State.FAILED ? "error-text" : "muted");
            Label text = new Label(c.content());
            text.setWrapText(true);
            if (c.state() == State.SENDING) text.getStyleClass().add("bubble-sending");
            HBox top = new HBox(8, author, meta);
            top.setAlignment(Pos.CENTER_LEFT);
            VBox box = new VBox(3, top, text);
            setGraphic(box);
            setPrefWidth(0);                                                   // wrap to the list width
        }
    }

    /** One attachment, with its Download button (fileButtons). */
    private final class FileCell extends ListCell<AttachmentItem> {
        @Override
        protected void updateItem(AttachmentItem f, boolean empty) {
            super.updateItem(f, empty);
            setText(null);
            if (empty || f == null) {
                setGraphic(null);
                return;
            }
            Label name = new Label(f.name());
            name.getStyleClass().add("item-title");
            name.setMinWidth(0);
            Label meta = new Label(AttachmentItem.humanSize(f.size()) + "  ·  @" + f.uploader() + "  ·  "
                    + TIME.format(Instant.ofEpochMilli(f.timestamp())));
            meta.getStyleClass().add("muted");
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox row = new HBox(10, new VBox(2, name, meta), gap);
            row.getChildren().addAll(fileButtons(f));
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
            setPrefWidth(0);
        }
    }

    /**
     * Buttons at the end of a file row: Download (UC-16), one download at a time;
     * Delete (UC-20) only for the uploader and the owner (the server still checks: 305).
     */
    protected List<javafx.scene.Node> fileButtons(AttachmentItem f) {
        Button download = new Button("Download");
        download.setMinWidth(Region.USE_PREF_SIZE);
        download.disableProperty().bind(downloading);
        download.setOnAction(e -> chooseSaveFile(f));
        if (!owner && !f.uploader().equals(app.username())) return List.of(download);
        Button delete = new Button("Delete");
        delete.getStyleClass().add("danger");
        delete.setMinWidth(Region.USE_PREF_SIZE);
        delete.setOnAction(e -> deleteFile(f, delete));
        return List.of(download, delete);
    }
}
