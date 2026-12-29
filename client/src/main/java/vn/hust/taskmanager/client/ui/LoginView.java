package vn.hust.taskmanager.client.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * UC-01 Register and UC-02 Log in. The server address "ip:port" comes from --server
 * (scripts/run-client.sh --server 192.168.1.10:5000); it is not shown on the screen.
 * Client checks use the same Validators as the server; the button is disabled while waiting.
 */
public class LoginView extends VBox {
    private final ClientApp app;
    private final String server;          // "ip:port", from --server (not shown: users do not need it)
    private final TextField username = new TextField();
    private final PasswordField password = new PasswordField();
    private final PasswordField confirm = new PasswordField();
    private final TextField displayName = new TextField();
    private final Label title = new Label();
    private final Label error = new Label();
    private final Label strengthHint = new Label();
    private final Button submit = new Button();
    private final Hyperlink switchMode = new Hyperlink();
    private final GridPane form = new GridPane();
    private boolean registerMode = false;

    public LoginView(ClientApp app, String serverAddress, String info, boolean success) {
        this.app = app;
        this.server = serverAddress;
        title.getStyleClass().add("title");
        error.getStyleClass().add(success ? "success-text" : "error-text");
        error.setWrapText(true);
        if (info != null) error.setText(info);
        form.setHgap(10);
        form.setVgap(10);
        javafx.scene.layout.ColumnConstraints labels = new javafx.scene.layout.ColumnConstraints(120);
        javafx.scene.layout.ColumnConstraints inputs = new javafx.scene.layout.ColumnConstraints();
        inputs.setHgrow(javafx.scene.layout.Priority.ALWAYS);
        form.getColumnConstraints().addAll(labels, inputs);
        submit.setDefaultButton(true);
        submit.getStyleClass().add("primary");
        submit.setMaxWidth(Double.MAX_VALUE);
        submit.setOnAction(e -> submit());
        switchMode.setOnAction(e -> setMode(!registerMode));
        // UC-01 field table, password "Strength hint": client only, never blocks Register
        password.textProperty().addListener((obs, old, pw) -> showStrength(pw));

        setSpacing(14);
        setPadding(new Insets(28));
        setAlignment(Pos.TOP_CENTER);
        setMaxWidth(420);
        setMaxHeight(USE_PREF_SIZE);
        getStyleClass().add("card");
        Label subtitle = new Label("Online Task Management");
        subtitle.getStyleClass().add("muted");
        getChildren().addAll(title, subtitle, form, submit, error, switchMode);
        setMode(false);
    }

    private void setMode(boolean register) {
        registerMode = register;
        title.setText(register ? "Create an account" : "Log in");
        submit.setText(register ? "Register" : "Log in");
        switchMode.setText(register ? "Already have an account? Log in" : "No account yet? Register");
        form.getChildren().clear();
        int row = 0;
        form.addRow(row++, new Label("Username"), username);
        form.addRow(row++, new Label("Password"), password);
        if (register) {
            form.add(strengthHint, 1, row++);
            showStrength(password.getText());
            form.addRow(row++, new Label("Confirm password"), confirm);
            form.addRow(row, new Label("Display name"), displayName);
        }
    }

    /** Updates the hint under the password field; only the 8-64 length is a real rule (server 102). */
    private void showStrength(String pw) {
        strengthHint.getStyleClass().removeAll("muted", "error-text", "warn-text", "success-text");
        if (pw.isEmpty()) {
            strengthHint.setText("8-64 characters");
            strengthHint.getStyleClass().add("muted");
            return;
        }
        Strength s = strength(pw);
        strengthHint.setText(s.text);
        strengthHint.getStyleClass().add(s.style);
    }

    enum Strength {
        TOO_SHORT("Too short: at least 8 characters", "error-text"),
        TOO_LONG("Too long: at most 64 characters", "error-text"),
        WEAK("Weak: mix upper/lower case, digits and symbols", "error-text"),
        MEDIUM("Medium: 12+ characters with 3 kinds is stronger", "warn-text"),
        STRONG("Strong", "success-text");

        final String text;
        final String style;

        Strength(String text, String style) {
            this.text = text;
            this.style = style;
        }
    }

