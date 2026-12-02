package vn.hust.taskmanager.common;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Prints every message that crosses a socket, on the terminal (and the server also
 * appends to logs/server.log). This is what the lecturer watches during the review,
 * so the format must stay stable and readable.
 *
 * Format (one line per event, time with milliseconds):
 * <pre>
 * 10:15:02.481 [TCP] 192.168.1.12:53122 alice    &lt;&lt; REQ|5|CREATE_PROJECT|xJDhu5Mgw6Fu|   {name="Đồ án", description=""}
 * 10:15:02.493 [TCP] 192.168.1.12:53122 alice    &gt;&gt; RES|5|OK|3
 * 10:15:02.494 [TCP] 192.168.1.20:50410 bob      &gt;&gt; EVT|MEMBER_JOINED|3|bob
 * 10:15:09.003 [UDP] 192.168.1.12:61001 alice    &lt;&lt; MEDIA|7|...|VIDEO|120|...  (1180 bytes)
 * 10:14:58.100 [SOCK] ServerSocket bound to 0.0.0.0:5000, waiting in accept()
 * 10:15:00.220 [SOCK] accept() -> new connection 192.168.1.12:53122, thread client-1
 * 10:15:07.010 [CALL] call 7 RINGING alice -&gt; bob
 * </pre>
 * Direction is always from the point of view of the program that prints:
 *   "&lt;&lt;" = received from the socket, "&gt;&gt;" = written to the socket.
 * Decoding rules for REQ lines (use {@link Command#params()} / {@link FieldType}):
 *   B64_TEXT / B64_LONG_TEXT / FILE_NAME -> show decoded text in {...}; PASSWORD -> *** (also in the raw line);
 *   B64_BYTES -> "(65536 bytes)".
 * Long lines are cut to 200 characters with "...(N chars)".
 *
 * Heartbeat lines (REQ|n|PING and RES|n|OK|PONG, every 15 s per client) are NOT printed,
 * so they do not bury the interesting lines. To show them (e.g. to demo UC-03), start the
 * program with the environment variable WIRELOG_PING=1:
 *   WIRELOG_PING=1 ./scripts/run-server.sh
 *
 * Thread-safe: every public method ends in one synchronized write, so lines from
 * several client threads never mix.
 */
public final class WireLog {
    static final int MAX_SHOWN_CHARS = 200;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");

    private static BufferedWriter file; // null = terminal only
    /** Print PING / PONG lines too (environment variable WIRELOG_PING=1). */
    private static final boolean SHOW_HEARTBEAT = "1".equals(System.getenv("WIRELOG_PING"));
    private static final java.util.regex.Pattern HEARTBEAT =
            java.util.regex.Pattern.compile("REQ\\|\\d+\\|PING|RES\\|\\d+\\|OK\\|PONG");

    private WireLog() {}

    /** A line read from a TCP socket. peer = "ip:port", user = username or "-" before login. */
    public static void received(String peer, String user, String line) {
        if (hidden(line)) return;
        print("[TCP] " + who(peer, user) + " << " + describeTcp(line));
    }

    /** A line written to a TCP socket. */
    public static void sent(String peer, String user, String line) {
        if (hidden(line)) return;
        print("[TCP] " + who(peer, user) + " >> " + describeTcp(line));
    }

    /** A UDP datagram received or sent (incoming = true for "&lt;&lt;"). */
    public static void udp(boolean incoming, String peer, String user, String datagram, int bytes) {
        print("[UDP] " + who(peer, user) + (incoming ? " << " : " >> ")
                + cut(datagram) + "  (" + bytes + " bytes)");
    }

    /** Socket life-cycle: bind, accept, connect, close, timeout, reconnect... */
    public static void socket(String text) {
        print("[SOCK] " + text);
    }

    /** Call state changes (UC-18): RINGING, ACTIVE, removed, ended on this client. */
    public static void call(String text) {
        print("[CALL] " + text);
    }

    /**
     * Unexpected failure (bug, database, disk): one "[ERROR]" line plus the stack trace,
     * on the terminal AND in the log file. Never sent to the client.
     */
    public static void error(String text, Throwable cause) {
        java.io.StringWriter trace = new java.io.StringWriter();
        cause.printStackTrace(new java.io.PrintWriter(trace));
        print("[ERROR] " + text + System.lineSeparator() + trace.toString().stripTrailing());
    }

    /** Also append every log line to this file (server uses logs/server.log). */
    public static synchronized void alsoWriteTo(Path path) {
        try {
            if (path.getParent() != null) Files.createDirectories(path.getParent());
            file = Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("WireLog: cannot open " + path + ": " + e.getMessage());
        }
    }

    // ---- formatting (package-private so WireLogTest can check it without the clock) ----

    /** Raw line (passwords masked, cut to 200 chars) + decoded B64 fields of a REQ. */
    static String describeTcp(String line) {
        if (line == null) return "(null)";
        List<String> parts = Arrays.asList(line.split("\\|", -1));
        Command cmd = requestCommand(parts);
        if (cmd == null) {
            return cut(line); // RES, EVT, or a broken line: print as it is
        }

        List<String> raw = new ArrayList<>(parts);
        List<String> decoded = new ArrayList<>();
        for (int i = 0; i < cmd.params().size(); i++) {
            Command.Param param = cmd.params().get(i);
            String value = parts.get(3 + i);
            switch (param.type()) {
                case PASSWORD -> {
                    raw.set(3 + i, "***"); // Base64URL is NOT encryption, never print it
                    decoded.add(param.name() + "=***");
                }
                case B64_TEXT, B64_LONG_TEXT, FILE_NAME -> decoded.add(param.name() + "=" + decodeForLog(value));
                case B64_BYTES -> decoded.add(param.name() + "=(" + bytesLength(value) + " bytes)");
                default -> { /* plain fields are already readable in the raw line */ }
            }
        }
        String text = cut(String.join("|", raw));
        return decoded.isEmpty() ? text : text + "   {" + String.join(", ", decoded) + "}";
    }

    /** The Command of a well-formed REQ line with the right field count, else null. */
    private static Command requestCommand(List<String> parts) {
        if (parts.size() < 3 || !Protocol.REQ.equals(parts.get(0))) return null;
        Command cmd = Command.fromWire(parts.get(2));
        if (cmd == null || parts.size() != cmd.fieldCount()) return null;
        return cmd;
    }

    private static String decodeForLog(String b64) {
        try {
            return "\"" + Base64Url.decodeText(b64) + "\"";
        } catch (ProtocolException e) {
            return "<bad Base64URL>";
        }
    }

    private static String bytesLength(String b64) {
        try {
            return Integer.toString(Base64Url.decodeBytes(b64).length);
        } catch (ProtocolException e) {
            return "bad Base64URL";
        }
    }

    /** True for a heartbeat line: REQ|n|PING or RES|n|OK|PONG (nothing else, not an ERROR). */
    static boolean isHeartbeat(String line) {
        return line != null && HEARTBEAT.matcher(line).matches();
    }

    private static boolean hidden(String line) {
        return !SHOW_HEARTBEAT && isHeartbeat(line);
    }

    /** Cuts text to 200 characters + "...(N chars)". */
    public static String cut(String text) {
        if (text.length() <= MAX_SHOWN_CHARS) return text;
        return text.substring(0, MAX_SHOWN_CHARS) + "...(" + text.length() + " chars)";
    }

    private static String who(String peer, String user) {
        return String.format("%s %-8s", peer, user == null ? "-" : user);
    }

    private static synchronized void print(String body) {
        String out = LocalTime.now().format(TIME) + " " + body;
        System.out.println(out);
        if (file != null) {
            try {
                file.write(out);
                file.newLine();
                file.flush(); // flush every line so the log survives a crash
            } catch (IOException e) {
                System.err.println("WireLog: write failed: " + e.getMessage());
            }
        }
    }
}
