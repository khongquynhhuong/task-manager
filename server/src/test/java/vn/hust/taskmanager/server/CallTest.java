package vn.hust.taskmanager.server;

import static org.junit.jupiter.api.Assertions.*;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.handlers.AuthHandler;
import vn.hust.taskmanager.server.handlers.CallHandler;
import vn.hust.taskmanager.server.handlers.MemberHandler;
import vn.hust.taskmanager.server.handlers.ProjectHandler;
import vn.hust.taskmanager.server.udp.UdpRelay;

/** UC-18 signalling + UDP relay, UC-19 LOGOUT. alice owns project 1, bob is a member, carol is not. */
class CallTest {
    @TempDir
    Path dir;
    private Dispatcher dispatcher;
    private OnlineRegistry online;
    private CallManager calls;
    private UdpRelay relay;
    private TestSession alice;
    private TestSession bob;
    private TestSession carol;
    private long nextId = 100;

    @BeforeEach
    void setUp() throws Exception {
        Database db = new Database(dir.resolve("t.db"));
        db.init();
        online = new OnlineRegistry(db);
        dispatcher = new Dispatcher();
        new AuthHandler(db, online).registerAll(dispatcher);
        new ProjectHandler(db).registerAll(dispatcher);
        new MemberHandler(db, online).registerAll(dispatcher);
        calls = new CallManager(online, 5001, 300); // 0.3 s ring timeout in tests
        new CallHandler(db, calls).registerAll(dispatcher);
        alice = user("alice");
        bob = user("bob");
        carol = user("carol");
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        req(alice, "INVITE_MEMBER|1|bob");
        req(bob, "RESPOND_INVITE|1|ACCEPT");
        alice.sent.clear();
        bob.sent.clear();
    }

    @AfterEach
    void tearDown() {
        if (relay != null) relay.close();
    }

    private TestSession user(String name) {
        TestSession s = new TestSession();
        req(s, "REGISTER|" + name + "|" + b64("password123") + "|" + b64(name));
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
        assertTrue(res.contains("|OK"), res);
        return res.substring(res.indexOf("|OK") + 3).split("\\|", -1);
    }

    private static void assertCode(int code, String res) {
        assertTrue(res.contains("|ERROR|" + code + "|"), res);
    }

    // ---- STEP 17: signalling ----

    @Test
    void inviteAcceptHangUp() {
        assertEquals("1", ok(req(alice, "CALL_INVITE|1|bob"))[1]);
        assertEquals(List.of("EVT|CALL_INCOMING|1|1|alice"), bob.sent);
        String[] acc = ok(req(bob, "CALL_RESPOND|1|ACCEPT"));            // |callId|calleeToken|udpPort
        assertEquals("1", acc[1]);
        assertEquals(22, acc[2].length());
        assertEquals("5001", acc[3]);
        String evt = alice.sent.get(0);                                  // EVT|CALL_ACCEPTED|1|callerToken|5001
        assertTrue(evt.startsWith("EVT|CALL_ACCEPTED|1|") && evt.endsWith("|5001"), evt);
        assertNotEquals(acc[2], evt.split("\\|")[3]);                    // one token per participant

        assertEquals("1", ok(req(bob, "CALL_END|1|HANG_UP"))[1]);
        assertEquals("EVT|CALL_ENDED|1|HANG_UP", alice.sent.get(1));
        assertCode(407, req(alice, "CALL_END|1|HANG_UP"));               // E6 both hang up
    }

    @Test
    void mediaStateForwardedToPeer() {                                   // A5
        req(alice, "CALL_INVITE|1|bob");
        assertCode(506, req(alice, "CALL_MEDIA_STATE|1|VIDEO|OFF"));      // E11 still RINGING
        ok(req(bob, "CALL_RESPOND|1|ACCEPT"));
        alice.sent.clear();
        bob.sent.clear();

        assertEquals("1", ok(req(bob, "CALL_MEDIA_STATE|1|VIDEO|OFF"))[1]);
        assertEquals(List.of("EVT|CALL_MEDIA_STATE|1|VIDEO|OFF"), alice.sent);
        assertTrue(bob.sent.isEmpty());                                  // only the OTHER side is told
        ok(req(alice, "CALL_MEDIA_STATE|1|AUDIO|OFF"));
        assertEquals(List.of("EVT|CALL_MEDIA_STATE|1|AUDIO|OFF"), bob.sent);
        ok(req(bob, "CALL_MEDIA_STATE|1|VIDEO|ON"));
        assertEquals("EVT|CALL_MEDIA_STATE|1|VIDEO|ON", alice.sent.get(1));

        assertCode(407, req(carol, "CALL_MEDIA_STATE|1|VIDEO|OFF"));     // E11 not a participant
        assertCode(102, req(bob, "CALL_MEDIA_STATE|1|SCREEN|OFF"));      // bad enum
        ok(req(bob, "CALL_END|1|HANG_UP"));
        assertCode(407, req(bob, "CALL_MEDIA_STATE|1|VIDEO|ON"));        // E11 call gone
    }

    @Test
    void rejectAndCancel() {
        req(alice, "CALL_INVITE|1|bob");
        ok(req(bob, "CALL_RESPOND|1|REJECT"));
        assertEquals(List.of("EVT|CALL_REJECTED|1"), alice.sent);        // A1
        req(alice, "CALL_INVITE|1|bob");
        ok(req(alice, "CALL_END|2|HANG_UP"));
        assertEquals("EVT|CALL_ENDED|2|CANCELLED", bob.sent.get(bob.sent.size() - 1)); // A2
    }

