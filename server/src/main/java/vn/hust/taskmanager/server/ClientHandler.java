package vn.hust.taskmanager.server;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.WireLog;

/**
 * One thread per connected client.  NETWORK CORE.
 *
 * Reading (STEP 03, finished in STEP 04):
 *  - read bytes from socket.getInputStream() until LF; one line = one message.
 *  - decode as UTF-8; strip an optional CR before LF.
 *  - if more than Protocol.MAX_REQUEST_LINE_BYTES arrive without LF:
 *    send RES|0|ERROR|100|... and close (do NOT buffer an unlimited line).   -> STEP 04
 *  - WireLog.received(...) for every line, then hand it to the Dispatcher.  -> STEP 04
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
    private final Socket socket;
    private final String peer;
    private OutputStream out;
    private volatile boolean closed = false;

    public ClientHandler(Socket socket) {
        this.socket = socket;
        this.peer = socket.getRemoteSocketAddress().toString().replace("/", "");
    }

    @Override
    public void run() {
        try {
            InputStream in = new BufferedInputStream(socket.getInputStream());
            synchronized (this) {
                out = new BufferedOutputStream(socket.getOutputStream());
            }

            String line;
            while ((line = readLine(in)) != null) {
                WireLog.received(peer, user(), line);
                // STEP 03 only: echo the line back. STEP 04 replaces this with the Dispatcher.
                send(line);
            }
            WireLog.socket("read() returned -1 -> " + peer + " closed the connection");
        } catch (IOException e) {
            // e.g. "Connection reset": the client vanished without a clean close
            if (!closed) WireLog.socket("read error from " + peer + ": " + e.getMessage());
        } finally {
            close("end of connection");
        }
    }

    /**
     * Reads one line ending in LF. Returns null when the client closed the connection
     * before sending anything more. TCP is a byte STREAM, not messages: one read may
     * return half a line or two lines, so we look for LF ourselves.
     */
    private String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        while (true) {
            int b = in.read(); // blocks until a byte arrives; -1 = peer closed
            if (b == -1) {
                return null; // an unfinished line without LF is dropped
            }
            if (b == Protocol.LINE_END) {
                break;
            }
            buf.write(b); // TODO STEP 04: stop at Protocol.MAX_REQUEST_LINE_BYTES
        }
        byte[] bytes = buf.toByteArray();
        int len = bytes.length;
        if (len > 0 && bytes[len - 1] == '\r') len--; // accept CRLF from telnet / Windows
        // Decode the whole line at once: a Vietnamese letter is 2-3 bytes in UTF-8,
        // decoding byte by byte would break it.
        return new String(bytes, 0, len, StandardCharsets.UTF_8);
    }

    /** Thread-safe: one whole line at a time. */
    public synchronized void send(String line) {
        if (closed || out == null) return;
        try {
            out.write((line + Protocol.LINE_END).getBytes(StandardCharsets.UTF_8));
            out.flush(); // push it to the network now, do not wait for the buffer to fill
            WireLog.sent(peer, user(), line);
        } catch (IOException e) {
            WireLog.socket("write error to " + peer + ": " + e.getMessage());
            close("write failed");
        }
    }

    /** Closes the socket; the run() loop then ends and cleans up. */
    public void close(String reason) {
        synchronized (this) {
            if (closed) return; // close() can be called from run() and from send()
            closed = true;
        }
        try {
            // Also wakes up the handler thread if it is blocked in read() (it gets an exception).
            socket.close();
        } catch (IOException ignored) {
            // nothing more we can do
        }
        WireLog.socket("close " + peer + " (" + reason + ")");
    }

    /** "ip:port" of the client, for logs. */
    public String peer() {
        return peer;
    }

    /** Username for the logs; "-" until login exists (STEP 04/07 read it from the Session). */
    private String user() {
        return "-";
    }
}
