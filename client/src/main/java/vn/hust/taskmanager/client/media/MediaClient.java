package vn.hust.taskmanager.client.media;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.WireLog;

/**
 * UDP side of a call (UC-18).  NETWORK CORE.
 *
 *  1. DatagramSocket on any free local port; REGISTER|callId|mediaToken to the server's UDP port,
 *     resent every 1 s up to 5 times until REGISTER_OK (E8). UDP may lose the REGISTER or the
 *     answer, and nobody resends for us: UDP has no acknowledgement of its own.
 *  2. Then MEDIA|callId|mediaToken|kind|seq|timestamp|part|totalParts|b64 payload, each datagram
 *     at most 1200 bytes (no IP fragmentation). Big data (a JPEG frame) is split into parts that
 *     share one timestamp.
 *  3. Receive thread: rebuilds video frames from their parts (a missing part = frame skipped, A4)
 *     and hands audio packets to the AudioPlayer (timestamp order, ~100 ms buffer).
 *
 * Every datagram in or out goes through WireLog.udp.
 */
public class MediaClient {

    /** Callbacks; they run on the network thread, the UI must use Platform.runLater. */
    public interface Listener {
        void onRegistered();

        void onRegisterFailed();             // E8: 5 tries without REGISTER_OK

        void onVideoFrame(byte[] jpeg);      // remote frame, all parts arrived
    }

    /** Room for the header "MEDIA|callId|token|VIDEO|seq|ts|part|total|" inside the 1200 bytes. */
    private static final int HEADER_ROOM = 120;
    /** Raw bytes per part: Base64URL makes 3 bytes into 4 characters. */
    static final int RAW_PER_PART = (Protocol.MAX_DATAGRAM_BYTES - HEADER_ROOM) / 4 * 3;

    private final String user;
    private final InetSocketAddress server;
    private final long callId;
    private final String token;
    private final Listener listener;
    private final AtomicLong seq = new AtomicLong();
    private final String serverText;
    private DatagramSocket socket;
    private volatile boolean running = true;
    private AudioPlayer player;

    // video frames being rebuilt: timestamp -> parts (index part-1)
    private final Map<Long, byte[][]> frames = new HashMap<>();
    private long lastFrameShown = -1;

    public MediaClient(String user, String serverHost, int udpPort, long callId, String token, Listener listener) {
        this.user = user;
        this.server = new InetSocketAddress(serverHost, udpPort);
        this.serverText = serverHost + ":" + udpPort;
        this.callId = callId;
        this.token = token;
        this.listener = listener;
    }

    /** Opens the UDP socket and starts the receive thread (it does the REGISTER first). */
    public void start(AudioPlayer player) throws IOException {
        this.player = player;
        // no port given = the OS picks a free one; the server learns it from our REGISTER datagram
        socket = new DatagramSocket();
        WireLog.socket("UDP socket opened on local port " + socket.getLocalPort() + " for call " + callId);
        Thread t = new Thread(this::run, "udp-media");
        t.setDaemon(true);
        t.start();
    }

    private void run() {
        try {
            if (!register()) {
                if (running) listener.onRegisterFailed();
                return;
            }
            listener.onRegistered();
            receiveLoop();
        } catch (IOException e) {
            if (running) WireLog.socket("UDP media error: " + e.getMessage());
        } finally {
            stop();
        }
    }

    /** E8: REGISTER every 1 s, at most 5 times, until REGISTER_OK|callId arrives. */
    private boolean register() throws IOException {
        String expected = "REGISTER_OK|" + callId;
        socket.setSoTimeout((int) Protocol.UDP_REGISTER_RETRY_MS); // receive() waits at most 1 s
        for (int attempt = 1; attempt <= Protocol.UDP_REGISTER_MAX_TRIES && running; attempt++) {
            send("REGISTER|" + callId + "|" + token);
            long deadline = System.currentTimeMillis() + Protocol.UDP_REGISTER_RETRY_MS;
            while (System.currentTimeMillis() < deadline && running) {
                try {
                    String text = receive();
                    if (expected.equals(text)) return true;
                    // MEDIA from the peer may come before our REGISTER_OK if it was lost: handle it
                    if (text.startsWith("MEDIA|")) handleMedia(text);
                } catch (SocketTimeoutException e) {
                    break; // 1 s passed -> resend
                }
            }
            if (running) WireLog.socket("no REGISTER_OK (try " + attempt + "/" + Protocol.UDP_REGISTER_MAX_TRIES + ")");
        }
        return false;
    }

