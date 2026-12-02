package vn.hust.taskmanager.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Turns a line into a {@link Message} and back (section 10 + 12).
 *
 *  - parse():  split at EVERY '|' and keep empty fields ("a||b" -> ["a", "", "b"]),
 *              check field 0 is REQ/RES/EVT and the requestId is a valid integer.
 *              Anything else -> ProtocolException(MALFORMED_MESSAGE).
 *  - request()/ok()/error()/event(): build a line WITHOUT the trailing LF
 *              (the socket writer adds it).
 *  - list helpers for "OK|count|item|item" where an item's sub-fields are joined by ','.
 *
 * parse() only checks the frame. Unknown command (103), field count per command (100)
 * and field rules (101/102) are checked later by the server's Dispatcher (14.0).
 */
public final class MessageCodec {
    /** Positive integer, no sign, no leading zero. */
    private static final Pattern POSITIVE = Pattern.compile("^[1-9][0-9]*$");

    private MessageCodec() {}

    public static Message parse(String line) throws ProtocolException {
        if (line == null || line.isEmpty()) {
            throw malformed("empty line");
        }
        // limit -1 keeps trailing empty fields: "REQ|1|CREATE_PROJECT|bmFtZQ|" -> 4 parts + ""
        List<String> parts = Arrays.asList(line.split("\\|", -1));

        switch (parts.get(0)) {
            case Protocol.REQ -> {
                if (parts.size() < 3) throw malformed("REQ needs REQ|requestId|COMMAND");
                long id = parseRequestId(parts.get(1), false);
                return new Message(Message.Type.REQ, id, parts.get(2), parts.subList(3, parts.size()));
            }
            case Protocol.RES -> {
                if (parts.size() < 3) throw malformed("RES needs RES|requestId|OK or ERROR");
                String head = parts.get(2);
                // requestId 0 is allowed only for an ERROR to a line whose id could not be read
                long id = parseRequestId(parts.get(1), Protocol.ERROR.equals(head));
                if (Protocol.ERROR.equals(head)) {
                    if (parts.size() != 5) throw malformed("ERROR needs RES|requestId|ERROR|code|message");
                } else if (!Protocol.OK.equals(head)) {
                    throw malformed("RES head must be OK or ERROR");
                }
                return new Message(Message.Type.RES, id, head, parts.subList(3, parts.size()));
            }
            case Protocol.EVT -> {
                if (parts.size() < 2 || parts.get(1).isEmpty()) throw malformed("EVT needs EVT|EVENT_NAME");
                return new Message(Message.Type.EVT, 0, parts.get(1), parts.subList(2, parts.size()));
            }
            default -> throw malformed("type must be REQ, RES or EVT");
        }
    }

    /** REQ|requestId|COMMAND|f1|f2... */
    public static String request(long requestId, Command command, String... fields) {
        if (requestId < 1) {
            throw new IllegalArgumentException("requestId must be >= 1");
        }
        if (fields.length != command.params().size()) {
            // programming error on our side, not a protocol error
            throw new IllegalArgumentException(command + " needs " + command.params().size()
                    + " fields, got " + fields.length);
        }
        return join(Protocol.REQ, Long.toString(requestId), command.name(), List.of(fields));
    }

    /**
     * REQ|requestId|&lt;rest as typed&gt; WITHOUT any check. Only for the console test client,
     * which must be able to send wrong lines to show that the SERVER rejects them.
     */
    public static String rawRequest(long requestId, String commandAndFields) {
        return Protocol.REQ + Protocol.SEPARATOR + requestId + Protocol.SEPARATOR + commandAndFields;
    }

    /** RES|requestId|OK|f1|f2... */
    public static String ok(long requestId, List<String> fields) {
        return join(Protocol.RES, Long.toString(requestId), Protocol.OK, fields);
    }

    /** RES|requestId|ERROR|code|b64(message) */
    public static String error(long requestId, ErrorCode code, String message) {
        return join(Protocol.RES, Long.toString(requestId), Protocol.ERROR,
                List.of(Integer.toString(code.code()), Base64Url.encodeText(message == null ? "" : message)));
    }

    /** EVT|NAME|f1|f2... */
    public static String event(String name, String... fields) {
        StringBuilder sb = new StringBuilder(Protocol.EVT).append(Protocol.SEPARATOR).append(name);
        for (String f : fields) {
            sb.append(Protocol.SEPARATOR).append(f);
        }
        return sb.toString();
    }

    /** Joins the sub-fields of one list item with ','. */
    public static String item(String... subFields) {
        return String.join(String.valueOf(Protocol.ITEM_SEPARATOR), subFields);
    }

    /** Items -> the OK data of a list: [count, item1, item2, ...]. Use with ok(). */
    public static List<String> list(List<String> items) {
        List<String> out = new ArrayList<>(items.size() + 1);
        out.add(Integer.toString(items.size()));
        out.addAll(items);
        return out;
    }

    /** One list item -> its sub-fields (keeps empty ones). Used by the client to read lists. */
    public static List<String> splitItem(String item) {
        return Arrays.asList(item.split(",", -1));
    }

    // ---- helpers ----

    private static String join(String type, String id, String head, List<String> fields) {
        StringBuilder sb = new StringBuilder(type)
                .append(Protocol.SEPARATOR).append(id)
                .append(Protocol.SEPARATOR).append(head);
        for (String f : fields) {
            sb.append(Protocol.SEPARATOR).append(f);
        }
        return sb.toString();
    }

    private static long parseRequestId(String text, boolean zeroAllowed) throws ProtocolException {
        if (zeroAllowed && "0".equals(text)) return 0;
        if (!POSITIVE.matcher(text).matches()) {
            throw malformed("requestId must be a positive integer");
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw malformed("requestId larger than 64 bits");
        }
    }

    private static ProtocolException malformed(String detail) {
        return new ProtocolException(ErrorCode.MALFORMED_MESSAGE, detail);
    }
}