    @Test
    void noAnswerEndsBoth() throws Exception {
        req(alice, "CALL_INVITE|1|bob");
        Thread.sleep(800);
        assertTrue(alice.sent.contains("EVT|CALL_ENDED|1|NO_ANSWER"), alice.sent.toString()); // A3
        assertTrue(bob.sent.contains("EVT|CALL_ENDED|1|NO_ANSWER"), bob.sent.toString());
        assertCode(407, req(bob, "CALL_RESPOND|1|ACCEPT"));               // E6 accept after 30 s
    }

    @Test
    void inviteErrors() {
        assertCode(402, req(alice, "CALL_INVITE|9|bob"));                 // E5
        assertCode(301, req(carol, "CALL_INVITE|1|bob"));
        assertCode(503, req(alice, "CALL_INVITE|1|alice"));               // E4
        assertCode(304, req(alice, "CALL_INVITE|1|carol"));
        assertCode(304, req(alice, "CALL_INVITE|1|nobody"));
        online.logout(bob);
        assertCode(504, req(alice, "CALL_INVITE|1|bob"));                 // E1 offline
        bob = user("bob");
        req(alice, "CALL_INVITE|1|bob");
        assertCode(505, req(alice, "CALL_INVITE|1|bob"));                 // callee busy is checked before E3
    }

    @Test
    void busyAndWrongResponder() {
        req(alice, "INVITE_MEMBER|1|carol");
        req(carol, "RESPOND_INVITE|2|ACCEPT");
        req(alice, "CALL_INVITE|1|bob");
        assertCode(505, req(carol, "CALL_INVITE|1|bob"));                 // E2 bob busy
        assertCode(506, req(alice, "CALL_INVITE|1|carol"));               // E3 alice in a call
        assertCode(506, req(carol, "CALL_RESPOND|1|ACCEPT"));             // E7 not the callee
        assertCode(506, req(alice, "CALL_RESPOND|1|ACCEPT"));             // E7 caller cannot answer
        assertCode(407, req(carol, "CALL_END|1|HANG_UP"));                // not a participant
        assertCode(102, req(alice, "CALL_END|1|BYE"));                    // reason enum
    }

    // ---- STEP 20: LOGOUT ends the call ----

    @Test
    void logoutEndsCallAndGoesOffline() {
        req(alice, "CALL_INVITE|1|bob");
        req(bob, "CALL_RESPOND|1|ACCEPT");
        String res = req(bob, "LOGOUT");
        assertTrue(res.endsWith("|OK"), res);                             // RES|id|OK, no data
        assertTrue(alice.sent.contains("EVT|CALL_ENDED|1|PEER_DISCONNECTED"), alice.sent.toString()); // E10
        assertFalse(online.isOnline("bob"));
        assertFalse(bob.isLoggedIn());
        assertCode(203, req(bob, "LOGOUT"));                              // E1
        ok(req(bob, "LOGIN|bob|" + b64("password123")));                  // A2 same connection
    }

    // ---- STEP 18: UDP relay with real DatagramSockets on localhost ----

    @Test
    void relayRegistersAndForwards() throws Exception {
        relay = new UdpRelay(0, calls);
        relay.start();
        InetSocketAddress server = new InetSocketAddress("127.0.0.1", relay.localPort());
        req(alice, "CALL_INVITE|1|bob");
        String bobToken = ok(req(bob, "CALL_RESPOND|1|ACCEPT"))[2];
        String aliceToken = alice.sent.get(0).split("\\|")[3];

        try (DatagramSocket a = new DatagramSocket(); DatagramSocket b = new DatagramSocket()) {
            a.setSoTimeout(1000);
            b.setSoTimeout(1000);
            send(a, server, "REGISTER|1|wrongtoken");                    // dropped, no reply
            assertThrows(SocketTimeoutException.class, () -> receive(a));
            send(a, server, "REGISTER|1|" + aliceToken);
            assertEquals("REGISTER_OK|1", receive(a));
            send(b, server, "REGISTER|1|" + bobToken);
            assertEquals("REGISTER_OK|1", receive(b));

            String media = "MEDIA|1|" + aliceToken + "|AUDIO|7|123|1|1|" + Base64Url.encodeBytes(new byte[] {1, 2, 3});
            send(a, server, media);
            assertEquals(media, receive(b));                              // forwarded unchanged

            send(b, server, "MEDIA|1|" + aliceToken + "|AUDIO|8|124|1|1|AQ"); // E9: alice's token, bob's address
            assertThrows(SocketTimeoutException.class, () -> receive(a));
            send(a, server, "MEDIA|1|" + aliceToken + "|AUDIO|9|125|2|1|AQ"); // part > totalParts
            assertThrows(SocketTimeoutException.class, () -> receive(b));

            req(alice, "CALL_END|1|HANG_UP");
            send(a, server, media);                                       // E9: ended call
            assertThrows(SocketTimeoutException.class, () -> receive(b));
        }
    }

    private static void send(DatagramSocket s, InetSocketAddress to, String text) throws Exception {
        byte[] b = text.getBytes(StandardCharsets.UTF_8);
        s.send(new DatagramPacket(b, b.length, to));
    }

    private static String receive(DatagramSocket s) throws Exception {
        DatagramPacket p = new DatagramPacket(new byte[2048], 2048);
        s.receive(p);
        return new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
    }
}
