package vn.hust.taskmanager.client.ui;

import javafx.geometry.Insets;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import vn.hust.taskmanager.client.ClientApp;

/**
 * SHELL (STEP 08). Call window for UC-18: ringing dialog (CALL_INCOMING), accept / reject,
 * local + remote video, hang up. Filled in by STEP 17-19 (Hương).
 */
public class CallWindow extends VBox {
    protected final ClientApp app;

    public CallWindow(ClientApp app) {
        this.app = app;
        setPadding(new Insets(10));
        getChildren().add(new Label("Video call: STEP 17-19"));
    }
}
