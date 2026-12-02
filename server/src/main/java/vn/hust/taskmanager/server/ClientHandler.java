package vn.hust.taskmanager.server;

/**
 * One thread per connected client.  NETWORK CORE.
 *
 * Reading (STEP 03, finished in STEP 04):
 *  - read bytes from socket.getInputStream() until LF; one line = one message.
 *  - decode as UTF-8; strip an optional CR before LF.
 *  - if more than Protocol.MAX_REQUEST_LINE_BYTES arrive without LF:
 *    send RES|0|ERROR|100|... and close (do NOT buffer an unlimited line).
 *  - WireLog.received(...) for every line, then hand it to the Dispatcher.
 *  - read() returning -1 = the client closed the connection -> clean up (same as UC-19 step 2).
 *
 * Writing:
 *  - send(line): appends LF, writes UTF-8, flushes. MUST be synchronized: the
 *    handler thread (responses) and other clients' threads (events) write to the
 *    same socket; without a lock two lines could interleave on the wire.
 *  - WireLog.sent(...) for every line.
 *
 * Liveness (STEP 04): socket.setSoTimeout(...) or a timer; if nothing is received
 * for Protocol.SERVER_IDLE_TIMEOUT_MS (45 s) -> log it and close.
 */
public class ClientHandler implements Runnable {
    private final java.net.Socket socket;

    public ClientHandler(java.net.Socket socket) {
        this.socket = socket;
    }

    @Override
    public void run() {
        throw new UnsupportedOperationException("TODO STEP 03");
    }

    /** Thread-safe: one whole line at a time. */
    public void send(String line) {
        throw new UnsupportedOperationException("TODO STEP 03");
    }

    /** Closes the socket; the run() loop then ends and cleans up. */
    public void close(String reason) {
        throw new UnsupportedOperationException("TODO STEP 03");
    }

    /** "ip:port" of the client, for logs. */
    public String peer() {
        return socket.getRemoteSocketAddress().toString().replace("/", "");
    }
}
