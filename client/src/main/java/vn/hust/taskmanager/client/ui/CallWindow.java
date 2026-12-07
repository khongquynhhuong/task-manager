package vn.hust.taskmanager.client.ui;

import java.io.ByteArrayInputStream;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;
import vn.hust.taskmanager.client.ClientApp;
import vn.hust.taskmanager.client.media.AudioCapture;
import vn.hust.taskmanager.client.media.AudioPlayer;
import vn.hust.taskmanager.client.media.MediaClient;
import vn.hust.taskmanager.client.media.VideoSource;
import vn.hust.taskmanager.client.net.ResponseReader;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.WireLog;

/**
 * UC-18 call window (STEP 17-19), one at a time, in its own Stage.
 *   outgoing: CALL_INVITE -> "Calling bob..." (Cancel = CALL_END HANG_UP -> bob gets CANCELLED)
 *   incoming: EVT|CALL_INCOMING -> Accept / Reject (CALL_RESPOND)
 *   active:   MediaClient (UDP) + microphone + webcam (or a test pattern); Hang up = CALL_END HANG_UP
 * Signalling goes over the TCP Connection (app.call); media goes over UDP (MediaClient).
 * All methods run on the JavaFX thread; MediaClient callbacks come back with Platform.runLater.
 */
public class CallWindow extends VBox {
    protected final ClientApp app;
    private final String peer;
    private final Stage stage = new Stage();
    private final Label title = new Label();
    private final Label status = new Label();
    private final ImageView remote = new ImageView();
    private final ImageView local = new ImageView();
    private final Label remotePlaceholder = new Label();
    private final Label peerState = new Label();             // "bob turned the camera off" / "bob is muted"
    private boolean peerVideoOff = false;                    // A5: both kinds are ON when the call starts
    private boolean peerMuted = false;
    private final HBox buttons = new HBox(10);
    private long callId;
    private boolean ended = false;
    private String audioInfo = "";
    private String videoInfo = "";

    private MediaClient media;
    private AudioCapture mic;
    private AudioPlayer speaker;
    private VideoSource camera;

    private CallWindow(ClientApp app, String peer) {
        this.app = app;
        this.peer = peer;
        getStyleClass().add("call-window");
        setSpacing(12);
        setPadding(new Insets(16));
        setAlignment(Pos.TOP_CENTER);

        title.getStyleClass().add("title");
        status.getStyleClass().add("muted");
        remote.setPreserveRatio(true);
        local.setPreserveRatio(true);
        remotePlaceholder.getStyleClass().add("video-placeholder");
        remotePlaceholder.setText(peer.substring(0, 1).toUpperCase());
        peerState.getStyleClass().add("peer-state");
        peerState.setVisible(false);
        StackPane video = new StackPane(remotePlaceholder, remote, local, peerState);
        StackPane.setAlignment(peerState, Pos.TOP_CENTER);
        StackPane.setMargin(peerState, new Insets(8));
        video.getStyleClass().add("video-area");
        video.setPrefSize(480, 360);
        video.setMinSize(160, 120);
        VBox.setVgrow(video, javafx.scene.layout.Priority.ALWAYS);
        // the pictures follow the window size: big view fills the area, own preview = 1/4 of its width
        remote.fitWidthProperty().bind(video.widthProperty().subtract(8));
        remote.fitHeightProperty().bind(video.heightProperty().subtract(8));
        local.fitWidthProperty().bind(video.widthProperty().multiply(0.25));
        local.fitHeightProperty().bind(video.heightProperty().multiply(0.25));
        title.setWrapText(true);
        status.setWrapText(true);
        buttons.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        StackPane.setAlignment(local, Pos.BOTTOM_RIGHT);
        StackPane.setMargin(local, new Insets(8));
        buttons.setAlignment(Pos.CENTER);

        getChildren().addAll(title, status, video, buttons);
        Scene scene = new Scene(this, 520, 540);
        app.applyStyle(scene);
        stage.setScene(scene);
        stage.setTitle("Call - " + peer);
        stage.setMinWidth(320);
        stage.setMinHeight(340);
        stage.setOnCloseRequest(e -> {
            e.consume();
            hangUp(); // closing the window = hanging up
        });
    }

    // ---------------------------------------------------------------- outgoing (caller)

