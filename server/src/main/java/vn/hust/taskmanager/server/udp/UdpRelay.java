package vn.hust.taskmanager.server.udp;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.WireLog;
import vn.hust.taskmanager.server.CallManager;

/**
 * UDP media relay for 1-1 calls (UC-18).  NETWORK CORE.
 *
 * UDP has no connection: every datagram stands alone and carries only its sender's ip:port.
 * So each client first sends REGISTER|callId|mediaToken; the relay remembers that address,
 * and from then on forwards MEDIA from one participant to the other participant's address.
 *
 * Anything invalid (wrong field count, unknown type, bad number, wrong token or address,
 * ended call, bigger than 1200 bytes) is dropped and logged, never answered:
 * a port scanner learns nothing.
 */
public class UdpRelay implements Runnable {
    private final DatagramSocket socket;
    private final CallManager calls;

    /** Binds now (so a busy port fails at start-up, not later). */
    public UdpRelay(int port, CallManager calls) throws SocketException {
        // 0.0.0.0 = every network card, so clients on the LAN can reach it, like the TCP server
        this.socket = new DatagramSocket(new InetSocketAddress("0.0.0.0", port));
        this.calls = calls;
        WireLog.socket("UDP relay bound 0.0.0.0:" + socket.getLocalPort() + ", waiting in receive()");
    }

    /** Starts the relay on its own thread: receive() blocks, the TCP server must keep running. */
    public void start() {
        Thread t = new Thread(this, "udp-relay");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void run() {
        // one byte more than the limit: a datagram that fills the whole buffer is too big
        byte[] buf = new byte[Protocol.MAX_DATAGRAM_BYTES + 1];
        while (!socket.isClosed()) {
            DatagramPacket packet = new DatagramPacket(buf, buf.length);
            try {
                socket.receive(packet); // blocks until one datagram arrives (one datagram = one message)
                handle(packet);
            } catch (IOException e) {
                if (!socket.isClosed()) WireLog.socket("UDP receive error: " + e.getMessage());
            } catch (RuntimeException e) {
                WireLog.error("UDP relay bug", e); // never let one bad packet stop the relay
            }
        }
    }

    void handle(DatagramPacket packet) throws IOException {
        InetSocketAddress from = (InetSocketAddress) packet.getSocketAddress();
        String peer = from.getAddress().getHostAddress() + ":" + from.getPort();
        int len = packet.getLength();
        String text = new String(packet.getData(), packet.getOffset(), len, StandardCharsets.UTF_8);

        if (len > Protocol.MAX_DATAGRAM_BYTES) {
            drop(peer, text, len, "bigger than " + Protocol.MAX_DATAGRAM_BYTES + " bytes");
            return;
        }
        String[] f = text.split("\\|", -1);
        String type = f[0];

        if (type.equals("REGISTER") && f.length == 3) {
            Long callId = id(f[1]);
            String user = callId == null ? null : calls.register(callId, f[2], from);
            if (user == null) {
                drop(peer, text, len, "unknown call or wrong token");
                return;
            }
            WireLog.udp(true, peer, user, text, len);
            send("REGISTER_OK|" + callId, from, user);
        } else if (type.equals("MEDIA") && f.length == 9) {
            Long callId = id(f[1]);
            if (callId == null || !validMedia(f)) {
                drop(peer, text, len, "bad MEDIA fields");
                return;
            }
            CallManager.Route route = calls.relayTarget(callId, f[2], from);
            if (route == null) {
                drop(peer, text, len, "wrong token / address or call ended"); // E9
                return;
            }
            WireLog.udp(true, peer, route.from(), text, len);
            // forward the SAME bytes, unchanged: the relay does not decode media
            DatagramPacket out = new DatagramPacket(packet.getData(), packet.getOffset(), len, route.to());
            socket.send(out);
            WireLog.udp(false, route.to().getAddress().getHostAddress() + ":" + route.to().getPort(),
                    "relay", text, len);
        } else {
            drop(peer, text, len, "unknown type or wrong field count");
        }
    }

    /** kind AUDIO|VIDEO; seq, timestamp >= 0; 1 <= part <= totalParts; payload not empty. */
    private static boolean validMedia(String[] f) {
        if (!f[3].equals("AUDIO") && !f[3].equals("VIDEO")) return false;
        Long seq = id(f[4]);
        Long ts = id(f[5]);
        Long part = id(f[6]);
        Long total = id(f[7]);
        return seq != null && ts != null && part != null && total != null
                && part >= 1 && part <= total && !f[8].isEmpty();
    }

    /** Non-negative integer, or null. */
    private static Long id(String s) {
        if (s.isEmpty() || s.length() > 18) return null;
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) return null;
        }
        return Long.parseLong(s);
    }

    private void send(String text, InetSocketAddress to, String user) throws IOException {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(b, b.length, to)); // one call = one datagram, no flush needed
        WireLog.udp(false, to.getAddress().getHostAddress() + ":" + to.getPort(), user, text, b.length);
    }

    private static void drop(String peer, String text, int len, String why) {
        String shown = text.length() > 100 ? text.substring(0, 100) + "..." : text;
        WireLog.udp(true, peer, "-", shown + "   -> DROPPED: " + why, len); // logged, never answered
    }

    /** The bound port (tests bind port 0 = any free port). */
    public int localPort() {
        return socket.getLocalPort();
    }

    public void close() {
        socket.close(); // also wakes up the thread blocked in receive()
    }
}
