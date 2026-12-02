package vn.hust.taskmanager.common;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Field rules of section 12 (Field rules table) in docs/DESIGN.md.
 * Used by BOTH sides: the client checks before sending (shows inline errors),
 * the server checks again because a client can be bypassed (e.g. with netcat).
 *
 * Every method returns normally when the value is valid and throws
 * ProtocolException with 101 (empty) or 102 (wrong format / out of range) otherwise.
 *
 * checkRequest() applies all rules of one command at once (14.0 step 3): the server's
 * Dispatcher and the client's Connection.send() call the same code.
 */
public final class Validators {
    private static final Pattern USERNAME = Pattern.compile("^[a-z0-9_.-]{3,32}$");
    private static final Pattern DIGITS = Pattern.compile("^[0-9]+$");
    private static final Pattern ID = Pattern.compile("^[1-9][0-9]*$");
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern DATE = Pattern.compile("^[0-9]{4}-[0-9]{2}-[0-9]{2}$");

    private Validators() {}

    /** ^[a-z0-9_.-]{3,32}$ */
    public static void username(String value) throws ProtocolException {
        requireNonEmpty(value, "username");
        if (!USERNAME.matcher(value).matches()) {
            throw invalid("username must be 3-32 chars of a-z 0-9 _ . -");
        }
    }

    /** Digits only, no sign, no leading zero, fits in a signed 64-bit long, >= 1. Returns the parsed id. */
    public static long id(String value) throws ProtocolException {
        requireNonEmpty(value, "id");
        if (!ID.matcher(value).matches()) {
            throw invalid("id must be a positive integer without sign or leading zero");
        }
        return parseLong(value, "id is larger than a 64-bit integer");
    }

    /** Digits only, inside [min, max]. Returns the parsed value. */
    public static long integer(String value, long min, long max) throws ProtocolException {
        requireNonEmpty(value, "integer");
        if (!DIGITS.matcher(value).matches()) {
            throw invalid("integer must contain digits only");
        }
        long n = parseLong(value, "integer out of range");
        if (n < min || n > max) {
            throw invalid("integer must be in [" + min + ", " + max + "]");
        }
        return n;
    }

    // ---- helpers shared by all rules ----

    /** Section 13: 101 = a required field is empty. */
    private static void requireNonEmpty(String value, String name) throws ProtocolException {
        if (value == null || value.isEmpty()) {
            throw new ProtocolException(ErrorCode.MISSING_REQUIRED_FIELD, name + " is required");
        }
    }

    /** Section 13: 102 = a field breaks its format or limit. */
    private static ProtocolException invalid(String detail) {
        return new ProtocolException(ErrorCode.INVALID_INPUT, detail);
    }

