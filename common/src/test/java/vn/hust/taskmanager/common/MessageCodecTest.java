package vn.hust.taskmanager.common;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class MessageCodecTest {

    private static void assertMalformed(String line) {
        ProtocolException e = assertThrows(ProtocolException.class, () -> MessageCodec.parse(line));
        assertEquals(ErrorCode.MALFORMED_MESSAGE, e.error(), line);
    }

    @Test
    void parsesRequest() throws Exception {
        Message m = MessageCodec.parse("REQ|17|INVITE_MEMBER|3|bob");
        assertEquals(Message.Type.REQ, m.type());
        assertEquals(17, m.requestId());
        assertEquals("INVITE_MEMBER", m.head());
        assertEquals(List.of("3", "bob"), m.fields());
    }

    @Test
    void keepsEmptyOptionalFieldInTheMiddle() throws Exception {
        // section 12: ...|abc||2026-12-15
        Message m = MessageCodec.parse("REQ|4|CREATE_TASK|3|VGl0bGU||2026-12-01|2026-12-15");
        assertEquals(List.of("3", "VGl0bGU", "", "2026-12-01", "2026-12-15"), m.fields());
    }

    @Test
    void keepsTrailingEmptyField() throws Exception {
        // String.split without -1 would drop this last empty description
        Message m = MessageCodec.parse("REQ|5|CREATE_PROJECT|xJDhu5Mgw6Fu|");
        assertEquals(List.of("xJDhu5Mgw6Fu", ""), m.fields());
        assertEquals(Command.CREATE_PROJECT.fieldCount(), 3 + m.fields().size());
    }

    @Test
    void requestWithoutParameters() throws Exception {
        Message m = MessageCodec.parse("REQ|1|PING");
        assertEquals("PING", m.head());
        assertTrue(m.fields().isEmpty());
    }

    @Test
    void parsesOkAndError() throws Exception {
        Message ok = MessageCodec.parse("RES|1|OK|7|QWxpY2U");
        assertTrue(ok.isOk());
        assertEquals(List.of("7", "QWxpY2U"), ok.fields());

        Message err = MessageCodec.parse("RES|9|ERROR|302|b25seSBvd25lcg");
        assertTrue(err.isError());
        assertEquals("302", err.field(0));
    }

    @Test
    void errorMayHaveRequestIdZero() throws Exception {
        // the server answers a broken line with id 0 because it could not read the real id
        assertEquals(0, MessageCodec.parse("RES|0|ERROR|100|eA").requestId());
        assertMalformed("RES|0|OK");
    }

    @Test
    void parsesEvent() throws Exception {
        Message m = MessageCodec.parse("EVT|MEMBER_JOINED|3|bob");
        assertEquals(Message.Type.EVT, m.type());
        assertEquals(0, m.requestId());
        assertEquals("MEMBER_JOINED", m.head());
        assertEquals(List.of("3", "bob"), m.fields());
    }

    @Test
    void rejectsWrongType() {
        assertMalformed("abc");
        assertMalformed("req|1|PING");
        assertMalformed("");
        assertMalformed("RES|1|MAYBE");
        assertMalformed("EVT|");
    }

    @Test
    void rejectsBadRequestId() {
        assertMalformed("REQ|0|PING");
        assertMalformed("REQ|-1|PING");
        assertMalformed("REQ|abc|PING");
        assertMalformed("REQ|01|PING");
        assertMalformed("REQ||PING");
        assertMalformed("REQ|99999999999999999999|PING"); // > 64 bits
        assertMalformed("REQ|1");
    }

    @Test
    void errorNeedsExactlyCodeAndMessage() {
        assertMalformed("RES|1|ERROR|100");
        assertMalformed("RES|1|ERROR|100|eA|extra");
    }

    @Test
    void buildsRequestAndChecksFieldCount() {
        assertEquals("REQ|1|LOGIN|alice|cGFzc3dvcmQ",
                MessageCodec.request(1, Command.LOGIN, "alice", "cGFzc3dvcmQ"));
        assertEquals("REQ|2|PING", MessageCodec.request(2, Command.PING));
        assertThrows(IllegalArgumentException.class, () -> MessageCodec.request(3, Command.LOGIN, "alice"));
    }

    @Test
    void rawRequestIsNotChecked() {
        assertEquals("REQ|5|PING|x", MessageCodec.rawRequest(5, "PING|x"));
        assertEquals("REQ|6|FOO", MessageCodec.rawRequest(6, "FOO"));
    }

    @Test
    void buildsResponsesAndEvents() throws Exception {
        assertEquals("RES|1|OK|7|QWxpY2U", MessageCodec.ok(1, List.of("7", "QWxpY2U")));
        assertEquals("RES|8|OK", MessageCodec.ok(8, List.of()));
        String err = MessageCodec.error(3, ErrorCode.NOT_AUTHENTICATED, "log in first");
        assertTrue(err.startsWith("RES|3|ERROR|203|"));
        assertEquals("log in first", Base64Url.decodeText(MessageCodec.parse(err).field(1)));
        assertEquals("EVT|MEMBER_JOINED|3|bob", MessageCodec.event("MEMBER_JOINED", "3", "bob"));
    }

    @Test
    void listWithItems() throws Exception {
        // UC-11 example
        List<String> items = List.of(
                MessageCodec.item("12", "RGVzaWduIERC", "2026-12-01", "2026-12-05", "IN_PROGRESS", "alice"),
                MessageCodec.item("13", "QnVpbGQgc2VydmVy", "2026-12-06", "2026-12-15", "NOT_STARTED", "-"));
        String line = MessageCodec.ok(9, MessageCodec.list(items));
        assertEquals("RES|9|OK|2|12,RGVzaWduIERC,2026-12-01,2026-12-05,IN_PROGRESS,alice"
                + "|13,QnVpbGQgc2VydmVy,2026-12-06,2026-12-15,NOT_STARTED,-", line);

        Message m = MessageCodec.parse(line);
        assertEquals("2", m.field(0));
        assertEquals("NOT_STARTED", MessageCodec.splitItem(m.field(2)).get(4));
    }

    @Test
    void listWithZeroItems() throws Exception {
        String line = MessageCodec.ok(4, MessageCodec.list(List.of()));
        assertEquals("RES|4|OK|0", line);
        assertEquals(List.of("0"), MessageCodec.parse(line).fields());
    }

    @Test
    void splitItemKeepsEmptySubFields() {
        assertEquals(List.of("5", "", "x"), MessageCodec.splitItem("5,,x"));
    }
}
