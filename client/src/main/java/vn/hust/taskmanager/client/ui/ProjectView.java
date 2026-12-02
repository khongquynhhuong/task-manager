package vn.hust.taskmanager.client.ui;

import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.common.Message;

/**
 * One open project with 4 tabs: Tasks | Gantt | Members | Chat.
 * Each tab is its own class so the two team members edit different files:
 *   Members -> MembersTab (STEP 10, Hương)   Tasks -> STEP 11, Gantt -> STEP 12 (Ngọc)   Chat -> STEP 16 (Hương)
 * Replace a placeholder(...) with the real tab class in its step.
 */
public class ProjectView extends BorderPane {
    private final ClientApp app;
    private final long projectId;
    private final String role;
    private final MembersTab members;

    public ProjectView(ClientApp app, long projectId, String name, String role) {
        this.app = app;
        this.projectId = projectId;
        this.role = role;
        this.members = new MembersTab(app, projectId, role);

        Button back = new Button("< My projects");
        back.setOnAction(e -> app.showProjects());
        Label title = new Label(name + "   [" + (isOwner() ? "Owner" : "Member") + "]");
        title.setStyle("-fx-font-size: 16; -fx-font-weight: bold;");
        HBox header = new HBox(12, back, title);
        header.setPadding(new Insets(8));
        setTop(header);

        TabPane tabs = new TabPane(
                new Tab("Tasks", placeholder("Tasks - STEP 11 (UC-09, UC-10)")),
                new Tab("Gantt", placeholder("Gantt chart - STEP 12 (UC-11)")),
                new Tab("Members", members),
                new Tab("Chat", placeholder("Chat - STEP 16 (UC-17)")));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        setCenter(tabs);
    }

    private static StackPane placeholder(String text) {
        return new StackPane(new Label(text));
    }

    public long projectId() {
        return projectId;
    }

    public boolean isOwner() {
        return "OWNER".equals(role);
    }

    /** Reload every tab (when the project opens and after a reconnect). */
    public void reload() {
        members.reload();
    }

    /** Events for the open project. Each tab ignores events of other projects. */
    public void onEvent(Message evt) {
        switch (evt.head()) {
            case "MEMBER_JOINED" -> members.onMemberJoined(evt);
            default -> { /* TASK_*, COMMENT_ADDED, CHAT_MESSAGE ... added by later steps */ }
        }
    }
}
