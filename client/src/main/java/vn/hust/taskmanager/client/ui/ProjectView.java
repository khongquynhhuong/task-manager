package vn.hust.taskmanager.client.ui;

import javafx.beans.binding.Bindings;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.common.Message;

/**
 * One open project with 5 tabs: Tasks | Gantt | Members | Chat | Call.
 * Each tab is its own class so the two team members edit different files:
 *   Members -> MembersTab (STEP 10, Hương)   Tasks -> TasksTab (STEP 11, Ngọc)   Gantt -> GanttTab (STEP 12, Ngọc)
 *   Chat -> ChatTab (STEP 16, Hương)   Call -> CallTab (UC-18, Hương)
 */
public class ProjectView extends BorderPane {
    private final ClientApp app;
    private final long projectId;
    private final String role;
    private final MembersTab members;
    private final TasksTab tasks;
    private final GanttTab gantt;
    private final ChatTab chat;
    private final Tab chatTab;
    private final CallTab call;
    private final Tab callTab;
    private int unread = 0;

    public ProjectView(ClientApp app, long projectId, String name, String role) {
        this.app = app;
        this.projectId = projectId;
        this.role = role;
        this.members = new MembersTab(app, projectId, role);
        this.tasks = new TasksTab(app, projectId, isOwner(), members::members); // assignee picked from members
        this.chat = new ChatTab(app, projectId);
        this.call = new CallTab(app, projectId);
        Tab tasksTab = new Tab("Tasks", scroll(tasks));
        TabPane tabs = new TabPane();
        // A1: the owner's "Create task" button in an empty Gantt chart opens the Tasks tab
        this.gantt = new GanttTab(app, projectId, isOwner(), tasks, () -> tabs.getSelectionModel().select(tasksTab));

        Button back = new Button();
        back.textProperty().bind(Bindings.createStringBinding(() -> {   // UC-02 A1: badge for pending invitations
            int n = app.invitations().size();
            return n == 0 ? "< My projects" : "< My projects (" + n + " invitation" + (n > 1 ? "s" : "") + ")";
        }, app.invitations()));
        back.setOnAction(e -> app.showProjects());
        Label title = new Label(name);
        title.getStyleClass().add("title");
        Label badge = new Label(isOwner() ? "Owner" : "Member");
        badge.getStyleClass().add("badge");
        if (isOwner()) badge.getStyleClass().add("owner");
        HBox header = new HBox(12, back, title, badge);
        header.getStyleClass().add("project-header");
        setTop(header);

        Tab ganttTab = new Tab("Gantt", scroll(gantt));
        Tab membersTab = new Tab("Members", scroll(members));
        tabs.getTabs().addAll(
                tasksTab,
                ganttTab,
                membersTab,
                chatTab = new Tab("Chat", scroll(chat)),
                callTab = new Tab("Call", scroll(call)));
        callTab.setOnSelectionChanged(e -> {                  // UC-18: fresh online flags from GET_MEMBERS
            if (callTab.isSelected()) call.reload();
        });
        membersTab.setOnSelectionChanged(e -> {               // UC-06 A2: online flags refreshed when opened
            if (membersTab.isSelected()) members.reload();
        });
        gantt.setOnOpenTask(t -> {                            // click a bar -> its details in the Tasks tab
            tabs.getSelectionModel().select(tasksTab);
            tasks.openTask(t.id());
        });
        tasksTab.setOnSelectionChanged(e -> {                 // back on the Tasks tab: latest tasks (GET_TASKS)
            if (tasksTab.isSelected()) tasks.reload();
        });
        ganttTab.setOnSelectionChanged(e -> {                 // UC-11 step 1: opening the tab sends GET_TASKS
            if (ganttTab.isSelected()) gantt.reload();
        });
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        chatTab.setOnSelectionChanged(e -> {                  // UC-17 step 4: badge cleared when opened
            if (chatTab.isSelected()) {
                unread = 0;
                chatTab.setText("Chat");
            }
        });
        setCenter(tabs);
    }

    /**
     * Each tab scrolls on its own when the window is too small for it (a TabPane does not
     * pass its content's minimum height up, so without this the bottom would be cut off).
     */
    private static javafx.scene.control.ScrollPane scroll(javafx.scene.Node content) {
        javafx.scene.control.ScrollPane sp = new javafx.scene.control.ScrollPane(content);
        sp.setFitToWidth(true);
        sp.setFitToHeight(true);
        sp.getStyleClass().add("screen-scroll");
        return sp;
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
        tasks.reloadAll();
        chat.reload();
        if (callTab.isSelected()) call.reload();              // after a reconnect while on the Call tab
    }

    /** Events for the open project. Each tab ignores events of other projects. */
    public void onEvent(Message evt) {
        switch (evt.head()) {
            case "MEMBER_JOINED" -> members.onMemberJoined(evt);
            // UC-09, UC-10 step 4; the Gantt chart redraws from the same task list (UC-11 step 4)
            case "TASK_CREATED", "TASK_ASSIGNED", "TASK_STATUS_CHANGED", "COMMENT_ADDED", "FILE_ATTACHED",
                 "FILE_DELETED" ->
                    tasks.onEvent(evt);
            case "CHAT_MESSAGE" -> {
                if (chat.onChatMessage(evt) && !chatTab.isSelected()) {
                    unread++;
                    chatTab.setText("Chat (" + unread + ")");  // unread badge when chat is not open
                }
            }
            default -> { }
        }
    }
}