    /** Counts character kinds (lower, upper, digit, other) and looks at the length. */
    static Strength strength(String pw) {
        int len = pw.codePointCount(0, pw.length());
        if (len < 8) return Strength.TOO_SHORT;
        if (len > 64) return Strength.TOO_LONG;
        boolean lower = false, upper = false, digit = false, other = false;
        for (int cp : pw.codePoints().toArray()) {
            if (Character.isLowerCase(cp)) lower = true;
            else if (Character.isUpperCase(cp)) upper = true;
            else if (Character.isDigit(cp)) digit = true;
            else other = true;
        }
        int kinds = (lower ? 1 : 0) + (upper ? 1 : 0) + (digit ? 1 : 0) + (other ? 1 : 0);
        if (kinds >= 3 && len >= 12) return Strength.STRONG;
        if (kinds >= 2) return Strength.MEDIUM;
        return Strength.WEAK;
    }

    private void submit() {
        error.setText("");
        error.getStyleClass().setAll("label", "error-text");   // red again after a green success message
        // UC-01 A1 / UC-02: the client lower-cases the username before checking and sending
        String user = username.getText().trim().toLowerCase();
        username.setText(user);
        String pw = password.getText();
        String host;
        int port;
        try {
            String[] hp = server.trim().split(":");
            if (hp.length != 2 || hp[0].isBlank()) throw new IllegalArgumentException();
            host = hp[0];
            port = Integer.parseInt(hp[1]);
            if (port < 1 || port > 65535) throw new IllegalArgumentException();
        } catch (RuntimeException e) {
            error.setText("Bad server address \"" + server + "\": start the client with --server 127.0.0.1:5000");
            return;
        }
        String name;
        try {
            Validators.username(user);
            if (registerMode) {
                Validators.password(pw);                   // 8-64
                if (!pw.equals(confirm.getText())) {       // client only (UC-01 field table)
                    error.setText("Passwords do not match");
                    return;
                }
                name = Validators.shortText(displayName.getText(), 1, 50);
            } else {
                Validators.password(pw, 1, 64);            // UC-02: not empty, length not re-checked
                name = null;
            }
        } catch (ProtocolException e) {
            error.setText(e.getMessage());                 // inline error, nothing sent
            return;
        }

        send(host, port, user, pw, name, true);
    }

    /**
     * Connects if needed (a new connection when the server closed the idle one, UC-03 E2), then
     * sends REGISTER or LOGIN. mayRetry: if the server closed the connection just as the request
     * left, it never read it; open a new connection and send it once more.
     */
    private void send(String host, int port, String user, String pw, String name, boolean mayRetry) {
        submit.setDisable(true);
        app.ensureConnected(host, port).whenComplete((ok, err) -> javafx.application.Platform.runLater(() -> {
            submit.setDisable(false);
            if (err != null) {
                error.setText("Cannot connect to " + host + ":" + port + " (" + rootMessage(err) + ")");
                return;
            }
            Runnable retry = mayRetry ? () -> send(host, port, user, pw, name, false) : null;
            if (registerMode) register(user, pw, name, retry);
            else login(user, pw, retry);
        }));
    }

    /** True when the request failed because the connection is closed and one retry is allowed. */
    private boolean retryOnClosed(ErrorMessages.Failure fail, Runnable retry) {
        if (retry == null || fail.code() != 0) return false;
        var c = app.connection();
        if (c != null && c.isConnected()) return false;     // a real failure (e.g. timeout): show it
        retry.run();
        return true;
    }

    private void register(String user, String pw, String name, Runnable retry) {
        app.call(Command.REGISTER, submit, res -> {
            setMode(false);                                 // UC-01 step 4: open Log in, username filled
            password.clear();
            confirm.clear();
            error.getStyleClass().setAll("label", "success-text"); // not an error: green
            error.setText("Registration successful, please log in");
        }, fail -> {
            if (!retryOnClosed(fail, retry)) error.setText(fail.text());
        }, user, Base64Url.encodeText(pw), Base64Url.encodeText(name));
    }

    private void login(String user, String pw, Runnable retry) {
        app.call(Command.LOGIN, submit, res -> {
            try {
                ResponseReader.fieldCount(res, 2);          // OK|userId|b64 displayName
                long id = ResponseReader.number(res.field(0));
                String display = Base64Url.decodeText(res.field(1));
                app.onLoggedIn(user, pw, id, display);
            } catch (ResponseReader.UnexpectedResponseException | ProtocolException e) {
                error.setText(e.getMessage());
            }
        }, fail -> {
            if (retryOnClosed(fail, retry)) return;
            error.setText(fail.text());
            if (fail.code() == 202) password.clear();       // UC-02 E1: password field cleared
        }, user, Base64Url.encodeText(pw));
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage();
    }
}