    /** Main flow step 1: CALL_INVITE; the window shows "Calling...". */
    public static CallWindow outgoing(ClientApp app, long projectId, String callee) {
        CallWindow w = new CallWindow(app, callee);
        w.title.setText("Calling " + callee + "...");
        w.status.setText("Waiting for an answer (30 s)");
        Button cancel = w.dangerButton("Cancel");
        cancel.setOnAction(e -> w.hangUp());                  // A2: callee gets CANCELLED
        w.buttons.getChildren().setAll(cancel);
        w.stage.show();
        app.call(Command.CALL_INVITE, cancel, res -> {
            try {
                w.callId = ResponseReader.number(res.field(0));
                if (w.ended) {                                 // cancelled before the OK came back
                    app.call(Command.CALL_END, null, r -> { }, f -> { }, Long.toString(w.callId), "HANG_UP");
                }
            } catch (ResponseReader.UnexpectedResponseException e) {
                w.finish("Unexpected server response");
            }
        }, fail -> {
            if (fail.code() == 402 || fail.code() == 301) {        // E5: back to the project list
                app.showProjects();
                app.showError(fail.text());
            }
            w.finishIfOpen(switch (fail.code()) {
                case 504 -> callee + " is offline";                // E1
                case 505 -> callee + " is busy";                   // E2
                case 506 -> "End your current call first";        // E3
                default -> fail.text();                            // E5 402 / 301, E4 ...
            });
        }, Long.toString(projectId), callee);
        return w;
    }

    // ---------------------------------------------------------------- incoming (callee)

    /** EVT|CALL_INCOMING|callId|projectId|callerUsername -> ringing dialog. */
    public static CallWindow incoming(ClientApp app, long callId, String caller) {
        CallWindow w = new CallWindow(app, caller);
        w.callId = callId;
        w.title.setText(caller + " is calling you");
        w.status.setText("Incoming video call");
        Button accept = new Button("Accept");
        accept.getStyleClass().add("success");
        Button reject = w.dangerButton("Reject");
        accept.setOnAction(e -> w.respond(true, accept, reject));
        reject.setOnAction(e -> w.respond(false, accept, reject));
        w.buttons.getChildren().setAll(accept, reject);
        w.stage.show();
        w.stage.toFront();
        return w;
    }

    private void respond(boolean accept, Button acceptButton, Button rejectButton) {
        rejectButton.setDisable(true);
        app.call(Command.CALL_RESPOND, acceptButton, res -> {
            if (!accept) {
                finish("Call rejected");
                return;
            }
            try {
                ResponseReader.fieldCount(res, 3);              // OK|callId|calleeMediaToken|udpPort
                startMedia(res.field(1), (int) ResponseReader.number(res.field(2)));
            } catch (ResponseReader.UnexpectedResponseException e) {
                finish("Unexpected server response");
            }
        }, fail -> finish(fail.code() == 407 ? "The call has already ended" : fail.text()), // E6
                Long.toString(callId), accept ? "ACCEPT" : "REJECT");
    }

    // ---------------------------------------------------------------- events

    public long callId() {
        return callId;
    }

    /** CALL_ACCEPTED / CALL_REJECTED / CALL_ENDED / CALL_MEDIA_STATE for this call. */
    public void onEvent(Message evt) {
        if (ended || Long.parseLong(evt.field(0)) != callId) return;
        switch (evt.head()) {
            case "CALL_ACCEPTED" -> {                                   // |callId|callerMediaToken|udpPort
                try {
                    startMedia(evt.field(1), (int) ResponseReader.number(evt.field(2)));
                } catch (ResponseReader.UnexpectedResponseException e) {
                    finish("Unexpected event from the server");
                }
            }
            case "CALL_REJECTED" -> finish(peer + " rejected the call");   // A1
            case "CALL_MEDIA_STATE" -> onPeerMediaState(evt);           // A5
            case "CALL_ENDED" -> finish(switch (evt.field(1)) {
                case "HANG_UP" -> peer + " hung up";
                case "CANCELLED" -> peer + " cancelled the call";       // A2
                case "NO_ANSWER" -> "No answer";                        // A3
                case "PEER_DISCONNECTED" -> peer + " disconnected";     // E10
                case "MEDIA_FAILED" -> "Call failed (media)";
                default -> "Call ended";
            });
            default -> { }
        }
    }

    // ---------------------------------------------------------------- media (UDP)

    /** Main flow steps 5-9: open the UDP socket, REGISTER, then send/receive MEDIA. */
    private void startMedia(String token, int udpPort) {
        title.setText("In call with " + peer);
        status.setText("Connecting media (UDP " + app.serverHost() + ":" + udpPort + ")...");
        ToggleButton mute = toggle("Mute");
        ToggleButton cam = toggle("Camera off");
        Button hang = dangerButton("Hang up");
        hang.setOnAction(e -> hangUp());
        buttons.getChildren().setAll(mute, cam, hang);

        media = new MediaClient(app.username(), app.serverHost(), udpPort, callId, token, new MediaClient.Listener() {
            @Override
            public void onRegistered() {
                Platform.runLater(() -> onMediaReady(mute, cam));
            }

            @Override
            public void onRegisterFailed() {                          // E8: 5 tries without REGISTER_OK
                Platform.runLater(() -> {
                    if (ended) return;
                    app.call(Command.CALL_END, null, r -> { }, f -> { }, Long.toString(callId), "MEDIA_FAILED");
                    finish("Call failed (no answer from the UDP relay)");
                });
            }

            @Override
            public void onVideoFrame(byte[] jpeg) {
                Image img = new Image(new ByteArrayInputStream(jpeg)); // decoding off the UI thread
                Platform.runLater(() -> {
                    if (ended || peerVideoOff) return; // a late UDP frame sent just before VIDEO OFF
                    remote.setImage(img);
                    remotePlaceholder.setVisible(false);
                });
            }
        });
        speaker = new AudioPlayer();
        try {
            media.start(speaker);
        } catch (java.io.IOException e) {
            finish("Cannot open a UDP socket: " + e.getMessage());
        }
    }

