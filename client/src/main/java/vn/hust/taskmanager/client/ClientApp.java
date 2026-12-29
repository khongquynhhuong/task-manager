package vn.hust.taskmanager.client;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.stage.Stage;
import javafx.util.Duration;
import vn.hust.taskmanager.client.net.Connection;
import vn.hust.taskmanager.client.net.Heartbeat;
import vn.hust.taskmanager.client.ui.CallWindow;
import vn.hust.taskmanager.client.ui.ErrorMessages;
import vn.hust.taskmanager.client.ui.ErrorMessages.Failure;
import vn.hust.taskmanager.client.ui.LoginView;
import vn.hust.taskmanager.client.ui.ProjectListView;
import vn.hust.taskmanager.client.ui.ProjectView;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.WireLog;

/**
 * JavaFX entry point:  ./scripts/run-client.sh   (mvn -pl client javafx:run)
 * Run it twice (two terminals) to get two users on one PC, or once on each PC for the LAN demo.
 *
 * Owns the single Connection and switches screens (ui package).
 * Rule: network threads never touch JavaFX nodes; wrap UI updates in Platform.runLater(...).
 *
 * Layout: a status bar on top (info, "Reconnecting...") and the current screen in the center.
 * Events from the server are routed in handleEvent(); feature steps add their cases there
 * or in ProjectView.onEvent().
 */
public class ClientApp extends Application implements Heartbeat.Owner {

    /** A pending invitation received with EVT|INVITATION (UC-02 A1, UC-07). */
    public record Invitation(long id, long projectId, String projectName, String ownerUsername) {}

    private Stage stage;
    private final BorderPane root = new BorderPane();
    private final Label status = new Label();
    /** INFO hides by itself, ERROR stays until dismissed, CONNECTION stays until the state changes. */
    private enum StatusKind { INFO, ERROR, CONNECTION }
    private StatusKind statusKind = StatusKind.INFO;
    /** Clears an INFO notice from the status bar after a few seconds. */
    private final PauseTransition statusTimer = new PauseTransition(Duration.seconds(4));
    private final Button statusClose = new Button("\u00D7");   // "x": dismiss the status line
    private final Button retryButton = new Button("Retry");
    private final Label userLabel = new Label();
    private final Button logoutButton = new Button("Log out");
    private CallWindow call;                 // the call in progress, or null (one at a time)
    private int uploads = 0;                 // file uploads running (UC-15), JavaFX thread only

    private volatile Connection conn;
    /** "ip:port" of the server: --server ip:port (run-client.sh / .bat), default 127.0.0.1:5000. */
    private String serverAddress = "127.0.0.1:5000";
    private volatile String host;
    private volatile int port;
    private final Object connectLock = new Object();
    private final Heartbeat heartbeat = new Heartbeat(this);
    private volatile boolean sessionReplaced = false;

    // logged-in user; password kept in memory only, to log in again after a reconnect (UC-03 E1)
    private volatile String username;
    private volatile String password;
    private long userId;
    private String displayName;

