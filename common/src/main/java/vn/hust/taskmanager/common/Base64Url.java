package vn.hust.taskmanager.common;

/**
 * Base64URL without padding (RFC 4648 section 5), used for every free-text,
 * password, file-chunk and media field. Alphabet: A-Z a-z 0-9 - _
 *
 * Why: free text may contain '|' or a line break, which would break the
 * one-line, pipe-separated format. Base64URL output never contains '|', ',' or LF.
 *
 * STEP 01 - implement and unit-test (round trip, Vietnamese text, empty string,
 * invalid characters, length mod 4 == 1, invalid UTF-8).
 */
public final class Base64Url {
    private Base64Url() {}

    /** UTF-8 text -> Base64URL (no padding). */
    public static String encodeText(String text) {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Base64URL -> UTF-8 text. Throws ProtocolException(MALFORMED_MESSAGE) if not valid Base64URL or not valid UTF-8. */
    public static String decodeText(String b64) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Raw bytes (file chunk, media payload) -> Base64URL (no padding). */
    public static String encodeBytes(byte[] data) {
        throw new UnsupportedOperationException("TODO STEP 01");
    }

    /** Base64URL -> raw bytes. Throws ProtocolException(MALFORMED_MESSAGE) on bad input. */
    public static byte[] decodeBytes(String b64) throws ProtocolException {
        throw new UnsupportedOperationException("TODO STEP 01");
    }
}
