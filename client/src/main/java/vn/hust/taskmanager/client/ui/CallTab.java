package vn.hust.taskmanager.client.ui;

import java.util.List;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.client.ui.MembersTab.MemberItem;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.ProtocolException;

/**
 * Call tab: UC-18 step 1, pick an online member and press Call.
 * calleeUsername is "picked from online members (UC-06); Call button disabled for offline ones and
 * for yourself" (UC-18 field table). Opening the tab sends GET_MEMBERS again, so the online flags
 * are fresh (UC-06 A2: no presence events). The server still checks: offline -> ERROR 504.
 */
public class CallTab extends VBox {
    private final ClientApp app;
    private final long projectId;
    private final ListView<MemberItem> list = new ListView<>();
    private final Label status = new Label();
    private final Button retry = new Button("Retry");

    public CallTab(ClientApp app, long projectId) {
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
                Region gap = new Region();
                HBox.setHgrow(gap, Priority.ALWAYS);
                // UC-18 field table: Call disabled for offline members and for yourself
                Button call = new Button("Call");
                call.getStyleClass().addAll("success", "small");
                call.setDisable(!m.online() || m.username().equals(app.username()));
                call.setOnAction(e -> app.startCall(projectId, m.username()));
                HBox row = new HBox(8, dot, name, user, gap, call);
                row.setAlignment(Pos.CENTER_LEFT);
                setGraphic(row);
            }
        });
        VBox.setVgrow(list, Priority.ALWAYS);
        list.setMinHeight(80);
        retry.setVisible(false);
        retry.managedProperty().bind(retry.visibleProperty()); // hidden = takes no space
        retry.setOnAction(e -> reload());

        Label header = new Label("Video call");
        header.getStyleClass().add("section-title");
        Label note = new Label("Online members of this project (refreshed when this tab is opened)");
        note.getStyleClass().add("muted");
        note.setWrapText(true);
        status.getStyleClass().add("muted");
        getChildren().addAll(header, note, list, new HBox(8, retry, status));
    }

    /** Sends GET_MEMBERS (UC-06) to get the current online flags. Called when the tab is selected. */
    public void reload() {
        status.setText("Loading...");
        retry.setVisible(false);
        app.call(Command.GET_MEMBERS, null, this::showMembers, fail -> {
            if (fail.code() == 402 || fail.code() == 301) {   // UC-06 E1, E2: back to the project list
                app.showProjects();
                app.showError(fail.text());
                return;
            }
            status.setText(fail.text());
            retry.setVisible(true);                           // UC-06 E3
        }, Long.toString(projectId));
    }

    private void showMembers(Message res) {
        try {
            List<MemberItem> items = MembersTab.parseMembers(res);
            list.getItems().setAll(items);
            long online = items.stream()
                    .filter(m -> m.online() && !m.username().equals(app.username()))
                    .count();
            status.setText(online + " other member(s) online");
        } catch (ResponseReader.UnexpectedResponseException | ProtocolException e) {
            status.setText("Unexpected server response");
            retry.setVisible(true);
        }
    }
}