    private final ObservableList<Invitation> invitations = FXCollections.observableArrayList();
    private ProjectListView projectListView; // current screen, or null
    private ProjectView projectView;         // current screen, or null

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        String fromArgs = getParameters().getNamed().get("server");          // --server=ip:port
        if (fromArgs != null && !fromArgs.isBlank()) serverAddress = fromArgs.trim();
        status.setPadding(new Insets(4, 8, 4, 8));
        retryButton.setVisible(false);
        retryButton.managedProperty().bind(retryButton.visibleProperty());
        retryButton.setOnAction(e -> {
            retryButton.setVisible(false);
            heartbeat.connectionLost(); // UC-03 E3: try the 10 attempts again
        });
        Label brand = new Label("Task Manager");
        brand.getStyleClass().add("brand");
        status.getStyleClass().add("status-text");
        status.setMinWidth(0);                  // long text ends with "..." instead of pushing the bar
        statusTimer.setOnFinished(e -> clearStatus());
        statusClose.getStyleClass().addAll("flat", "status-close");
        statusClose.setOnAction(e -> clearStatus());
        statusClose.visibleProperty().bind(status.textProperty().isNotEmpty());
        statusClose.managedProperty().bind(statusClose.visibleProperty());
        userLabel.getStyleClass().add("user-label");
        logoutButton.getStyleClass().add("flat");
        logoutButton.setOnAction(e -> logout());
        logoutButton.setVisible(false);
        logoutButton.managedProperty().bind(logoutButton.visibleProperty());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox top = new HBox(12, brand, status, statusClose, retryButton, spacer, userLabel, logoutButton);
        top.getStyleClass().add("top-bar");
        root.setTop(top);
        root.getStyleClass().add("app-root");
        // the user's next action (any button) dismisses an old error; runs before the button's own handler
        root.addEventFilter(ActionEvent.ACTION, e -> {
            if (statusKind == StatusKind.ERROR && e.getTarget() != statusClose) clearStatus();
        });

        // narrow window: hide the "Name @user" label so the Log out button always stays visible
        userLabel.visibleProperty().bind(root.widthProperty().greaterThan(640));
        userLabel.managedProperty().bind(userLabel.visibleProperty());

