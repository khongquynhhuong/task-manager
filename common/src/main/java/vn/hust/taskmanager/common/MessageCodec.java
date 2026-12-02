package vn.hust.taskmanager.common;

import java.util.List;

/**
 * Turns a line into a {@link Message} and back (section 10 + 12).
 *
 *  - parse():  split at EVERY '|' and keep empty fields ("a||b" -> ["a", "", "b"]),
 *              check field 0 is REQ/RES/EVT and the requestId is a positive integer.
 *              Anything else -> ProtocolException(MALFORMED_MESSAGE).
 *  - request()/ok()/error()/event(): build a line WITHOUT the trailing LF
 *              (the socket writer adds it).
 *  - list helpers for "OK|count|item|item" where an item's sub-fields are joined by ','.
 *
 * STEP 02 - implement + unit tests (empty optional field, trailing empty field,
 * wrong type, requestId 0 / negative / text, list with 0 items).
 */
public final class MessageCodec {
    private MessageCodec() {}

    public static Message parse(String line) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** REQ|requestId|COMMAND|f1|f2... */
    public static String request(long requestId, Command command, String... fields) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** RES|requestId|OK|f1|f2... */
    public static String ok(long requestId, List<String> fields) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** RES|requestId|ERROR|code|b64(message) */
    public static String error(long requestId, ErrorCode code, String message) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** EVT|NAME|f1|f2... */
    public static String event(String name, String... fields) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }

    /** Joins the sub-fields of one list item with ','. */
    public static String item(String... subFields) {
        throw new UnsupportedOperationException("TODO STEP 02");
    }
}
