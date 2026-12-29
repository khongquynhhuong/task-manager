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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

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
 * program with the environment variable WIRELOG_PING=1 (it also shows how connections that
 * are not logged in end: close, idle 45 s... hidden by default; accept and connect are always shown):
 *   WIRELOG_PING=1 ./scripts/run-server.sh
 *
 * Thread-safe and never blocking: a caller only stamps the time and puts the line in a queue;
 * ONE "wirelog" thread writes the queue to the terminal (and the file), in order, so lines
 * from several threads never mix. Writing to the terminal can block when it shows the text
 * more slowly than it comes (a video call logs every datagram); before, that blocked every
 * thread that logged, the JavaFX thread too, and the window froze while the terminal went on
 * printing. If the queue is full, lines are dropped and a "[LOG] ... not shown" line says how many.
 */
public final class WireLog {
    static final int MAX_SHOWN_CHARS = 200;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    /** About 15 MB of log lines waiting for a slow terminal. */
    private static final int QUEUE_CAPACITY = 50_000;

    private static final BlockingQueue<String> QUEUE = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private static final AtomicLong ACCEPTED = new AtomicLong();  // lines put in the queue
    private static final AtomicLong WRITTEN = new AtomicLong();   // lines written by the writer thread
    private static final AtomicLong DROPPED = new AtomicLong();   // lines lost because the queue was full
    private static Thread writer;                                 // started by the first line

    private static volatile BufferedWriter file; // null = terminal only
    /** Print PING / PONG and the end of connections before login too (environment variable WIRELOG_PING=1). */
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

    /**
     * End of ONE client connection (close, idle, read error). user = username or "-" before login.
     * Before login the line is printed only with WIRELOG_PING=1, like the heartbeat.
     */
    public static void socket(String user, String text) {
        if (!SHOW_HEARTBEAT && (user == null || "-".equals(user))) return;
        socket(text);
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

    /**
     * Waits (at most 2 s) until every line logged so far is written. Used at exit and by the
     * tests; normal code never needs it.
     */
    public static void flush() {
        long target = ACCEPTED.get();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (WRITTEN.get() < target && System.nanoTime() < deadline) {
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    // ---- formatting (package-private so WireLogTest can check it without the clock) ----

    /** Raw line (passwords masked, cut to 200 chars) + decoded B64 fields of a REQ. */
    public static String describeTcp(String line) {
        if (line == null) return "(null)";
        List<String> parts = Arrays.asList(line.split("\\|", -1));
        Command cmd = requestCommand(parts);
        if (cmd == null) {
            return cut(maskPasswords(parts, line)); // RES, EVT, or a broken line: print as it is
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

    /**
     * A REGISTER / LOGIN line with the wrong number of fields (or typed in lower case) still
     * carries a password: hide every field from the password's place to the end.
     */
    private static String maskPasswords(List<String> parts, String line) {
        if (parts.size() < 3 || !Protocol.REQ.equals(parts.get(0))) return line;
        Command cmd = Command.fromWire(parts.get(2).toUpperCase(java.util.Locale.ROOT));
        if (cmd == null) return line;
        for (int i = 0; i < cmd.params().size(); i++) {
            if (cmd.params().get(i).type() != FieldType.PASSWORD) continue;
            List<String> masked = new ArrayList<>(parts);
            for (int j = 3 + i; j < masked.size(); j++) masked.set(j, "***");
            return String.join("|", masked);
        }
        return line;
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

    /**
     * Stamps the time and queues the line; never waits for the terminal. synchronized only
     * keeps the time order equal to the queue order (offer() itself never blocks).
     */
    private static synchronized void print(String body) {
        if (writer == null) startWriter();
        String out = LocalTime.now().format(TIME) + " " + body;
        if (QUEUE.offer(out)) {
            ACCEPTED.incrementAndGet();
        } else {
            DROPPED.incrementAndGet(); // terminal far behind: drop rather than freeze the caller
        }
    }

    private static void startWriter() {
        writer = new Thread(WireLog::writeLoop, "wirelog");
        writer.setDaemon(true); // does not keep the program alive
        writer.start();
        // at exit (window closed, Ctrl+C) write what is still queued
        Runtime.getRuntime().addShutdownHook(new Thread(WireLog::flush, "wirelog-flush"));
    }

    /** The only thread that writes to the terminal and the file, so it alone may block. */
    private static void writeLoop() {
        while (true) {
            String line;
            try {
                line = QUEUE.take();
            } catch (InterruptedException e) {
                return;
            }
            long dropped = DROPPED.getAndSet(0);
            if (dropped > 0) {
                write(LocalTime.now().format(TIME) + " [LOG] " + dropped
                        + " line(s) not shown: the terminal could not keep up");
            }
            write(line);
            WRITTEN.incrementAndGet();
        }
    }

    private static void write(String line) {
        System.out.println(line);
        BufferedWriter f = file;
        if (f != null) {
            try {
                f.write(line);
                f.newLine();
                f.flush(); // flush every line so the log survives a crash
            } catch (IOException e) {
                System.err.println("WireLog: write failed: " + e.getMessage());
            }
        }
    }
}
