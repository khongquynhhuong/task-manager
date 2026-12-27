package vn.hust.taskmanager.client.net;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;
import vn.hust.taskmanager.common.WireLog;

/**
 * The client's single TCP connection to the server.  NETWORK CORE.
 *
 *  - connect(host, port): new Socket + connect (TCP handshake), log with WireLog.socket
 *  - one READER thread: reads lines until LF, WireLog.received, MessageCodec.parse, then
 *      RES -> complete the pending request with the same requestId
 *      EVT -> pass to the event listeners
 *      bad line -> log and ignore (client also validates what it receives)
 *  - send(command, fields...): Validators.checkRequest (same rules as the server), next requestId (AtomicLong), WireLog.sent, write line + LF
 *      (synchronized), returns CompletableFuture&lt;Message&gt; completed by the reader thread,
 *      or failed after Protocol.CLIENT_REQUEST_TIMEOUT_MS (10 s)
 *  - onEvent(listener), onDisconnect(listener)
 *
 * Why a map requestId -> future: events can arrive between a request and its response
 * (e.g. a chat message during a file upload), so responses are matched by id, not by order.
 *
 * Futures and listeners run on the READER thread: the JavaFX UI must wrap its
 * updates in Platform.runLater (step 08).
 */
public class Connection {
    private final Map<Long, CompletableFuture<Message>> pending = new ConcurrentHashMap<>();
    private final AtomicLong nextRequestId = new AtomicLong(1); // per connection, increasing (section 12)
    private final List<Consumer<Message>> eventListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<String>> disconnectListeners = new CopyOnWriteArrayList<>();

    private Socket socket;
    private OutputStream out;
    private String peer = "-";
    private volatile String user = "-";
    private volatile boolean closed = false;

    /** Opens the TCP connection and starts the reader thread. Throws if the server cannot be reached. */
    public void connect(String host, int port) throws IOException {
        socket = new Socket();
        // connect() does the three-way handshake. "Connection refused" = no server on that port;
        // the timeout covers a host that does not answer at all (wrong IP, firewall).
        socket.connect(new InetSocketAddress(host, port), (int) Protocol.CLIENT_REQUEST_TIMEOUT_MS);
        peer = host + ":" + port;
        out = socket.getOutputStream();
        WireLog.socket(user, "connect() -> " + peer + " ok, local port " + socket.getLocalPort());

        // read() blocks, so it gets its own thread; the caller (console / UI) stays free.
        // Daemon = it does not keep the program alive after main() ends.
        Thread reader = new Thread(this::readLoop, "tcp-reader");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * Sends a checked request (UI code uses this). The fields are checked first with the
     * SAME rules as the server (14.0 Client); if one is wrong, nothing is sent and the
     * future fails at once with that ProtocolException (100 / 101 / 102).
     */
    public CompletableFuture<Message> send(Command command, String... fields) {
        try {
            Validators.checkRequest(command, List.of(fields));
        } catch (ProtocolException e) {
            return CompletableFuture.failedFuture(e);
        }
        long id = nextRequestId.getAndIncrement();
        return sendLine(id, MessageCodec.request(id, command, fields));
    }

    /** Sends REQ|id|&lt;anything&gt; unchecked. Console test client only. */
    public CompletableFuture<Message> sendRaw(String commandAndFields) {
        long id = nextRequestId.getAndIncrement();
        return sendLine(id, MessageCodec.rawRequest(id, commandAndFields));
    }

    private CompletableFuture<Message> sendLine(long id, String line) {
        CompletableFuture<Message> future = new CompletableFuture<>();
        pending.put(id, future); // BEFORE writing: the response could arrive very fast
        try {
            writeLine(line);
        } catch (IOException e) {
            pending.remove(id);
            future.completeExceptionally(e);
            return future;
        }
        // 14.0 Client: no response within 10 s = failure (fails with TimeoutException)
        return future
                .orTimeout(Protocol.CLIENT_REQUEST_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .whenComplete((msg, err) -> pending.remove(id));
    }

    /** One whole line at a time: the UI thread and the heartbeat timer may send together. */
    private synchronized void writeLine(String line) throws IOException {
        if (closed) throw new IOException("not connected");
        out.write((line + Protocol.LINE_END).getBytes(StandardCharsets.UTF_8));
        out.flush(); // send now, do not wait for a buffer to fill
        WireLog.sent(peer, user, line);
    }

    private void readLoop() {
        String reason = "server closed the connection";
        // The server is not limited to 128 KB (section 12), so readLine() is fine on this side.
        try (BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = in.readLine()) != null) { // blocks; null = server closed (read() returned -1)
                WireLog.received(peer, user, line);
                handleLine(line);
            }
        } catch (IOException e) {
            reason = closed ? "closed by client" : "read error: " + e.getMessage();
        }
        connectionLost(reason);
    }

    private void handleLine(String line) {
        Message msg;
        try {
            msg = MessageCodec.parse(line);
        } catch (ProtocolException e) {
            WireLog.socket("bad line from server ignored: " + e.getMessage());
            return;
        }
        switch (msg.type()) {
            case RES -> {
                CompletableFuture<Message> f = pending.remove(msg.requestId());
                if (f != null) {
                    f.complete(msg);
                } else {
                    // id 0 (server could not read our line) or a reply that came after the 10 s timeout
                    WireLog.socket("response " + msg.requestId() + " has no waiting request, ignored");
                }
            }
            case EVT -> eventListeners.forEach(l -> l.accept(msg));
            case REQ -> WireLog.socket("server sent a REQ, ignored");
        }
    }

    private void connectionLost(String reason) {
        boolean wasOpen;
        synchronized (this) {
            wasOpen = !closed;
            closed = true;
        }
        try {
            socket.close();
        } catch (IOException ignored) {
            // already closed
        }
        WireLog.socket(user, "connection to " + peer + " ended (" + reason + ")");
        IOException lost = new IOException("connection lost");
        pending.values().forEach(f -> f.completeExceptionally(lost));
        pending.clear();
        if (wasOpen) disconnectListeners.forEach(l -> l.accept(reason));
    }

    /** Listener runs on the reader thread for every EVT line. */
    public void onEvent(Consumer<Message> listener) {
        eventListeners.add(listener);
    }

    /** Listener runs once when the server closes or the network fails (not after close()). */
    public void onDisconnect(Consumer<String> listener) {
        disconnectListeners.add(listener);
    }

    /** Username shown in the client's log lines ("-" before login). */
    public void setUser(String username) {
        this.user = username == null ? "-" : username;
    }

    public boolean isConnected() {
        return !closed && socket != null && socket.isConnected();
    }

    /** Closes the socket; the reader thread then ends. */
    public void close() {
        synchronized (this) {
            if (closed) return;
            closed = true;
        }
        WireLog.socket(user, "close " + peer + " (by client)"); // log first: the reader logs right after
        try {
            socket.close(); // also wakes the reader thread blocked in readLine()
        } catch (IOException ignored) {
            // nothing more to do
        }
    }
}