        Scene scene = new Scene(root, 980, 680);
        applyStyle(scene);
        stage.setScene(scene);
        stage.setMinWidth(480);                 // smaller than this nothing useful fits
        stage.setMinHeight(380);
        stage.setOnCloseRequest(e -> {
            if (call != null) call.hangUp();     // UC-19 A1: server also cleans up when the socket closes
            heartbeat.stop();
            if (conn != null) conn.close();
            Platform.exit();
        });
        showLogin(null);
        stage.show();
        keepConnectedBeforeLogin();
    }

    /**
     * Connects as soon as the window opens (so accept() / connect() is logged once per client),
     * then PING every 15 s while nobody is logged in (UC-03: allowed in any state). Without it the
     * server would close the idle connection after 45 s and Log in would open a second one.
     * After login the Heartbeat takes over. If the server is not running yet, the next tick tries again.
     */
    private void keepConnectedBeforeLogin() {
        String[] hp = serverAddress.split(":");
        int serverPort;
        try {
            serverPort = Integer.parseInt(hp[1]);
        } catch (RuntimeException e) {
            return;                                     // bad address: LoginView shows the message
        }
        Runnable tick = () -> {
            if (username != null) return;
            ensureConnected(hp[0], serverPort).thenRun(() -> {
                Connection c = conn;
                if (username == null && c != null) c.send(Command.PING);
            });
        };
        tick.run();
        Timeline timer = new Timeline(new KeyFrame(Duration.millis(Protocol.PING_INTERVAL_MS), e -> tick.run()));
        timer.setCycleCount(Animation.INDEFINITE);
        timer.play();
    }

    public static void main(String[] args) {
        launch(args);
    }

    // ---------------------------------------------------------------- screens

    /** The shared stylesheet (app.css) for the main window and the call window. */
    public void applyStyle(Scene scene) {
        var css = ClientApp.class.getResource("app.css");
        if (css != null) scene.getStylesheets().add(css.toExternalForm());
    }

    public void showLogin(String info) {
        showLogin(info, false);
    }

    /** success: the info text is good news (green), e.g. after a normal log out; otherwise red. */
    private void showLogin(String info, boolean success) {
        leaveProjectList();
        userLabel.setText("");
        logoutButton.setVisible(false);
        projectView = null;
        stage.setTitle("Task Manager - Log in");
        // StackPane keeps the login card in the middle; the padding keeps it off the window edge
        javafx.scene.layout.StackPane center = new javafx.scene.layout.StackPane(
                new LoginView(this, serverAddress, info, success));
        center.setPadding(new Insets(16));
        setScreen(center);
        clearStatus();
    }

    public void showProjects() {
        leaveProjectList();
        projectView = null;
        projectListView = new ProjectListView(this);
        stage.setTitle("Task Manager - " + displayName + " (" + username + ")");
        userLabel.setText(displayName + "  @" + username);
        logoutButton.setVisible(true);
        setScreen(projectListView);
        projectListView.reload();
    }

    public void openProject(long projectId, String name, String role) {
        leaveProjectList();
        projectView = new ProjectView(this, projectId, name, role);
        stage.setTitle("Task Manager - " + name);
        setScreen(projectView);
        projectView.reload();
    }

    private void leaveProjectList() {
        if (projectListView != null) projectListView.dispose();
        projectListView = null;
    }

    /**
     * Shows a screen in the center, inside a ScrollPane: when the window is made smaller than the
     * screen's minimum size, a scroll bar appears instead of cutting the content off.
     * fitToWidth/fitToHeight: while there is room, the screen simply fills the window.
     */
    private void setScreen(javafx.scene.Parent screen) {
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(screen);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.getStyleClass().add("screen-scroll");
        root.setCenter(scroll);
        if (statusKind != StatusKind.CONNECTION) clearStatus();   // a new screen starts clean
    }

    /** Info notice (events, "Reconnected"): hides after 4 s or on a new screen. UI thread only. */
    public void showInfo(String text) {
        setStatus(text, StatusKind.INFO);
    }

    /** A failed action: stays until the user clicks x, does the next action or changes screen. UI thread only. */
    public void showError(String text) {
        setStatus(text, StatusKind.ERROR);
    }

    /** Connection state ("Reconnecting..."): stays until the next connection state replaces it. */
    private void showConnectionStatus(String text) {
        setStatus(text, StatusKind.CONNECTION);
    }

    private void clearStatus() {
        setStatus("", StatusKind.INFO);
    }

    private void setStatus(String text, StatusKind kind) {
        statusTimer.stop();
        statusKind = kind;
        status.setText(text == null ? "" : text);
        status.getStyleClass().remove("status-error");
        if (kind == StatusKind.ERROR) status.getStyleClass().add("status-error");
        if (kind == StatusKind.INFO && !status.getText().isEmpty()) statusTimer.playFromStart();
    }

    // ---------------------------------------------------------------- connection

    public Connection connection() {
        return conn;
    }

    /** Server IP / name typed at login; the UDP relay is on the same machine (UC-18 step 5). */
    public String serverHost() {
        return host;
    }

    /**
     * Opens a new connection if there is none (or the address changed). connect() blocks up to
     * 10 s, so it runs on a background thread, never on the JavaFX thread. connectLock: when the
     * window has just opened and the user already presses Log in, both share one connection.
     */
    public CompletableFuture<Void> ensureConnected(String host, int port) {
        if (connectedTo(host, port)) return CompletableFuture.completedFuture(null);
        return CompletableFuture.runAsync(() -> {
            synchronized (connectLock) {
                if (connectedTo(host, port)) return;    // the other caller has just connected
                try {
                    if (conn != null) conn.close();
                    conn = openConnection(host, port);
                    this.host = host;
                    this.port = port;
                } catch (Exception e) {
                    throw new java.util.concurrent.CompletionException(e);
                }
            }
        });
    }

    private boolean connectedTo(String host, int port) {
        Connection c = conn;
        return c != null && c.isConnected() && host.equals(this.host) && port == this.port;
    }

    private Connection openConnection(String host, int port) throws java.io.IOException {
        Connection c = new Connection();
        c.onEvent(evt -> {
            // Decide on the READER thread, before the disconnect that follows SESSION_REPLACED
            if ("SESSION_REPLACED".equals(evt.head())) {
                sessionReplaced = true;
                heartbeat.stop();
            }
            Platform.runLater(() -> handleEvent(evt));
        });
        c.onDisconnect(reason -> {
            if (c != conn) return;                         // an old connection we already replaced
            if (username != null && !sessionReplaced) {
                heartbeat.connectionLost();                // logged in: reconnect (UC-03 E1)
            }
            // Not logged in (Register / Log in screen): nothing to show. The next
            // tick of keepConnectedBeforeLogin() or the next Log in opens a new connection.
        });
        c.connect(host, port);
        return c;
    }

    /**
     * Sends one request from a screen. The node (button) is disabled until the response
     * arrives (14.0 Client); onOk / onFail run on the JavaFX thread.
     * 203 (session lost) always goes back to the login screen (UC-04 E1).
     */
    public void call(Command command, Node busy, Consumer<Message> onOk, Consumer<Failure> onFail, String... fields) {
        if (busy != null) busy.setDisable(true);
        Connection c = conn;
        CompletableFuture<Message> future = c == null
                ? CompletableFuture.failedFuture(new java.io.IOException("not connected"))
                : c.send(command, fields);
        future.whenComplete((res, err) -> Platform.runLater(() -> {
            if (busy != null) busy.setDisable(false);
            if (err != null) {
                onFail.accept(ErrorMessages.fromThrowable(err));
            } else if (res.isError()) {
                int code = parseCode(res);
                if (code == ErrorCode.NOT_AUTHENTICATED.code() && username != null) {
                    logoutLocally();
                    showLogin("Your session ended, please log in again");
                    return;
                }
                onFail.accept(new Failure(code, ErrorMessages.text(code)));
            } else {
                onOk.accept(res);
            }
        }));
    }

    private static int parseCode(Message res) {
        try {
            return Integer.parseInt(res.field(0));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- login state

    /** Called by LoginView after LOGIN OK. */
    public void onLoggedIn(String username, String password, long userId, String displayName) {
        this.username = username;
        this.password = password;
        this.userId = userId;
        this.displayName = displayName;
        this.sessionReplaced = false;
        conn.setUser(username); // our log lines show the username too
        heartbeat.start();      // UC-02 step 5: PING every 15 s
        clearStatus();          // clear any old status text from before the login
        showProjects();
    }

    /**
     * UC-19: confirm if a call is running, send LOGOUT, then log out locally whatever the
     * answer is (E3: no response / connection lost -> the server cleans up when it notices).
     */
    private void logout() {
        if (call != null || uploads > 0) {
            // UC-19 client check: "if a call or an upload is running, ask first"
            String question = call != null && uploads > 0 ? "End the call, cancel the upload and log out?"
                    : call != null ? "End the call and log out?" : "Cancel the upload and log out?";
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, question,
                    ButtonType.OK, ButtonType.CANCEL);
            confirm.setHeaderText(null);
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
        }
        heartbeat.stop(); // step 4: stop PING now, the user is leaving
        Consumer<Object> done = x -> {
            logoutLocally();
            showLogin("You have logged out", true);
        };
        call(Command.LOGOUT, logoutButton, done::accept, done::accept);
    }

    /** Forget the user (credentials cleared from memory, UC-19 step 4). */
    private void logoutLocally() {
        if (call != null) call.finish("Logged out");
        heartbeat.stop();
        username = null;
        password = null;
        invitations.clear();
        if (conn != null) conn.setUser(null);
    }

    public String username() {
        return username;
    }

    public long userId() {
        return userId;
    }

    public ObservableList<Invitation> invitations() {
        return invitations;
    }

    // ---------------------------------------------------------------- calls (UC-18)

    /** Call button in the Members tab. One call at a time (the server also answers 506). */
    public void startCall(long projectId, String callee) {
        if (call != null) {
            showError("End your current call first");
            return;
        }
        call = CallWindow.outgoing(this, projectId, callee);
    }

    /** TaskDetailView: an upload began / ended (for the log out question). JavaFX thread only. */
    public void uploadStarted() {
        uploads++;
    }

    public void uploadFinished() {
        uploads = Math.max(0, uploads - 1);
    }

    public boolean inCall() {
        return call != null;
    }

    /** Called by CallWindow when its call is over. */
    public void callFinished(CallWindow w) {
        if (call == w) call = null;
    }

    // ---------------------------------------------------------------- Heartbeat.Owner (timer thread)

    @Override
    public void reconnect() throws Exception {
        Connection old = conn;
        if (old != null) old.close(); // after a PING timeout the old socket may still be open (server frozen)
        Connection fresh = openConnection(host, port);
        Message res;
        try {
            res = fresh.send(Command.LOGIN, username, Base64Url.encodeText(password)).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            fresh.close();
            throw e;
        }
        if (!res.isOk()) {
            fresh.close();
            throw new ProtocolException(ErrorCode.INVALID_CREDENTIALS, "log in again failed: " + res.field(0));
        }
        fresh.setUser(username);
        conn = fresh;
    }

    @Override
    public void onConnectionLost() {
        WireLog.socket("connection lost -> reconnecting every 3 s, max 10 times");
        Platform.runLater(() -> {
            showConnectionStatus("Reconnecting...");
            if (call != null) call.finish("Connection to the server lost"); // server ends it too (E10)
        });
    }

    @Override
    public void onReconnected() {
        Platform.runLater(() -> {
            showInfo("Reconnected");
            if (projectView != null) projectView.reload();         // reload the current screen
            else if (projectListView != null) projectListView.reload();
        });
    }

    @Override
    public void onReconnectFailed() {
        Platform.runLater(() -> {
            showConnectionStatus("Cannot reach the server");
            retryButton.setVisible(true);
        });
    }

    // ---------------------------------------------------------------- events (JavaFX thread)

    private void handleEvent(Message evt) {
        try {
            switch (evt.head()) {
                case "INVITATION" -> {             // UC-02 A1, UC-07: personal event
                    long id = Long.parseLong(evt.field(0));
                    if (invitations.stream().noneMatch(i -> i.id() == id)) { // may come again after a reconnect
                        invitations.add(new Invitation(id, Long.parseLong(evt.field(1)),
                                Base64Url.decodeText(evt.field(2)), evt.field(3)));
                        // UC-07 step 5: the invitations panel is on the project list; inside a project
                        // show a notice (the "< My projects" button also counts them)
                        if (projectView != null) {
                            showInfo(evt.field(3) + " invited you to a project - see My projects");
                        }
                    }
                }
                case "INVITATION_DECLINED" ->      // UC-08 A1: only the owner gets it
                        showInfo(evt.field(2) + " declined your invitation");
                case "SESSION_REPLACED" -> {       // UC-02 A2
                    logoutLocally();
                    showLogin("You signed in on another device");
                }
                case "CALL_INCOMING" -> {          // UC-18 step 2: personal event
                    long id = Long.parseLong(evt.field(0));
                    if (call == null) call = CallWindow.incoming(this, id, evt.field(2));
                }
                case "CALL_ACCEPTED", "CALL_REJECTED", "CALL_ENDED", "CALL_MEDIA_STATE" -> {
                    if (call != null) call.onEvent(evt);
                }
                case "MEMBER_JOINED" -> {          // UC-08 step 4
                    showInfo(evt.field(1) + " joined a project");
                    if (projectView != null) projectView.onEvent(evt);
                    else if (projectListView != null) projectListView.reload(); // member count changed
                }
                default -> {                       // TASK_*, COMMENT_ADDED, CHAT_MESSAGE, CALL_* ... (later steps)
                    if (projectView != null) projectView.onEvent(evt);
                }
            }
        } catch (RuntimeException | ProtocolException e) {
            WireLog.socket("bad event ignored: " + e.getMessage()); // client validates what it receives
        }
    }
}
