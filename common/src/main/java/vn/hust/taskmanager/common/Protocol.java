package vn.hust.taskmanager.common;

/**
 * Fixed numbers of the Task Management Protocol.
 * Every value here comes from docs/DESIGN.md (sections 9, 10, 12 and 14.0).
 * Change a value only if DESIGN.md changes first.
 */
public final class Protocol {
    private Protocol() {}

    // ---- Message types (first field of every TCP line) ----
    public static final String REQ = "REQ";
    public static final String RES = "RES";
    public static final String EVT = "EVT";
    public static final String OK = "OK";
    public static final String ERROR = "ERROR";

    /** Field separator inside one line. */
    public static final char SEPARATOR = '|';
    /** Sub-field separator inside one list item (Base64URL never contains a comma). */
    public static final char ITEM_SEPARATOR = ',';
    /** Message boundary: one message per line, terminated by LF. */
    public static final char LINE_END = '\n';
    /** Written in a field that has no value (e.g. task not assigned). */
    public static final String NO_VALUE = "-";

    // ---- Default ports (server can override with --tcp-port / --udp-port) ----
    public static final int DEFAULT_TCP_PORT = 5000;
    public static final int DEFAULT_UDP_PORT = 5001;

    // ---- Limits ----
    /** Longest line the SERVER accepts (bytes, UTF-8, without the LF). Longer -> ERROR 100 + close. */
    public static final int MAX_REQUEST_LINE_BYTES = 128 * 1024;
    /** Raw bytes per file chunk before Base64URL. */
    public static final int CHUNK_SIZE = 64 * 1024;
    /** Largest file that can be attached (10 MB). */
    public static final long MAX_FILE_SIZE = 10L * 1024 * 1024;
    /** Largest UDP datagram we send. */
    public static final int MAX_DATAGRAM_BYTES = 1200;

    // ---- Timers (milliseconds) ----
    public static final long PING_INTERVAL_MS = 15_000;
    public static final long SERVER_IDLE_TIMEOUT_MS = 45_000;
    public static final long CLIENT_REQUEST_TIMEOUT_MS = 10_000;
    public static final long RECONNECT_INTERVAL_MS = 3_000;
    public static final int RECONNECT_MAX_TRIES = 10;
    public static final long UPLOAD_IDLE_TIMEOUT_MS = 60_000;
    public static final long CALL_RING_TIMEOUT_MS = 30_000;
    public static final long UDP_REGISTER_RETRY_MS = 1_000;
    public static final int UDP_REGISTER_MAX_TRIES = 5;
}
