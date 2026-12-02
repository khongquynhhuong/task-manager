package vn.hust.taskmanager.common;

import java.util.List;

/**
 * Every TCP command of the protocol (section 11 catalogue + section 14 per use case).
 *
 * Each constant knows:
 *  - which session state it needs (LOGGED_OUT, LOGGED_IN or ANY)  -> 14.0 step 2
 *  - its parameter list (name, type, required)                    -> 14.0 step 3
 * The total field count of the line = 3 + parameters.size()  (REQ|id|COMMAND|...).
 *
 * Parameters come from the "Request" block and field table of each use case in docs/DESIGN.md.
 * optional(...) = the field may be empty on the wire ("...|abc||2026-12-15").
 * Business rules (membership, owner, existence...) do NOT go here: they belong to the handlers.
 */
public enum Command {
    // UC-01..03 account & session
    REGISTER(State.LOGGED_OUT,
            p("username", FieldType.USERNAME),
            p("password", FieldType.PASSWORD),
            p("displayName", FieldType.B64_TEXT)),
    LOGIN(State.LOGGED_OUT,
            p("username", FieldType.USERNAME),
            p("password", FieldType.PASSWORD)),
    PING(State.ANY),
    LOGOUT(State.LOGGED_IN),

    // UC-04..08 projects & members
    GET_PROJECTS(State.LOGGED_IN),
    CREATE_PROJECT(State.LOGGED_IN,
            p("name", FieldType.B64_TEXT),
            optional("description", FieldType.B64_TEXT)),
    GET_MEMBERS(State.LOGGED_IN,
            p("projectId", FieldType.ID)),
    INVITE_MEMBER(State.LOGGED_IN,
            p("projectId", FieldType.ID),
            p("username", FieldType.USERNAME)),
    RESPOND_INVITE(State.LOGGED_IN,
            p("invitationId", FieldType.ID),
            p("decision", FieldType.ENUM)),

    // UC-09..14 tasks & comments
    CREATE_TASK(State.LOGGED_IN,
            p("projectId", FieldType.ID),
            p("title", FieldType.B64_TEXT),
            optional("description", FieldType.B64_TEXT),
            p("startDate", FieldType.DATE),
            p("dueDate", FieldType.DATE)),
    ASSIGN_TASK(State.LOGGED_IN,
            p("taskId", FieldType.ID),
            p("username", FieldType.USERNAME)),
    GET_TASKS(State.LOGGED_IN,
            p("projectId", FieldType.ID)),
    GET_COMMENTS(State.LOGGED_IN,
            p("taskId", FieldType.ID)),
    GET_ATTACHMENTS(State.LOGGED_IN,
            p("taskId", FieldType.ID)),
    UPDATE_TASK_STATUS(State.LOGGED_IN,
            p("taskId", FieldType.ID),
            p("status", FieldType.ENUM)),
    ADD_COMMENT(State.LOGGED_IN,
            p("taskId", FieldType.ID),
            p("content", FieldType.B64_TEXT)),

    // UC-15..16 files
    UPLOAD_START(State.LOGGED_IN,
            p("taskId", FieldType.ID),
            p("fileName", FieldType.B64_TEXT),
            p("fileSize", FieldType.INT),
            p("totalChunks", FieldType.INT)),
    UPLOAD_CHUNK(State.LOGGED_IN,
            p("uploadId", FieldType.ID),
            p("chunkIndex", FieldType.INT),
            p("data", FieldType.B64_BYTES)),
    UPLOAD_END(State.LOGGED_IN,
            p("uploadId", FieldType.ID),
            p("sha256Hex", FieldType.SHA256)),
    UPLOAD_ABORT(State.LOGGED_IN,
            p("uploadId", FieldType.ID)),
    DOWNLOAD_START(State.LOGGED_IN,
            p("fileId", FieldType.ID)),
    DOWNLOAD_CHUNK(State.LOGGED_IN,
            p("fileId", FieldType.ID),
            p("chunkIndex", FieldType.INT)),

    // UC-17..18 chat & calls
    SEND_CHAT(State.LOGGED_IN,
            p("projectId", FieldType.ID),
            p("content", FieldType.B64_TEXT)),
    GET_CHAT_HISTORY(State.LOGGED_IN,
            p("projectId", FieldType.ID),
            p("beforeMessageId", FieldType.INT),
            p("limit", FieldType.INT)),
    CALL_INVITE(State.LOGGED_IN,
            p("projectId", FieldType.ID),
            p("calleeUsername", FieldType.USERNAME)),
    CALL_RESPOND(State.LOGGED_IN,
            p("callId", FieldType.ID),
            p("decision", FieldType.ENUM)),
    CALL_END(State.LOGGED_IN,
            p("callId", FieldType.ID),
            p("reason", FieldType.ENUM));

    /** Session state a command needs (14.0 step 2). */
    public enum State { LOGGED_OUT, LOGGED_IN, ANY }

    /** One parameter of a request. */
    public record Param(String name, FieldType type, boolean required) {}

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

    static Param p(String name, FieldType type) {
        return new Param(name, type, true);
    }

    static Param optional(String name, FieldType type) {
        return new Param(name, type, false);
    }
}
