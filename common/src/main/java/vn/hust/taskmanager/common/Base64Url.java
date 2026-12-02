package vn.hust.taskmanager.common;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Base64URL without padding (RFC 4648 section 5), used for every free-text,
 * password, file-chunk and media field. Alphabet: A-Z a-z 0-9 - _
 *
 * Why: free text may contain '|' or a line break, which would break the
 * one-line, pipe-separated format. Base64URL output never contains '|', ',' or LF.
 *
 * Rules (DESIGN.md section 12, "Base64URL field"): only A-Z a-z 0-9 - _,
 * length mod 4 != 1, and text fields must decode to valid UTF-8.
 * Any violation -> ProtocolException(MALFORMED_MESSAGE) = error 100.
 */
public final class Base64Url {
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private Base64Url() {}

    /** UTF-8 text -> Base64URL (no padding). */
    public static String encodeText(String text) {
        return encodeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Base64URL -> UTF-8 text. Throws ProtocolException(MALFORMED_MESSAGE) if not valid Base64URL or not valid UTF-8. */
    public static String decodeText(String b64) throws ProtocolException {
        byte[] bytes = decodeBytes(b64);
        // new String(bytes, UTF_8) would silently replace bad bytes with '?',
        // so we use a decoder that REPORTS the error instead.
        CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return utf8.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, "not valid UTF-8");
        }
    }

    /** Raw bytes (file chunk, media payload) -> Base64URL (no padding). */
    public static String encodeBytes(byte[] data) {
        return ENCODER.encodeToString(data);
    }

    /** Base64URL -> raw bytes. Throws ProtocolException(MALFORMED_MESSAGE) on bad input. */
    public static byte[] decodeBytes(String b64) throws ProtocolException {
        if (b64 == null) {
            throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, "missing Base64URL value");
        }
        // Check the alphabet ourselves: Java's decoder would also accept '=' padding.
        for (int i = 0; i < b64.length(); i++) {
            char c = b64.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!ok) {
                throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, "invalid Base64URL character");
            }
        }
        // 4 chars carry 3 bytes. A leftover of 1 char = only 6 bits, not enough for a byte.
        if (b64.length() % 4 == 1) {
            throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, "invalid Base64URL length");
        }
        try {
            return DECODER.decode(b64);
        } catch (IllegalArgumentException e) {
            throw new ProtocolException(ErrorCode.MALFORMED_MESSAGE, "invalid Base64URL");
        }
    }
}
