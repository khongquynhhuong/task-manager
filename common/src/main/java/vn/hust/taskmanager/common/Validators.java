package vn.hust.taskmanager.common;

/**
 * Field rules of section 12 (Field rules table) in docs/DESIGN.md.
 * Used by BOTH sides: the client checks before sending (shows inline errors),
 * the server checks again because a client can be bypassed (e.g. with netcat).
 *
 * Every method returns normally when the value is valid and throws
 * ProtocolException with 101 (empty) or 102 (wrong format / out of range) otherwise.
 *
 * STEP 01 - implement + unit tests for each rule (valid, boundary, invalid).
 */
public final class Validators {
    private Validators() {}

    /** ^[a-z0-9_.-]{3,32}$ */
    public static void username(String value) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Digits only, no sign, no leading zero, fits in a signed 64-bit long, >= 1. Returns the parsed id. */
    public static long id(String value) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Digits only, inside [min, max]. Returns the parsed value. */
    public static long integer(String value, long min, long max) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Strict yyyy-MM-dd and a real calendar date (2026-02-30 is rejected). */
    public static java.time.LocalDate date(String value) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Short text (names, titles, file names): length range after trim, no control characters. */
    public static String shortText(String decoded, int min, int max) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Long text (descriptions, comments, chat): length range after trim, control characters allowed only as line break and tab. */
    public static String longText(String decoded, int min, int max) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Exactly 64 characters 0-9 a-f. */
    public static void sha256Hex(String value) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** 1-255 chars, no '/' or '\', not "." or "..", no control characters. */
    public static String fileName(String decoded) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Exact upper-case value from the allowed list. */
    public static String enumValue(String value, String... allowed) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }
}
