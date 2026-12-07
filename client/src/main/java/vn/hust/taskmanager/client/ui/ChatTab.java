package vn.hust.taskmanager.client.ui;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * Chat tab: UC-17 (STEP 16). History is paged by messageId (newest first from the server,
 * shown oldest at the top); live messages arrive as EVT|CHAT_MESSAGE.
 * Sent messages are kept in a TreeMap by messageId, so duplicates (A4) are dropped and all
 * clients show the same order (E5). Own messages waiting for their RES are listed below them.
 */
public class ChatTab extends VBox {
    private static final int PAGE = 50;
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault());

    enum State { SENT, SENDING, FAILED }

    /** One line in the chat. messageId = 0 while it is still ours and unsent. */
    record ChatLine(long messageId, String sender, String content, long timestamp, State state) {}

    private final ClientApp app;
    private final long projectId;
    private final TreeMap<Long, ChatLine> sent = new TreeMap<>(); // by messageId (server order)
    private final List<ChatLine> pending = new ArrayList<>();     // our SENDING / FAILED lines
    private final ListView<ChatLine> list = new ListView<>();
    private final Button older = new Button("Load older messages");
    private final Label status = new Label();
    private final TextArea input = new TextArea();
    private final Label counter = new Label("0/2000");
    private final Button send = new Button("Send");

    public ChatTab(ClientApp app, long projectId) {
        this.app = app;
        this.projectId = projectId;
        setSpacing(10);
        setPadding(new Insets(16));

        list.setPlaceholder(new Label("No messages yet - say hello"));
        list.getStyleClass().add("chat-list");
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(ChatLine m, boolean empty) {
                super.updateItem(m, empty);
                setText(null);
                if (empty || m == null) {
                    setGraphic(null);
                    return;
                }
                boolean mine = m.sender().equals(app.username());
                String time = m.state() == State.SENT ? TIME.format(Instant.ofEpochMilli(m.timestamp())) : "";
                String meta = switch (m.state()) {
                    case SENT -> (mine ? "" : m.sender() + "  ·  ") + time;
                    case SENDING -> "sending...";                          // main flow step 1: greyed
                    case FAILED -> "not sent - click to retry";            // E4 / E6
                };
                Label bubble = new Label(m.content());
                bubble.setWrapText(true);
                bubble.maxWidthProperty().bind(list.widthProperty().multiply(0.65));
                bubble.getStyleClass().addAll("bubble", mine ? "bubble-me" : "bubble-other");
                if (m.state() == State.SENDING) bubble.getStyleClass().add("bubble-sending");
                if (m.state() == State.FAILED) bubble.getStyleClass().setAll("label", "bubble", "bubble-failed");
                Label info = new Label(meta);
                info.getStyleClass().add("bubble-meta");
                VBox box = new VBox(2, bubble, info);
                box.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
                box.setFillWidth(false);
                HBox row = new HBox(box);
                row.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT); // own messages on the right
                row.setMaxWidth(Double.MAX_VALUE);
                setGraphic(row);
                setPrefWidth(0);
            }
        });
        list.setOnMouseClicked(e -> {                                   // E4 / E6: click to retry
            ChatLine m = list.getSelectionModel().getSelectedItem();
            if (m != null && m.state() == State.FAILED) {
                pending.remove(m);
                deliver(m.content());
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        list.setMinHeight(80); // the page scrolls before the message list disappears

        older.setOnAction(e -> loadOlder());
        older.setVisible(false);
        older.managedProperty().bind(older.visibleProperty());

        input.setPrefRowCount(2);
        input.setWrapText(true);
        input.setPromptText("Message (Ctrl/Cmd+Enter to send)");
        send.setDisable(true);                                          // E1: disabled when empty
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
        send.getStyleClass().add("primary");
        send.setMaxWidth(Double.MAX_VALUE);
        send.setMinWidth(Region.USE_PREF_SIZE);    // never shrink to "..." in a narrow window
        counter.setMinWidth(Region.USE_PREF_SIZE);
        counter.getStyleClass().add("muted");
        status.getStyleClass().add("muted");
        HBox.setHgrow(input, Priority.ALWAYS);

        getChildren().addAll(new HBox(8, older, status), list, new HBox(8, input, new VBox(4, send, counter)));
    }

    // ---------------------------------------------------------------- history

    /** Opening the chat (and after a reconnect): newest page, beforeMessageId = 0. */
    public void reload() {
        status.setText("Loading...");
        app.call(Command.GET_CHAT_HISTORY, null, res -> showPage(res, true), this::onHistoryFail,
                Long.toString(projectId), "0", Integer.toString(PAGE));
    }

    /** A1: the page before the oldest message shown. */
    private void loadOlder() {
        if (sent.isEmpty()) return;
        status.setText("Loading...");
        app.call(Command.GET_CHAT_HISTORY, older, res -> showPage(res, false), this::onHistoryFail,
                Long.toString(projectId), Long.toString(sent.firstKey()), Integer.toString(PAGE));
    }

    private void showPage(Message res, boolean newest) {
        try {
            List<List<String>> rows = ResponseReader.items(res, 4); // messageId,sender,b64 content,timestamp
            double scrollBack = list.getItems().size();
            for (List<String> f : rows) {
                long id = ResponseReader.number(f.get(0));
                sent.putIfAbsent(id, new ChatLine(id, f.get(1), Base64Url.decodeText(f.get(2)),
                        ResponseReader.number(f.get(3)), State.SENT)); // A4: same id kept once
            }
            older.setVisible(rows.size() == PAGE);                  // fewer than 50 -> no more history
            status.setText(rows.size() < PAGE && !newest ? "No older messages" : "");
            refresh();
            if (newest) list.scrollTo(list.getItems().size() - 1);
            else list.scrollTo((int) Math.max(0, list.getItems().size() - scrollBack - 1));
        } catch (ResponseReader.UnexpectedResponseException | ProtocolException e) {
            status.setText("Unexpected server response");
        }
    }

    private void onHistoryFail(ErrorMessages.Failure fail) {
        if (fail.code() == 402 || fail.code() == 301) {             // E3: back to the project list
            app.showProjects();
            app.showError(fail.text());
            return;
        }
        status.setText(fail.text());
    }

    // ---------------------------------------------------------------- send

    private void sendInput() {
        String text;
        try {
            // same rule as the server: long text 1-2000 after trim, only LF / tab allowed
            text = Validators.longText(input.getText().replace("\r\n", "\n"), 1, 2000);
        } catch (ProtocolException e) {
            status.setText(e.error().code() == 101 ? "" : "Message is too long or has invalid characters");
            return;
        }
        input.clear();
        deliver(text);
    }

    /** Shows the line greyed ("sending"), sends SEND_CHAT, then marks it sent or failed. */
    private void deliver(String text) {
        ChatLine line = new ChatLine(0, app.username(), text, 0, State.SENDING);
        pending.add(line);
        refresh();
        list.scrollTo(list.getItems().size() - 1);
        app.call(Command.SEND_CHAT, null, res -> {
            pending.remove(line);
            try {
                ResponseReader.fieldCount(res, 2);                     // OK|messageId|timestamp
                long id = ResponseReader.number(res.field(0));
                sent.put(id, new ChatLine(id, line.sender(), text, ResponseReader.number(res.field(1)), State.SENT));
            } catch (ResponseReader.UnexpectedResponseException e) {
                pending.add(failed(line));
            }
            refresh();
        }, fail -> {
            pending.remove(line);
            if (fail.code() == 402 || fail.code() == 301) {         // E3
                app.showProjects();
                app.showError(fail.text());
                return;
            }
            if (fail.code() == 102) status.setText("Message is too long"); // E2
            pending.add(failed(line));                               // E4 timeout / lost, E6 900
            refresh();
        }, Long.toString(projectId), Base64Url.encodeText(text));
    }

    private static ChatLine failed(ChatLine l) {
        return new ChatLine(0, l.sender(), l.content(), 0, State.FAILED);
    }

    // ---------------------------------------------------------------- events

    /**
     * EVT|CHAT_MESSAGE|projectId|messageId|senderUsername|b64 content|timestamp.
     * Returns true if a new message was added (ProjectView then shows the unread badge).
     */
    public boolean onChatMessage(Message evt) {
        try {
            if (Long.parseLong(evt.field(0)) != projectId) return false;
            long id = Long.parseLong(evt.field(1));
            if (sent.containsKey(id)) return false;                  // A4 duplicate
            sent.put(id, new ChatLine(id, evt.field(2), Base64Url.decodeText(evt.field(3)),
                    Long.parseLong(evt.field(4)), State.SENT));
            refresh();
            list.scrollTo(list.getItems().size() - 1);
            return true;
        } catch (RuntimeException | ProtocolException e) {
            status.setText("Unexpected event from the server");
            return false;
        }
    }

    private void refresh() {
        List<ChatLine> all = new ArrayList<>(sent.values()); // ascending messageId = oldest at the top
        all.addAll(pending);
        list.getItems().setAll(all);
    }
}
