package vn.hust.taskmanager.server;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.handlers.AuthHandler;
import vn.hust.taskmanager.server.handlers.ChatHandler;
import vn.hust.taskmanager.server.handlers.MemberHandler;
import vn.hust.taskmanager.server.handlers.ProjectHandler;

/** UC-17 through the Dispatcher. alice owns project 1, bob is a member, carol is not. */
class ChatHandlerTest {
    @TempDir
    Path dir;
    private Dispatcher dispatcher;
    private TestSession alice;
    private TestSession bob;
    private TestSession carol;
    private long nextId = 100;

    @BeforeEach
    void setUp() {
        Database db = new Database(dir.resolve("t.db"));
        db.init();
        OnlineRegistry online = new OnlineRegistry(db);
        dispatcher = new Dispatcher();
        new AuthHandler(db, online).registerAll(dispatcher);
        new ProjectHandler(db).registerAll(dispatcher);
        new MemberHandler(db, online).registerAll(dispatcher);
        new ChatHandler(db, online).registerAll(dispatcher);
        alice = user("alice", "Alice");
        bob = user("bob", "Bob");
        carol = user("carol", "Carol");
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        req(alice, "INVITE_MEMBER|1|bob");
        req(bob, "RESPOND_INVITE|1|ACCEPT");
        alice.sent.clear();
        bob.sent.clear();
    }

    private TestSession user(String name, String display) {
        TestSession s = new TestSession();
        req(s, "REGISTER|" + name + "|" + b64("password123") + "|" + b64(display));
        req(s, "LOGIN|" + name + "|" + b64("password123"));
        s.takeAfterResponse();
        return s;
    }

    private String req(Session s, String rest) {
        return dispatcher.dispatch(s, "REQ|" + (nextId++) + "|" + rest);
    }

    private static String b64(String s) {
        return Base64Url.encodeText(s);
    }

    private static String[] ok(String res) {
        assertTrue(res.contains("|OK|"), res);
        return res.substring(res.indexOf("|OK|") + 4).split("\\|", -1);
    }

    private static void assertCode(int code, String res) {
        assertTrue(res.contains("|ERROR|" + code + "|"), res);
    }

    @Test
    void sendStoresTrimmedAndPushesToOthers() {
        String[] r = ok(req(alice, "SEND_CHAT|1|" + b64("  Xin chào\nbob  ")));
        assertEquals("1", r[0]);                                       // messageId
        long ts = Long.parseLong(r[1]);                                // server time
        assertTrue(Math.abs(System.currentTimeMillis() - ts) < 5000);
        assertEquals(List.of("EVT|CHAT_MESSAGE|1|1|alice|" + b64("Xin chào\nbob") + "|" + ts), bob.sent);
        assertEquals(List.of(), alice.sent);                           // sender gets the RES, not the event
        assertEquals(List.of(), carol.sent);                           // not a member
    }

    @Test
    void historyNewestFirstWithPaging() {
        for (int i = 1; i <= 5; i++) req(i % 2 == 0 ? bob : alice, "SEND_CHAT|1|" + b64("m" + i));
        String[] all = ok(req(bob, "GET_CHAT_HISTORY|1|0|50"));
        assertEquals("5", all[0]);
        assertTrue(all[1].startsWith("5,alice," + b64("m5") + ","), all[1]); // newest first
        assertTrue(all[5].startsWith("1,alice,"), all[5]);

        String[] page = ok(req(bob, "GET_CHAT_HISTORY|1|4|2"));          // A1: ids below 4, 2 of them
        assertEquals("2", page[0]);
        assertTrue(page[1].startsWith("3,"));
        assertTrue(page[2].startsWith("2,bob,"));
        assertEquals("|0", "|" + ok(req(bob, "GET_CHAT_HISTORY|1|1|50"))[0]); // nothing older
    }

    @Test
    void newMemberReadsWholeHistory() {
        req(alice, "SEND_CHAT|1|" + b64("before carol"));
        req(alice, "INVITE_MEMBER|1|carol");
        req(carol, "RESPOND_INVITE|2|ACCEPT");
        assertEquals("1", ok(req(carol, "GET_CHAT_HISTORY|1|0|50"))[0]);   // A3
    }

    @Test
    void exceptionFlows() {
        assertCode(101, req(alice, "SEND_CHAT|1|" + b64("   ")));          // E1 empty after trim
        assertCode(102, req(alice, "SEND_CHAT|1|" + b64("x".repeat(2001)))); // E2 too long
        assertCode(102, req(alice, "SEND_CHAT|1|" + b64("a\u0007b")));     // E2 control character
        assertCode(102, req(alice, "GET_CHAT_HISTORY|1|0|101"));           // E2 bad limit
        assertCode(102, req(alice, "GET_CHAT_HISTORY|1|0|0"));
        assertCode(402, req(alice, "SEND_CHAT|99|" + b64("hi")));          // E3
        assertCode(301, req(carol, "SEND_CHAT|1|" + b64("hi")));
        assertCode(301, req(carol, "GET_CHAT_HISTORY|1|0|50"));
        assertCode(203, req(new TestSession(), "SEND_CHAT|1|" + b64("hi")));
        assertEquals(List.of(), bob.sent);                                  // nothing stored or pushed
    }
}