    private void receiveLoop() throws IOException {
        socket.setSoTimeout(0); // from now on wait without limit; stop() closes the socket to wake us
        while (running) {
            String text = receive();
            if (text.startsWith("MEDIA|")) handleMedia(text);
        }
    }

    /** Blocks until one datagram arrives; one datagram = one whole message (no LF needed in UDP). */
    private String receive() throws IOException {
        DatagramPacket p = new DatagramPacket(new byte[2048], 2048);
        socket.receive(p);
        String text = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
        WireLog.udp(true, serverText, user, text, p.getLength());
        return text;
    }

    private void handleMedia(String text) {
        String[] f = text.split("\\|", -1);
        if (f.length != 9) return;                               // drop silently, like the server
        try {
            String kind = f[3];
            long ts = Long.parseLong(f[5]);
            int part = Integer.parseInt(f[6]);
            int total = Integer.parseInt(f[7]);
            if (part < 1 || part > total || total > 200) return;
            byte[] payload = Base64Url.decodeBytes(f[8]);
            if (kind.equals("AUDIO")) {
                if (player != null) player.offer(ts, payload);
            } else if (kind.equals("VIDEO")) {
                addVideoPart(ts, part, total, payload);
            }
        } catch (NumberFormatException | ProtocolException e) {
            // bad packet: dropped, nothing is resent (A4)
        }
    }

    /** Main flow step 9: a frame is drawn only when all its parts arrived. */
    private void addVideoPart(long ts, int part, int total, byte[] payload) {
        if (ts <= lastFrameShown) return;                        // late part of an old frame
        byte[][] parts = frames.computeIfAbsent(ts, k -> new byte[total][]);
        if (parts.length != total) return;
        parts[part - 1] = payload;
        for (byte[] p : parts) {
            if (p == null) return;                               // still waiting for parts
        }
        lastFrameShown = ts;
        // forget this frame and every older unfinished one (their lost parts never come: A4)
        for (Iterator<Long> it = frames.keySet().iterator(); it.hasNext(); ) {
            if (it.next() <= ts) it.remove();
        }
        int size = 0;
        for (byte[] p : parts) size += p.length;
        byte[] jpeg = new byte[size];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, jpeg, pos, p.length);
            pos += p.length;
        }
        listener.onVideoFrame(jpeg);
    }

    // ---------------------------------------------------------------- sending

    /** Sends one piece of media (an audio packet or a JPEG frame), split into parts of <= 1200 bytes. */
    public void sendMedia(String kind, long timestamp, byte[] data) {
        if (!running || socket == null) return;
        int total = Math.max(1, (data.length + RAW_PER_PART - 1) / RAW_PER_PART);
        for (int part = 1; part <= total; part++) {
            byte[] chunk = Arrays.copyOfRange(data, (part - 1) * RAW_PER_PART, Math.min(data.length, part * RAW_PER_PART));
            String text = "MEDIA|" + callId + "|" + token + "|" + kind + "|" + seq.incrementAndGet() + "|"
                    + timestamp + "|" + part + "|" + total + "|" + Base64Url.encodeBytes(chunk);
            try {
                send(text);
            } catch (IOException e) {
                if (running) WireLog.socket("UDP send failed: " + e.getMessage());
                return;
            }
        }
    }

    private void send(String text) throws IOException {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        if (b.length > Protocol.MAX_DATAGRAM_BYTES) {
            throw new IOException("datagram of " + b.length + " bytes is over the 1200 limit");
        }
        // send() hands ONE datagram to the network and returns at once: no connection, no resend
        socket.send(new DatagramPacket(b, b.length, server));
        WireLog.udp(false, serverText, user, text, b.length);
    }

    public boolean isRunning() {
        return running;
    }

    /** Stops everything; closing the socket wakes the thread blocked in receive(). */
    public void stop() {
        if (!running) return;
        running = false;
        if (socket != null) {
            socket.close();
            WireLog.socket("UDP socket closed for call " + callId);
        }
    }
}
