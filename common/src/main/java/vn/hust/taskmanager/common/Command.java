package vn.hust.taskmanager.common;

import java.util.List;

/**
 * Every TCP command of the protocol (section 11 catalogue + section 14 per use case).
 *
 * Each constant knows:
 *  - which session state it needs (LOGGED_OUT, LOGGED_IN or ANY)  -> 14.0 step 2
 *  - its parameter list with the section 12 rule of each field     -> 14.0 step 3
 * The total field count of the line = 3 + parameters.size()  (REQ|id|COMMAND|...).
 *
 * Parameters and rules come from the "Request" block and field table of each use case
 * in docs/DESIGN.md. A text field with min 0 is optional (may be empty on the wire).
 * Business rules (membership, owner, existence, 601 too large, 602 chunk range,
 * totalChunks = ceil(fileSize / 65536)...) do NOT go here: they belong to the handlers.
 */
public enum Command {
    // UC-01..03 account & session
    REGISTER(State.LOGGED_OUT,
            username("username"),
            password("password", 8, 64),
            shortText("displayName", 1, 50)),
    LOGIN(State.LOGGED_OUT,
            username("username"),
            password("password", 1, 64)),       // UC-02: length rule not re-checked
    PING(State.ANY),
    LOGOUT(State.LOGGED_IN),

    // UC-04..08 projects & members
    GET_PROJECTS(State.LOGGED_IN),
    CREATE_PROJECT(State.LOGGED_IN,
            shortText("name", 1, 100),
            longText("description", 0, 1000)),
    GET_MEMBERS(State.LOGGED_IN,
            id("projectId")),
    INVITE_MEMBER(State.LOGGED_IN,
            id("projectId"),
            username("username")),
    RESPOND_INVITE(State.LOGGED_IN,
            id("invitationId"),
            oneOf("decision", "ACCEPT", "DECLINE")),

    // UC-09..14 tasks & comments
    CREATE_TASK(State.LOGGED_IN,
            id("projectId"),
            shortText("title", 1, 200),
            longText("description", 0, 2000),
            date("startDate"),
            date("dueDate")),                   // startDate <= dueDate: checked by the Dispatcher
    ASSIGN_TASK(State.LOGGED_IN,
            id("taskId"),
            username("username")),
    GET_TASKS(State.LOGGED_IN,
            id("projectId")),
    GET_TASK_DESCRIPTION(State.LOGGED_IN,       // UC-12: loaded when a task is opened
            id("taskId")),
    GET_COMMENTS(State.LOGGED_IN,
            id("taskId")),
    GET_ATTACHMENTS(State.LOGGED_IN,
            id("taskId")),
    UPDATE_TASK_STATUS(State.LOGGED_IN,
            id("taskId"),
            oneOf("status", "NOT_STARTED", "IN_PROGRESS", "COMPLETED")),
    ADD_COMMENT(State.LOGGED_IN,
            id("taskId"),
            longText("content", 1, 2000)),

    // UC-15..16 files
    UPLOAD_START(State.LOGGED_IN,
            id("taskId"),
            fileName("fileName"),
            integer("fileSize", 1, Long.MAX_VALUE),     // > 10 MB is 601, checked by the handler
            integer("totalChunks", 1, Long.MAX_VALUE)), // = ceil(fileSize / 65536), checked by the handler
    UPLOAD_CHUNK(State.LOGGED_IN,
            id("uploadId"),
            integer("chunkIndex", 0, Long.MAX_VALUE),   // < totalChunks is 602, checked by the handler
            bytes("data")),
    UPLOAD_END(State.LOGGED_IN,
            id("uploadId"),
            sha256("sha256Hex")),
    UPLOAD_ABORT(State.LOGGED_IN,
            id("uploadId")),
    DOWNLOAD_START(State.LOGGED_IN,
            id("fileId")),
    DOWNLOAD_CHUNK(State.LOGGED_IN,
            id("fileId"),
            integer("chunkIndex", 0, Long.MAX_VALUE)),
    DELETE_ATTACHMENT(State.LOGGED_IN,               // UC-20 Delete File
            id("fileId")),

    // UC-17..18 chat & calls
    SEND_CHAT(State.LOGGED_IN,
            id("projectId"),
            longText("content", 1, 2000)),
    GET_CHAT_HISTORY(State.LOGGED_IN,
            id("projectId"),
            integer("beforeMessageId", 0, Long.MAX_VALUE),
            integer("limit", 1, 100)),
    CALL_INVITE(State.LOGGED_IN,
            id("projectId"),
            username("calleeUsername")),
    CALL_RESPOND(State.LOGGED_IN,
            id("callId"),
            oneOf("decision", "ACCEPT", "REJECT")),
    CALL_END(State.LOGGED_IN,
            id("callId"),
            oneOf("reason", "HANG_UP", "MEDIA_FAILED")),
    CALL_MEDIA_STATE(State.LOGGED_IN,                // UC-18 A5: mute / camera on-off
            id("callId"),
            oneOf("kind", "AUDIO", "VIDEO"),
            oneOf("state", "ON", "OFF"));

    /** Session state a command needs (14.0 step 2). */
    public enum State { LOGGED_OUT, LOGGED_IN, ANY }

    /**
     * One parameter of a request with its section 12 rule.
     * min/max = length (text, password) or value range (INT); unused for other types.
     * allowed = the exact values of an ENUM; empty for other types.
     */
    public record Param(String name, FieldType type, boolean required,
                        long min, long max, List<String> allowed) {
        public Param {
            allowed = List.copyOf(allowed);
        }
    }

    private final State state;
    private final List<Param> params;

    Command(State state, Param... params) {
        this.state = state;
        this.params = List.of(params);
    }

    public State state() {
        return state;
    }

    public List<Param> params() {
        return params;
    }

    /** Number of fields in the whole line: REQ|id|COMMAND + parameters. */
    public int fieldCount() {
        return 3 + params.size();
    }

    /** Looks up a command by its wire name; returns null if unknown (-> ERROR 103). */
    public static Command fromWire(String name) {
        for (Command c : values()) {
            if (c.name().equals(name)) return c;
        }
        return null;
    }

    // ---- one helper per kind of field, so the table above reads like DESIGN.md ----

    private static Param plain(String name, FieldType type) {
        return new Param(name, type, true, 0, 0, List.of());
    }

    static Param username(String name) {
        return plain(name, FieldType.USERNAME);
    }

    static Param id(String name) {
        return plain(name, FieldType.ID);
    }

    static Param date(String name) {
        return plain(name, FieldType.DATE);
    }

    static Param sha256(String name) {
        return plain(name, FieldType.SHA256);
    }

    static Param fileName(String name) {
        return plain(name, FieldType.FILE_NAME);
    }

    static Param bytes(String name) {
        return plain(name, FieldType.B64_BYTES);
    }

    static Param integer(String name, long min, long max) {
        return new Param(name, FieldType.INT, true, min, max, List.of());
    }

    static Param oneOf(String name, String... values) {
        return new Param(name, FieldType.ENUM, true, 0, 0, List.of(values));
    }

    static Param password(String name, int min, int max) {
        return new Param(name, FieldType.PASSWORD, true, min, max, List.of());
    }

    /** Short text; min 0 = optional field. */
    static Param shortText(String name, int min, int max) {
        return new Param(name, FieldType.B64_TEXT, min > 0, min, max, List.of());
    }

    /** Long text (line breaks allowed); min 0 = optional field. */
    static Param longText(String name, int min, int max) {
        return new Param(name, FieldType.B64_LONG_TEXT, min > 0, min, max, List.of());
    }
}
