package vn.hust.taskmanager.client;

import javafx.application.Application;
import javafx.stage.Stage;

/**
 * JavaFX entry point:  mvn -pl client javafx:run
 * Run it twice (two terminals) to get two users on one PC, or once on each PC for the LAN demo.
 *
 * Owns the single Connection and switches screens (ui package).
 * Rule: network threads never touch JavaFX nodes; wrap UI updates in Platform.runLater(...).
 *
 * STEP 08 - implement the window, screen switching and the Login/Register screen.
 */
public class ClientApp extends Application {

    @Override
    public void start(Stage stage) {
        throw new UnsupportedOperationException("TODO STEP 08");
    }

    public static void main(String[] args) {
        launch(args);
    }
}