    private void onMediaReady(ToggleButton mute, ToggleButton cam) {
        if (ended) return;
        boolean speakerOk = speaker.start();
        mic = new AudioCapture();
        boolean micOk = mic.start((ts, pcm) -> media.sendMedia("AUDIO", ts, pcm));
        camera = new VideoSource(app.username());
        camera.start((ts, jpeg) -> {
            media.sendMedia("VIDEO", ts, jpeg);
            Image img = new Image(new ByteArrayInputStream(jpeg));
            Platform.runLater(() -> local.setImage(img));             // own preview
        }, source -> Platform.runLater(() -> {
            videoInfo = source;
            showStatus();
        }));
        // A5: stop / resume sending MEDIA of that kind first, then tell the other side over TCP
        mute.selectedProperty().addListener((o, a, on) -> {
            mic.setMuted(on);
            sendMediaState("AUDIO", !on);
        });
        cam.selectedProperty().addListener((o, a, off) -> {
            camera.setEnabled(!off);
            if (off) local.setImage(null);
            sendMediaState("VIDEO", !off);
        });
        audioInfo = (micOk ? "" : " - no microphone (check macOS privacy settings)")
                + (speakerOk ? "" : " - no speaker");
        showStatus();
    }

    /** A5: CALL_MEDIA_STATE|callId|kind|state. Errors (E11: 407 call gone, 506 not active) are ignored. */
    private void sendMediaState(String kind, boolean on) {
        if (ended) return;
        app.call(Command.CALL_MEDIA_STATE, null, r -> { }, f -> { },
                Long.toString(callId), kind, on ? "ON" : "OFF");
    }

    /** A5 on the other side: EVT|CALL_MEDIA_STATE|callId|kind|state. */
    private void onPeerMediaState(Message evt) {
        String kind;
        boolean off;
        try {
            kind = ResponseReader.oneOf(evt.field(1), "AUDIO", "VIDEO");
            off = ResponseReader.oneOf(evt.field(2), "ON", "OFF").equals("OFF");
        } catch (ResponseReader.UnexpectedResponseException e) {
            return; // malformed event: keep the current display
        }
        if (kind.equals("VIDEO")) {
            peerVideoOff = off;
            if (off) {                              // placeholder instead of the last (frozen) frame
                remote.setImage(null);
                remotePlaceholder.setVisible(true);
            }
        } else {
            peerMuted = off;
        }
        String text = peerVideoOff && peerMuted ? peer + " turned the camera off and is muted"
                : peerVideoOff ? peer + " turned the camera off"
                : peerMuted ? peer + " is muted"
                : "";
        peerState.setText(text);
        peerState.setVisible(!text.isEmpty());
    }

    private void showStatus() {
        if (ended) return;
        status.setText("Connected" + audioInfo + (videoInfo.isEmpty() ? "" : " - video: " + videoInfo));
    }

    // ---------------------------------------------------------------- ending

    /** Hang up / cancel: CALL_END|callId|HANG_UP. E6 407 = already ended: just close. */
    public void hangUp() {
        if (ended) return;
        if (callId == 0) {                                     // CALL_INVITE answer not here yet
            finish("Call cancelled");
            return;
        }
        app.call(Command.CALL_END, null, r -> { }, f -> { }, Long.toString(callId), "HANG_UP");
        finish("Call ended");
    }

    private void finishIfOpen(String reason) {
        if (!ended) finish(reason);
    }

    /** Stops media, shows the reason for 2 s, closes the window. Safe to call twice. */
    public void finish(String reason) {
        if (ended) return;
        ended = true;
        stopMedia();
        title.setText(reason);
        status.setText("");
        buttons.getChildren().clear();
        WireLog.call("call " + callId + " ended on this client: " + reason);
        app.callFinished(this);
        PauseTransition close = new PauseTransition(Duration.seconds(2));
        close.setOnFinished(e -> stage.close());
        close.play();
    }

    private void stopMedia() {
        if (camera != null) camera.stop();
        if (mic != null) mic.stop();
        if (speaker != null) speaker.stop();
        if (media != null) media.stop();
    }

    private Button dangerButton(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("danger");
        return b;
    }

    private static ToggleButton toggle(String text) {
        ToggleButton b = new ToggleButton(text);
        b.getStyleClass().add("toggle");
        return b;
    }
}
