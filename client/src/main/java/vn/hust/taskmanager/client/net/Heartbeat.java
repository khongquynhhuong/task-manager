package vn.hust.taskmanager.client.net;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.WireLog;

/**
 * UC-03 on the client: PING every 15 s after login; no response in 10 s -> connection lost;
 * reconnect every 3 s up to 10 times, log in again, reload the current screen.
 *
 * Runs on its own timer thread ("heartbeat"): it never touches the UI, the Owner does that
 * with Platform.runLater.
 */
public class Heartbeat {

    /** What the heartbeat needs from the application (ClientApp implements it). */
    public interface Owner {
        Connection connection();

        /** Opens a NEW connection and logs in again with the remembered credentials. Throws on failure. */
        void reconnect() throws Exception;

        void onConnectionLost();   // show "Reconnecting..."

        void onReconnected();      // hide it, reload the screen

        void onReconnectFailed();  // "Cannot reach the server" + Retry (UC-03 E3)
    }

    private final Owner owner;
    private final AtomicBoolean reconnecting = new AtomicBoolean(false);
    private ScheduledExecutorService timer;

    public Heartbeat(Owner owner) {
        this.owner = owner;
    }

    /** After login: one PING every 15 s. */
    public synchronized void start() {
        stop();
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "heartbeat");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleAtFixedRate(this::ping,
                Protocol.PING_INTERVAL_MS, Protocol.PING_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    /** Logout, SESSION_REPLACED or window closed: no more PING and no reconnect. */
    public synchronized void stop() {
        if (timer != null) {
            timer.shutdownNow();
            timer = null;
        }
        reconnecting.set(false);
    }

    private void ping() {
        if (reconnecting.get()) return;
        // Connection.send already fails the future after 10 s without RES (E1)
        owner.connection().send(Command.PING).whenComplete((res, err) -> {
            if (err != null) connectionLost();
        });
    }

    /** Called on PING timeout or when the socket closes. Starts ONE reconnect loop. */
    public synchronized void connectionLost() {
        if (timer == null || !reconnecting.compareAndSet(false, true)) return; // stopped, or already reconnecting
        owner.onConnectionLost();
        timer.execute(this::reconnectLoop);
    }

    private void reconnectLoop() {
        for (int attempt = 1; attempt <= Protocol.RECONNECT_MAX_TRIES; attempt++) {
            try {
                Thread.sleep(Protocol.RECONNECT_INTERVAL_MS);
            } catch (InterruptedException e) {
                return; // stop() was called
            }
            WireLog.socket("reconnect attempt " + attempt + "/" + Protocol.RECONNECT_MAX_TRIES);
            try {
                owner.reconnect();
                reconnecting.set(false);
                owner.onReconnected();
                return;
            } catch (Exception e) {
                WireLog.socket("reconnect attempt " + attempt + " failed: " + e.getMessage());
            }
        }
        reconnecting.set(false);
        owner.onReconnectFailed();
    }
}
