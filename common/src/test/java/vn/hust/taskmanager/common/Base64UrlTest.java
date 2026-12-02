package vn.hust.taskmanager.common;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class Base64UrlTest {

    @Test
    void encodesExampleFromDesign() throws Exception {
        // DESIGN.md section 10: RES|1|OK|7|QWxpY2U  ->  "Alice"
        assertEquals("QWxpY2U", Base64Url.encodeText("Alice"));
        assertEquals("Alice", Base64Url.decodeText("QWxpY2U"));
    }

    @Test
    void roundTripVietnameseText() throws Exception {
        String text = "Họp nhóm | thứ Hai\nlúc 9h";
        String b64 = Base64Url.encodeText(text);
        assertFalse(b64.contains("|"));
        assertFalse(b64.contains("\n"));
        assertFalse(b64.contains("="));
        assertEquals(text, Base64Url.decodeText(b64));
    }

    @Test
    void emptyStringEncodesToEmpty() throws Exception {
        assertEquals("", Base64Url.encodeText(""));
        assertEquals("", Base64Url.decodeText(""));
    }

    @Test
    void usesUrlAlphabetNotPlusSlash() {
        // bytes 0xFB 0xFF -> standard Base64 "+/8=", Base64URL "-_8"
        assertEquals("-_8", Base64Url.encodeBytes(new byte[] {(byte) 0xFB, (byte) 0xFF}));
    }

    @Test
    void rejectsInvalidCharacters() {
        assertMalformed("ab+c");   // '+' belongs to standard Base64
        assertMalformed("ab/c");
        assertMalformed("QQ==");   // padding is not allowed
        assertMalformed("ab|c");
    }

    @Test
    void rejectsLengthMod4EqualsOne() {
        assertMalformed("A");
        assertMalformed("QWxpY");
    }

    @Test
    void rejectsInvalidUtf8() {
        // 0xFF can never appear in UTF-8
        String b64 = Base64Url.encodeBytes(new byte[] {(byte) 0xFF});
        ProtocolException e = assertThrows(ProtocolException.class, () -> Base64Url.decodeText(b64));
        assertEquals(ErrorCode.MALFORMED_MESSAGE, e.error());
    }

    @Test
    void roundTripBytes() throws Exception {
        byte[] data = new byte[256];
        for (int i = 0; i < data.length; i++) data[i] = (byte) i;
        assertArrayEquals(data, Base64Url.decodeBytes(Base64Url.encodeBytes(data)));
    }

    private static void assertMalformed(String b64) {
        ProtocolException e = assertThrows(ProtocolException.class, () -> Base64Url.decodeBytes(b64));
        assertEquals(ErrorCode.MALFORMED_MESSAGE, e.error());
    }
}
