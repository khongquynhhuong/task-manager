package vn.hust.taskmanager.common;

/**
 * Prints every message that crosses a socket, on the terminal (and the server also
 * appends to logs/server.log). This is what the lecturer watches during the review,
 * so the format must stay stable and readable.
 *
 * Format (one line per event, time with milliseconds):
 * <pre>
 * 10:15:02.481 [TCP] 192.168.1.12:53122 alice    &lt;&lt; REQ|5|CREATE_PROJECT|xJDhu5Mgw6Fu|       {name="Đồ án", description=""}
 * 10:15:02.493 [TCP] 192.168.1.12:53122 alice    &gt;&gt; RES|5|OK|3
 * 10:15:02.494 [TCP] 192.168.1.20:50410 bob      &gt;&gt; EVT|MEMBER_JOINED|3|bob
 * 10:15:09.003 [UDP] 192.168.1.12:61001 alice    &lt;&lt; MEDIA|7|...|VIDEO|120|...  (1180 bytes)
 * 10:14:58.100 [SOCK] ServerSocket bound to 0.0.0.0:5000, waiting in accept()
 * 10:15:00.220 [SOCK] accept() -> new connection 192.168.1.12:53122, thread client-1
 * </pre>
 * Direction is always from the point of view of the program that prints:
 *   "&lt;&lt;" = received from the socket, "&gt;&gt;" = written to the socket.
 * Decoding rules (use {@link Command#params()} / {@link FieldType}):
 *   B64_TEXT -> show decoded text in {...}; PASSWORD -> ***; B64_BYTES -> "(65536 bytes)".
 * Long lines are cut to 200 characters with "...(N chars)".
 *
 * STEP 02 - implement. Keep it thread-safe (several client threads log at once).
 */
public final class WireLog {
    private WireLog() {}

    /** A line read from a TCP socket. peer = "ip:port", user = username or "-" before login. */
    public static void received(String peer, String user, String line) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** A line written to a TCP socket. */
    public static void sent(String peer, String user, String line) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** A UDP datagram received or sent (incoming = true for "&lt;&lt;"). */
    public static void udp(boolean incoming, String peer, String user, String datagram, int bytes) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** Socket life-cycle: bind, accept, connect, close, timeout, reconnect... */
    public static void socket(String text) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** Also append every log line to this file (server uses logs/server.log). */
    public static void alsoWriteTo(java.nio.file.Path file) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }
}
