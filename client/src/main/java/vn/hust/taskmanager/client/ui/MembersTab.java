package vn.hust.taskmanager.client.ui;

import java.util.ArrayList;
import java.util.List;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/** Members tab: UC-06 View members (+ MEMBER_JOINED) and UC-07 Invite (owner only). STEP 10. */
public class MembersTab extends VBox {

    /** One member; also used later to pick an assignee (UC-10) and to call someone (UC-18). */
    public record MemberItem(String username, String displayName, String role, boolean online) {}

    private final ClientApp app;
    private final long projectId;
    private final ListView<MemberItem> list = new ListView<>();
    private final Label status = new Label();
    private final Button retry = new Button("Retry");
    private final TextField inviteName = new TextField();
    private final Button invite = new Button("Invite");
    private final Label inviteResult = new Label();

    public MembersTab(ClientApp app, long projectId, String role) {
        this.app = app;
        this.projectId = projectId;
        setSpacing(10);
        setPadding(new Insets(16));

        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(MemberItem m, boolean empty) {
                super.updateItem(m, empty);
                setText(null);
                if (empty || m == null) {
                    setGraphic(null);
                    return;
                }
                Label dot = new Label("●");
                dot.getStyleClass().add(m.online() ? "dot-online" : "dot-offline");
                Label name = new Label(m.displayName());
                name.getStyleClass().add("item-title");
                Label user = new Label("@" + m.username());
                user.getStyleClass().add("muted");
                HBox row = new HBox(8, dot, name, user);
                if (m.role().equals("OWNER")) {
                    Label owner = new Label("Owner");
                    owner.getStyleClass().addAll("badge", "owner");
                    row.getChildren().add(owner);
                }
                Region gap = new Region();
                HBox.setHgrow(gap, Priority.ALWAYS);
                // UC-18: Call disabled for offline members and for yourself (field table)
                Button call = new Button("Call");
                call.getStyleClass().addAll("success", "small");
                call.setDisable(!m.online() || m.username().equals(app.username()));
                call.setOnAction(e -> app.startCall(projectId, m.username()));
                row.getChildren().addAll(gap, call);
                row.setAlignment(Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        list.setMinHeight(80);
        retry.setVisible(false);
        retry.managedProperty().bind(retry.visibleProperty()); // hidden = takes no space
        retry.setOnAction(e -> reload());
        Label header = new Label("Members");
        header.getStyleClass().add("section-title");
        Label on = new Label("●");
        on.getStyleClass().add("dot-online");
        Label off = new Label("●");
        off.getStyleClass().add("dot-offline");
        Label note = new Label("(refreshed when the list is opened)");
        note.getStyleClass().add("muted");
        HBox hint = new HBox(6, on, new Label("online"), off, new Label("offline"), note);
        hint.setAlignment(Pos.CENTER_LEFT);
        status.getStyleClass().add("muted");
        getChildren().addAll(header, hint, list, new HBox(8, retry, status));

        // UC-07: "Invite" hidden for non-owners (the server still checks: 302)
        if ("OWNER".equals(role)) {
            inviteName.setPromptText("username");
            invite.getStyleClass().add("primary");
            invite.setOnAction(e -> invite());
            inviteName.setOnAction(e -> invite());
            // result on its own line: on a narrow window it wraps instead of being cut off
            HBox.setHgrow(inviteName, Priority.ALWAYS);
            inviteName.setMaxWidth(260);
            HBox row = new HBox(8, new Label("Invite member"), inviteName, invite);
            row.setAlignment(Pos.CENTER_LEFT);
            inviteResult.setWrapText(true);
            getChildren().addAll(row, inviteResult);
        }
    }

    // ---------------------------------------------------------------- UC-06

    public void reload() {
        status.setText("Loading...");
        retry.setVisible(false);
        app.call(Command.GET_MEMBERS, null, this::showMembers, fail -> {
            if (fail.code() == 402 || fail.code() == 301) {   // E1, E2: back to the project list
                app.showProjects();
                app.showInfo(fail.text());
                return;
            }
            status.setText(fail.text());
            retry.setVisible(true);                           // E3
        }, Long.toString(projectId));
    }

    private void showMembers(Message res) {
        try {
            List<MemberItem> items = new ArrayList<>();
            for (List<String> f : ResponseReader.items(res, 4)) { // username,b64 displayName,role,online
                items.add(new MemberItem(f.get(0), Base64Url.decodeText(f.get(1)),
                        ResponseReader.oneOf(f.get(2), "OWNER", "MEMBER"),
                        ResponseReader.oneOf(f.get(3), "1", "0").equals("1")));
            }
            list.getItems().setAll(items);
            status.setText(items.size() + " member(s)");
        } catch (ResponseReader.UnexpectedResponseException | ProtocolException e) {
            status.setText("Unexpected server response");
            retry.setVisible(true);
        }
    }

    /** UC-06 A1: EVT|MEMBER_JOINED|projectId|username|b64 displayName adds them without a request. */
    public void onMemberJoined(Message evt) {
        try {
            if (Long.parseLong(evt.field(0)) != projectId) return;
            String user = evt.field(1);
            if (list.getItems().stream().anyMatch(m -> m.username().equals(user))) return;
            list.getItems().add(new MemberItem(user, Base64Url.decodeText(evt.field(2)), "MEMBER", true));
            status.setText(list.getItems().size() + " member(s)");
        } catch (RuntimeException | ProtocolException e) {
            status.setText("Unexpected event from the server");
        }
    }

    public List<MemberItem> members() {
        return List.copyOf(list.getItems());
    }

    // ---------------------------------------------------------------- UC-07

    private void invite() {
        inviteResult.getStyleClass().setAll("label", "error-text");
        String user = inviteName.getText().trim().toLowerCase(); // lower-cased
        inviteName.setText(user);
        try {
            Validators.username(user);
        } catch (ProtocolException e) {
            inviteResult.setText(e.getMessage());
            return;
        }
        if (user.equals(app.username())) {
            inviteResult.setText("You cannot invite yourself");    // checked here too, server answers 503
            return;
        }
        app.call(Command.INVITE_MEMBER, invite, res -> {
            inviteResult.getStyleClass().setAll("label", "success-text");
            inviteResult.setText("Invitation sent to " + user);
            inviteName.clear();
        }, fail -> inviteResult.setText(switch (fail.code()) {
            case 402 -> "Project no longer exists";                  // E1
            case 301, 302 -> "You can no longer manage this project"; // E2
            case 503 -> "You cannot invite yourself";                // E3
            case 401 -> "No user with that username";                // E4
            case 501 -> user + " is already a member";               // E5
            case 502 -> user + " already has a pending invitation";  // E6
            default -> fail.text();                                  // E8 ...
        }), Long.toString(projectId), user);
    }
}
