package vn.hust.taskmanager.common;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class ValidatorsTest {

    // ---- username: ^[a-z0-9_.-]{3,32}$ ----

    @Test
    void usernameValidAndBoundaries() {
        assertDoesNotThrow(() -> Validators.username("alice"));
        assertDoesNotThrow(() -> Validators.username("a_b.c-1"));
        assertDoesNotThrow(() -> Validators.username("abc"));            // 3 chars: min
        assertDoesNotThrow(() -> Validators.username("a".repeat(32)));   // 32 chars: max
    }

    @Test
    void usernameInvalid() {
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.username(""));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.username("ab"));             // 2 chars
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.username("a".repeat(33)));  // 33 chars
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.username("Alice"));         // upper case
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.username("al ice"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.username("hương"));
    }

    // ---- id: 1 .. Long.MAX_VALUE, no sign, no leading zero ----

    @Test
    void idValidAndBoundaries() throws Exception {
        assertEquals(1L, Validators.id("1"));
        assertEquals(42L, Validators.id("42"));
        assertEquals(Long.MAX_VALUE, Validators.id("9223372036854775807"));
    }

    @Test
    void idInvalid() {
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.id(""));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.id("0"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.id("007"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.id("-5"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.id("+5"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.id("abc"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.id("9223372036854775808")); // MAX + 1
    }

    // ---- integer in [min, max] ----

    @Test
    void integerRange() throws Exception {
        assertEquals(0L, Validators.integer("0", 0, 10));
        assertEquals(10L, Validators.integer("10", 0, 10));
        assertEquals(10_485_760L, Validators.integer("10485760", 1, 10_485_760)); // file size max
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.integer("10485761", 1, 10_485_760));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.integer("0", 1, 10));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.integer("-1", 0, 10));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.integer("99999999999999999999", 0, 10));
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.integer("", 0, 10));
    }

    // ---- enum ----

    @Test
    void enumExactUpperCase() throws Exception {
        assertEquals("ACCEPT", Validators.enumValue("ACCEPT", "ACCEPT", "DECLINE"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.enumValue("accept", "ACCEPT", "DECLINE"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.enumValue("MAYBE", "ACCEPT", "DECLINE"));
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.enumValue("", "ACCEPT"));
    }

    // ---- sha256: exactly 64 chars 0-9 a-f ----

    @Test
    void sha256Hex() {
        assertDoesNotThrow(() -> Validators.sha256Hex("0123456789abcdef".repeat(4)));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.sha256Hex("0123456789ABCDEF".repeat(4)));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.sha256Hex("a".repeat(63)));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.sha256Hex("a".repeat(65)));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.sha256Hex("g".repeat(64)));
    }

    // ---- date: strict yyyy-MM-dd, real calendar date ----

    @Test
    void dateValid() throws Exception {
        assertEquals(java.time.LocalDate.of(2026, 12, 15), Validators.date("2026-12-15"));
        assertEquals(java.time.LocalDate.of(2028, 2, 29), Validators.date("2028-02-29")); // leap year
    }

    @Test
    void dateInvalid() {
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.date(""));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.date("2026-02-30"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.date("2026-02-29")); // not a leap year
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.date("2026-13-01"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.date("2026-2-3"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.date("15/12/2026"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.date("+12026-12-15"));
    }

    // ---- short text ----

    @Test
    void shortTextVietnameseAndTrim() throws Exception {
        assertEquals("Đồ án Lập trình mạng", Validators.shortText("  Đồ án Lập trình mạng ", 1, 100));
        assertEquals("ư".repeat(50), Validators.shortText("ư".repeat(50), 1, 50)); // 50 chars: max
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.shortText("ư".repeat(51), 1, 50));
    }

    @Test
    void shortTextInvalid() {
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.shortText("", 1, 50));
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.shortText("   ", 1, 50));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.shortText("a\nb", 1, 50));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.shortText("a\tb", 1, 50));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.shortText("name\n", 1, 50)); // control at the end
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.shortText("a\u007Fb", 1, 50));
    }

    // ---- long text ----

    @Test
    void longTextAllowsLineBreakAndTab() throws Exception {
        assertEquals("dòng 1\n\tdòng 2", Validators.longText("dòng 1\n\tdòng 2", 1, 2000));
        assertEquals("", Validators.longText("", 0, 1000)); // description may be empty
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.longText(" \n ", 1, 2000));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.longText("a\u0000b", 1, 2000));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.longText("x".repeat(2001), 1, 2000));
    }

    // ---- file name ----

    @Test
    void fileName() throws Exception {
        assertEquals("báo cáo.pdf", Validators.fileName("báo cáo.pdf"));
        assertEquals("a".repeat(255), Validators.fileName("a".repeat(255)));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.fileName("a".repeat(256)));
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.fileName(""));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.fileName("../etc/passwd"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.fileName("a\\b.txt"));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.fileName("."));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.fileName(".."));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.fileName("a\nb.txt"));
    }

    // ---- LOGIN password: 1-64 characters ----

    @Test
    void loginPasswordRange() throws Exception {
        assertEquals("a", Validators.password("a", 1, 64));                  // short old password still accepted
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.password("a".repeat(65), 1, 64));
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.password("", 1, 64));
    }

    // ---- password: 8-64 characters, not trimmed ----

    @Test
    void passwordBoundariesAndNoTrim() throws Exception {
        assertEquals("a".repeat(8), Validators.password("a".repeat(8)));     // min
        assertEquals("a".repeat(64), Validators.password("a".repeat(64)));   // max
        assertEquals(" abcdefg", Validators.password(" abcdefg"));           // space kept, counts as 1
        assertEquals("mậtkhẩu1", Validators.password("mậtkhẩu1"));           // 8 Vietnamese chars
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.password("a".repeat(7)));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.password("a".repeat(65)));
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD, () -> Validators.password(""));
    }

    static void assertCode(ErrorCode expected, Executable call) {
        ProtocolException e = assertThrows(ProtocolException.class, call);
        assertEquals(expected, e.error());
    }

    // ---- checkRequest: all rules of one command (shared by server and client) ----

    @Test
    void checkRequestValidAndOptionalEmpty() throws Exception {
        Validators.checkRequest(Command.CREATE_PROJECT, java.util.List.of(Base64Url.encodeText("Đồ án"), ""));
        Validators.checkRequest(Command.PING, java.util.List.of());
    }

    @Test
    void checkRequestErrorCodes() {
        String title = Base64Url.encodeText("Design DB");
        assertCode(ErrorCode.MALFORMED_MESSAGE,
                () -> Validators.checkRequest(Command.PING, java.util.List.of("x")));               // count
        assertCode(ErrorCode.MALFORMED_MESSAGE,
                () -> Validators.checkRequest(Command.CREATE_PROJECT, java.util.List.of("a", ""))); // bad b64
        assertCode(ErrorCode.MISSING_REQUIRED_FIELD,
                () -> Validators.checkRequest(Command.GET_MEMBERS, java.util.List.of("")));
        assertCode(ErrorCode.INVALID_INPUT,
                () -> Validators.checkRequest(Command.RESPOND_INVITE, java.util.List.of("4", "REJECT")));
        assertCode(ErrorCode.INVALID_INPUT, () -> Validators.checkRequest(Command.CREATE_TASK,
                java.util.List.of("3", title, "", "2026-12-05", "2026-12-01")));                    // start > due
    }
}
