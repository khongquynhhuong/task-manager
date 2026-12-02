package vn.hust.taskmanager.client.ui;

import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;

/**
 * SHELL (STEP 08). Details of one task: status (UC-13), comments (UC-12, UC-14),
 * attachments upload / download (UC-12, UC-15, UC-16). Filled in by STEP 13, 14, 15 (Ngọc).
 */
public class TaskDetailView extends VBox {
    protected final ClientApp app;
    protected final long taskId;

    public TaskDetailView(ClientApp app, long taskId) {
        this.app = app;
        this.taskId = taskId;
        setPadding(new Insets(10));
        getChildren().add(new Label("Task " + taskId + " - details, comments and files: STEP 13-15"));
    }
}