    /** Only called after a digits-only regex, so overflow is the only possible failure. */
    private static long parseLong(String digits, String overflowDetail) throws ProtocolException {
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException e) {
            throw invalid(overflowDetail);
        }
    }

    /** Strict yyyy-MM-dd and a real calendar date (2026-02-30 is rejected). */
    public static java.time.LocalDate date(String value) throws ProtocolException {
        requireNonEmpty(value, "date");
        if (!DATE.matcher(value).matches()) {
            throw invalid("date must be yyyy-MM-dd");
        }
        try {
            // ISO_LOCAL_DATE is STRICT: 2026-02-30 throws instead of becoming 2026-02-28
            return LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (DateTimeParseException e) {
            throw invalid("not a real calendar date: " + value);
        }
    }

    /** Short text (names, titles, file names): length range after trim, no control characters. */
    public static String shortText(String decoded, int min, int max) throws ProtocolException {
        return text(decoded, min, max, false);
    }

    /** Long text (descriptions, comments, chat): length range after trim, control characters allowed only as line break and tab. */
    public static String longText(String decoded, int min, int max) throws ProtocolException {
        return text(decoded, min, max, true);
    }

    /**
     * Password (decoded from Base64URL): 8-64 characters. NOT trimmed, because
     * " abcdefgh" and "abcdefgh" must stay two different passwords.
     * Section 12 only gives a length rule, so no other character check here.
     */
    public static String password(String decoded) throws ProtocolException {
        return password(decoded, 8, 64);
    }

    /**
     * Password with an explicit length range. REGISTER uses 8-64; LOGIN uses 1-64
     * (UC-02: "length rule is not re-checked, so an old account is never locked out").
     */
    public static String password(String decoded, int min, int max) throws ProtocolException {
        requireNonEmpty(decoded, "password");
        int len = decoded.codePointCount(0, decoded.length());
        if (len < min || len > max) {
            throw invalid("password must be " + min + "-" + max + " characters");
        }
        return decoded;
    }

    /** Shared rule for short and long text. Returns the trimmed text. */
    private static String text(String decoded, int min, int max, boolean allowLfTab) throws ProtocolException {
        if (decoded == null) decoded = "";
        // Check control chars BEFORE trim: trim() would silently cut them off the ends.
        checkNoControl(decoded, allowLfTab);
        String t = decoded.trim();
        if (t.isEmpty() && min > 0) {
            throw new ProtocolException(ErrorCode.MISSING_REQUIRED_FIELD, "text is required");
        }
        int len = t.codePointCount(0, t.length()); // count characters, not UTF-16 units
        if (len < min || len > max) {
            throw invalid("text length must be " + min + "-" + max + ", got " + len);
        }
        return t;
    }

    /** Control characters = U+0000..U+001F and U+007F (section 12). */
    private static void checkNoControl(String s, boolean allowLfTab) throws ProtocolException {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (allowLfTab && (c == '\n' || c == '\t')) continue;
            if (c <= 0x1F || c == 0x7F) {
                throw invalid("control character U+" + String.format("%04X", (int) c) + " not allowed");
            }
        }
    }

    /** Exactly 64 characters 0-9 a-f. */
    public static void sha256Hex(String value) throws ProtocolException {
        requireNonEmpty(value, "sha256");
        if (!SHA256.matcher(value).matches()) {
            throw invalid("sha256 must be exactly 64 chars 0-9 a-f");
        }
    }

    /** 1-255 chars, no '/' or '\', not "." or "..", no control characters. */
    public static String fileName(String decoded) throws ProtocolException {
        requireNonEmpty(decoded, "file name");
        checkNoControl(decoded, false);
        int len = decoded.codePointCount(0, decoded.length());
        if (len > 255) {
            throw invalid("file name longer than 255 characters");
        }
        // '/' and '\' could escape the upload folder (path traversal), "." and ".." are folders.
        if (decoded.contains("/") || decoded.contains("\\") || decoded.equals(".") || decoded.equals("..")) {
            throw invalid("file name must not contain / or \\ and must not be . or ..");
        }
        return decoded;
    }

    /** Exact upper-case value from the allowed list. */
    public static String enumValue(String value, String... allowed) throws ProtocolException {
        requireNonEmpty(value, "enum");
        for (String a : allowed) {
            if (a.equals(value)) return value; // exact, case-sensitive: "todo" is rejected
        }
        throw invalid("value must be one of " + String.join(", ", allowed));
    }

    // ---- whole request (14.0 step 3), shared by Dispatcher and Connection ----

    /**
     * Field count + the section 12 rule of every parameter of the command + startDate <= dueDate.
     * fields = the parameters only (without REQ|id|COMMAND), exactly as on the wire.
     * Bad Base64URL or wrong count -> 100, empty required -> 101, rule broken -> 102.
     */
    public static void checkRequest(Command command, List<String> fields) throws ProtocolException {
        List<Command.Param> params = command.params();
        if (fields.size() != params.size()) {
            throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, command + " needs "
                    + command.fieldCount() + " fields, got " + (3 + fields.size()));
        }
        for (int i = 0; i < params.size(); i++) {
            checkField(params.get(i), fields.get(i));
        }
        checkDateOrder(command, fields);
    }

    /** One field against its rule. */
    private static void checkField(Command.Param p, String value) throws ProtocolException {
        if (value == null || value.isEmpty()) {
            if (!p.required()) return; // empty optional field, e.g. description
            throw new ProtocolException(ErrorCode.MISSING_REQUIRED_FIELD, p.name() + " is required");
        }
        switch (p.type()) {
            case USERNAME -> username(value);
            case ID -> id(value);
            case INT -> integer(value, p.min(), p.max());
            case DATE -> date(value);
            case ENUM -> enumValue(value, p.allowed().toArray(String[]::new));
            case SHA256 -> sha256Hex(value);
            case B64_TEXT -> shortText(Base64Url.decodeText(value), (int) p.min(), (int) p.max());
            case B64_LONG_TEXT -> longText(Base64Url.decodeText(value), (int) p.min(), (int) p.max());
            case FILE_NAME -> fileName(Base64Url.decodeText(value));
            case PASSWORD -> password(Base64Url.decodeText(value), (int) p.min(), (int) p.max());
            case B64_BYTES -> Base64Url.decodeBytes(value); // chunk size (602) is checked by the upload handler
        }
    }

    /** Section 12: "startDate <= dueDate when both appear". Dates are already valid here. */
    private static void checkDateOrder(Command command, List<String> fields) throws ProtocolException {
        int start = indexOf(command, "startDate");
        int due = indexOf(command, "dueDate");
        if (start < 0 || due < 0) return;
        if (LocalDate.parse(fields.get(start)).isAfter(LocalDate.parse(fields.get(due)))) {
            throw invalid("startDate must not be after dueDate");
        }
    }

    private static int indexOf(Command command, String name) {
        for (int i = 0; i < command.params().size(); i++) {
            if (command.params().get(i).name().equals(name)) return i;
        }
        return -1;
    }
}
