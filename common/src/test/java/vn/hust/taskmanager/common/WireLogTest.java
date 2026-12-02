package vn.hust.taskmanager.common;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class WireLogTest {

    @Test
    void decodesTextFieldsOfRequest() {
        String name = Base64Url.encodeText("Đồ án");
        String line = "REQ|5|CREATE_PROJECT|" + name + "|";
        assertEquals(line + "   {name=\"Đồ án\", description=\"\"}", WireLog.describeTcp(line));
    }

    @Test
    void masksPasswordEvenInRawLine() {
        String pw = Base64Url.encodeText("secret123");
        String out = WireLog.describeTcp("REQ|1|LOGIN|alice|" + pw);
        assertEquals("REQ|1|LOGIN|alice|***   {password=***}", out);
        assertFalse(out.contains(pw));
    }

    @Test
    void showsOnlyLengthOfFileChunk() {
        String data = Base64Url.encodeBytes(new byte[Protocol.CHUNK_SIZE]);
        String out = WireLog.describeTcp("REQ|7|UPLOAD_CHUNK|4|0|" + data);
        assertTrue(out.endsWith("   {data=(65536 bytes)}"), out);
        assertTrue(out.contains("...(" + ("REQ|7|UPLOAD_CHUNK|4|0|" + data).length() + " chars)"), out);
    }

    @Test
    void cutsLongLines() {
        String longLine = "RES|1|OK|" + "A".repeat(300);
        String out = WireLog.describeTcp(longLine);
        assertEquals(longLine.substring(0, 200) + "...(309 chars)", out);
    }

    @Test
    void responsesEventsAndBrokenLinesArePrintedAsTheyAre() {
        assertEquals("RES|5|OK|3", WireLog.describeTcp("RES|5|OK|3"));
        assertEquals("EVT|MEMBER_JOINED|3|bob", WireLog.describeTcp("EVT|MEMBER_JOINED|3|bob"));
        assertEquals("abc", WireLog.describeTcp("abc"));
        assertEquals("REQ|4|PING|x", WireLog.describeTcp("REQ|4|PING|x")); // wrong field count
        assertEquals("REQ|2|FOO", WireLog.describeTcp("REQ|2|FOO"));       // unknown command
    }

    @Test
    void badBase64IsShownNotThrown() {
        assertEquals("REQ|5|CREATE_PROJECT|a|   {name=<bad Base64URL>, description=\"\"}",
                WireLog.describeTcp("REQ|5|CREATE_PROJECT|a|"));
    }

    @Test
    void errorPrintsLineAndStackTrace() {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
        try {
            WireLog.error("client-1 while handling: REQ|13|GET_TASKS|3", new IllegalStateException("db down"));
        } finally {
            System.setOut(old);
        }
        String out = buf.toString(StandardCharsets.UTF_8);
        assertTrue(out.matches("(?s)\\d{2}:\\d{2}:\\d{2}\\.\\d{3} \\[ERROR\\] client-1 while handling: .*"), out);
        assertTrue(out.contains("java.lang.IllegalStateException: db down"), out);
        assertTrue(out.contains("at vn.hust.taskmanager.common.WireLogTest"), out);
    }

    @Test
    void printsFullFormatOnTerminal() {
        PrintStream old = System.out;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        System.setOut(new PrintStream(buf, true, StandardCharsets.UTF_8));
        try {
            WireLog.sent("127.0.0.1:53122", "alice", "RES|5|OK|3");
            WireLog.received("127.0.0.1:53122", null, "REQ|1|PING");   // heartbeat: not printed
            WireLog.received("127.0.0.1:53122", null, "REQ|2|GET_PROJECTS");
            WireLog.socket("ServerSocket bound to 0.0.0.0:5000, waiting in accept()");
            WireLog.udp(true, "127.0.0.1:61001", "alice", "REGISTER_OK|7", 13);
            WireLog.call("call 7 RINGING alice -> bob");
        } finally {
            System.setOut(old);
        }
        String[] lines = buf.toString(StandardCharsets.UTF_8).split("\\R");
        String time = "\\d{2}:\\d{2}:\\d{2}\\.\\d{3} ";
        assertTrue(lines[0].matches(time + "\\[TCP\\] 127\\.0\\.0\\.1:53122 alice    >> RES\\|5\\|OK\\|3"), lines[0]);
        assertTrue(lines[1].matches(time + "\\[TCP\\] 127\\.0\\.0\\.1:53122 -        << REQ\\|2\\|GET_PROJECTS"), lines[1]);
        assertTrue(lines[2].matches(time + "\\[SOCK\\] ServerSocket bound .*"), lines[2]);
        assertTrue(lines[3].matches(time + "\\[UDP\\] .* << REGISTER_OK\\|7  \\(13 bytes\\)"), lines[3]);
        assertTrue(lines[4].matches(time + "\\[CALL\\] call 7 RINGING alice -> bob"), lines[4]);
    }

    @Test
    void recognisesOnlyHeartbeatLines() {
        assertTrue(WireLog.isHeartbeat("REQ|12|PING"));
        assertTrue(WireLog.isHeartbeat("RES|12|OK|PONG"));
        assertFalse(WireLog.isHeartbeat("RES|12|ERROR|203|bm90IGxvZ2dlZCBpbg"));  // a failed PING is still shown
        assertFalse(WireLog.isHeartbeat("REQ|4|PING|x"));                          // malformed: shown
        assertFalse(WireLog.isHeartbeat("REQ|5|GET_PROJECTS"));
    }
}
