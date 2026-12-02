package vn.hust.taskmanager.server;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.WireLog;

/**
 * One thread per connected client.  NETWORK CORE.
 *
 * Reading:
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
 * Liveness (UC-03 E2): socket.setSoTimeout(45 s); if nothing is received for
 * Protocol.SERVER_IDLE_TIMEOUT_MS -> log it and close.
 */
public class ClientHandler implements Runnable {
    private final Socket socket;
    private final Dispatcher dispatcher;
    private final OnlineRegistry online;
    private final Session session;
    private final String peer;
    private OutputStream out;
    private volatile boolean closed = false;

    /** Thrown by readLine() when a line is longer than 128 KB. */
    private static final class LineTooLongException extends IOException {
        LineTooLongException() {
            super("line longer than " + Protocol.MAX_REQUEST_LINE_BYTES + " bytes");
        }
    }

    public ClientHandler(Socket socket, Dispatcher dispatcher, OnlineRegistry online) {
        this.socket = socket;
        this.dispatcher = dispatcher;
        this.online = online;
        this.session = new Session(this);
        this.peer = socket.getRemoteSocketAddress().toString().replace("/", "");
    }

    @Override
    public void run() {
        try {
            // Every read() waits at most 45 s; then it throws SocketTimeoutException.
            // Any byte received restarts the wait, so PING or any other message keeps us alive (UC-03 A1).
            socket.setSoTimeout((int) Protocol.SERVER_IDLE_TIMEOUT_MS);

            InputStream in = new BufferedInputStream(socket.getInputStream());
            synchronized (this) {
                out = new BufferedOutputStream(socket.getOutputStream());
            }

            String line;
            while ((line = readLine(in)) != null) {
                WireLog.received(peer, user(), line);
                send(dispatcher.dispatch(session, line));
                // events that must follow this response (UC-02 A1: pending INVITATIONs after the LOGIN OK)
                for (String after : session.takeAfterResponse()) {
                    send(after);
                }
            }
            WireLog.socket("read() returned -1 -> " + peer + " closed the connection");
        } catch (SocketTimeoutException e) {
            WireLog.socket("idle " + Protocol.SERVER_IDLE_TIMEOUT_MS / 1000 + " s -> close " + peer);
        } catch (LineTooLongException e) {
            // 14.0 step 1: answer 100 and close; the rest of the huge line is never read.
            send(MessageCodec.error(0, ErrorCode.MALFORMED_MESSAGE, e.getMessage()));
            WireLog.socket(peer + " sent a line over 128 KB -> close");
        } catch (IOException e) {
            // e.g. "Connection reset": the client vanished without a clean close
            if (!closed) WireLog.socket("read error from " + peer + ": " + e.getMessage());
        } finally {
            close("end of connection");
            // UC-19 step 2 clean-up. End call (step 17) and delete open uploads (step 14) go here too.
            online.remove(session.username(), session); // only if not already replaced by a newer login
            session.logout();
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
            int b = in.read(); // blocks until a byte arrives (max 45 s); -1 = peer closed
            if (b == -1) {
                return null; // an unfinished line without LF is dropped
            }
            if (b == Protocol.LINE_END) {
                break;
            }
            // Stop BEFORE storing byte 128K+1, so a client can never fill our memory.
            if (buf.size() >= Protocol.MAX_REQUEST_LINE_BYTES) {
                throw new LineTooLongException();
            }
            buf.write(b);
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

    public Session session() {
        return session;
    }

    /** Username for the logs; "-" before login. */
    private String user() {
        String u = session.username();
        return u == null ? "-" : u;
    }
}
