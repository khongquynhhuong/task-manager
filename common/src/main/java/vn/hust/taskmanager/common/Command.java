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
 * STEP 02 - fill in the parameters of every command from the "Request" block and
 * the field table of its use case in docs/DESIGN.md. PING and REGISTER are done as examples.
 * Business rules (membership, owner, existence...) do NOT go here: they belong to the handlers.
 */
public enum Command {
    // UC-01..03 account & session
    REGISTER(State.LOGGED_OUT,
            p("username", FieldType.USERNAME),
            p("password", FieldType.PASSWORD),
            p("displayName", FieldType.B64_TEXT)),
    LOGIN(State.LOGGED_OUT /* TODO STEP 02: parameters */),
    PING(State.ANY),
    LOGOUT(State.LOGGED_IN),

    // UC-04..08 projects & members
    GET_PROJECTS(State.LOGGED_IN /* TODO STEP 02 */),
    CREATE_PROJECT(State.LOGGED_IN /* TODO STEP 02 */),
    GET_MEMBERS(State.LOGGED_IN /* TODO STEP 02 */),
    INVITE_MEMBER(State.LOGGED_IN /* TODO STEP 02 */),
    RESPOND_INVITE(State.LOGGED_IN /* TODO STEP 02 */),

    // UC-09..14 tasks & comments
    CREATE_TASK(State.LOGGED_IN /* TODO STEP 02 */),
    ASSIGN_TASK(State.LOGGED_IN /* TODO STEP 02 */),
    GET_TASKS(State.LOGGED_IN /* TODO STEP 02 */),
    GET_COMMENTS(State.LOGGED_IN /* TODO STEP 02 */),
    GET_ATTACHMENTS(State.LOGGED_IN /* TODO STEP 02 */),
    UPDATE_TASK_STATUS(State.LOGGED_IN /* TODO STEP 02 */),
    ADD_COMMENT(State.LOGGED_IN /* TODO STEP 02 */),

    // UC-15..16 files
    UPLOAD_START(State.LOGGED_IN /* TODO STEP 02 */),
    UPLOAD_CHUNK(State.LOGGED_IN /* TODO STEP 02 */),
    UPLOAD_END(State.LOGGED_IN /* TODO STEP 02 */),
    UPLOAD_ABORT(State.LOGGED_IN /* TODO STEP 02 */),
    DOWNLOAD_START(State.LOGGED_IN /* TODO STEP 02 */),
    DOWNLOAD_CHUNK(State.LOGGED_IN /* TODO STEP 02 */),

    // UC-17..18 chat & calls
    SEND_CHAT(State.LOGGED_IN /* TODO STEP 02 */),
    GET_CHAT_HISTORY(State.LOGGED_IN /* TODO STEP 02 */),
    CALL_INVITE(State.LOGGED_IN /* TODO STEP 02 */),
    CALL_RESPOND(State.LOGGED_IN /* TODO STEP 02 */),
    CALL_END(State.LOGGED_IN /* TODO STEP 02 */);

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
