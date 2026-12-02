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
import vn.hust.taskmanager.server.handlers.MemberHandler;
import vn.hust.taskmanager.server.handlers.ProjectHandler;

/** UC-04..08 through the Dispatcher. alice = user 1, bob = user 2, carol = user 3. */
class ProjectMemberHandlerTest {
    @TempDir
    Path dir;
    private Dispatcher dispatcher;
    private OnlineRegistry online;
    private TestSession alice;
    private TestSession bob;
    private TestSession carol;
    private long nextId = 100;

    @BeforeEach
    void setUp() {
        Database db = new Database(dir.resolve("t.db"));
        db.init();
        online = new OnlineRegistry(db);
        dispatcher = new Dispatcher();
        new AuthHandler(db, online).registerAll(dispatcher);
        new ProjectHandler(db).registerAll(dispatcher);
        new MemberHandler(db, online).registerAll(dispatcher);
        alice = user("alice", "Alice");
        bob = user("bob", "Bob");
        carol = user("carol", "Carol");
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

    private static String ok(String res) {
        assertTrue(res.contains("|OK"), res);
        return res.substring(res.indexOf("|OK") + 3);
    }

    private static void assertCode(int code, String res) {
        assertTrue(res.contains("|ERROR|" + code + "|"), res);
    }

    // ---- UC-04, UC-05 ----

    @Test
    void createThenListWithRoleAndCount() {
        assertEquals("|0", ok(req(alice, "GET_PROJECTS")));                         // A1 empty
        assertEquals("|1", ok(req(alice, "CREATE_PROJECT|" + b64("  Đồ án  ") + "|"))); // A1 empty description
        assertEquals("|2", ok(req(alice, "CREATE_PROJECT|" + b64("Đồ án") + "|" + b64("Same name is allowed"))));
        assertEquals("|2|1," + b64("Đồ án") + ",OWNER,1|2," + b64("Đồ án") + ",OWNER,1", ok(req(alice, "GET_PROJECTS")));
        assertEquals("|0", ok(req(bob, "GET_PROJECTS")));                           // not a member -> not listed
    }

    @Test
    void createNeedsLoginAndName() {
        assertCode(203, req(new TestSession(), "CREATE_PROJECT|" + b64("X") + "|"));
        assertCode(101, req(alice, "CREATE_PROJECT|" + b64("   ") + "|"));
        assertCode(102, req(alice, "CREATE_PROJECT|" + b64("x".repeat(101)) + "|"));
    }

    // ---- UC-06 ----

    @Test
    void membersOwnerFirstWithOnlineFlag() {
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        long inv = Long.parseLong(ok(req(alice, "INVITE_MEMBER|1|bob")).substring(1));
        req(bob, "RESPOND_INVITE|" + inv + "|ACCEPT");
        online.remove("bob", bob); // bob goes offline
        assertEquals("|2|alice," + b64("Alice") + ",OWNER,1|bob," + b64("Bob") + ",MEMBER,0",
                ok(req(alice, "GET_MEMBERS|1")));
    }

    @Test
    void membersErrors() {
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        assertCode(402, req(alice, "GET_MEMBERS|99"));
        assertCode(301, req(bob, "GET_MEMBERS|1"));
    }

    // ---- UC-07 ----

    @Test
    void inviteSendsPersonalEventToOnlineInvitee() {
        req(alice, "CREATE_PROJECT|" + b64("Đồ án") + "|");
        assertEquals("|1", ok(req(alice, "INVITE_MEMBER|1|bob")));
        assertEquals(List.of("EVT|INVITATION|1|1|" + b64("Đồ án") + "|alice"), bob.sent);
        assertEquals(List.of(), carol.sent);
    }

    @Test
    void inviteErrorsInDesignOrder() {
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        assertCode(402, req(alice, "INVITE_MEMBER|99|bob"));    // E1
        assertCode(301, req(carol, "INVITE_MEMBER|1|bob"));     // E2 not a member
        assertCode(503, req(alice, "INVITE_MEMBER|1|alice"));   // E3
        assertCode(401, req(alice, "INVITE_MEMBER|1|nobody"));  // E4
        req(alice, "INVITE_MEMBER|1|bob");
        assertCode(502, req(alice, "INVITE_MEMBER|1|bob"));     // E6 / E7 double click
        req(bob, "RESPOND_INVITE|1|ACCEPT");
        assertCode(501, req(alice, "INVITE_MEMBER|1|bob"));     // E5
        assertCode(302, req(bob, "INVITE_MEMBER|1|carol"));     // E2 member but not owner
    }

    @Test
    void offlineInviteeGetsInvitationAtNextLogin() {
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        online.remove("carol", carol);
        req(alice, "INVITE_MEMBER|1|carol");
        TestSession carol2 = new TestSession();
        req(carol2, "LOGIN|carol|" + b64("password123"));
        assertEquals(List.of("EVT|INVITATION|1|1|" + b64("P") + "|alice"), carol2.takeAfterResponse());
    }

    // ---- UC-08 ----

    @Test
    void acceptJoinsAndTellsOtherMembers() {
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        req(alice, "INVITE_MEMBER|1|bob");
        assertEquals("|1", ok(req(bob, "RESPOND_INVITE|1|ACCEPT")));
        assertEquals(List.of("EVT|MEMBER_JOINED|1|bob|" + b64("Bob")), alice.sent);
        assertEquals("|1|1," + b64("P") + ",MEMBER,2", ok(req(bob, "GET_PROJECTS")));
        assertCode(404, req(bob, "RESPOND_INVITE|1|ACCEPT")); // E3 double click
    }

    @Test
    void declineTellsOwnerOnly() {
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        req(alice, "INVITE_MEMBER|1|bob");
        assertEquals("|1", ok(req(bob, "RESPOND_INVITE|1|DECLINE")));
        assertEquals(List.of("EVT|INVITATION_DECLINED|1|1|bob"), alice.sent);
        assertEquals("|0", ok(req(bob, "GET_PROJECTS")));
        assertEquals("|2", ok(req(alice, "INVITE_MEMBER|1|bob"))); // A2: new invitation allowed after decline
    }

    @Test
    void someoneElsesInvitationIs404() {
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        req(alice, "INVITE_MEMBER|1|bob");
        assertCode(404, req(carol, "RESPOND_INVITE|1|ACCEPT"));
        assertCode(404, req(bob, "RESPOND_INVITE|99|ACCEPT"));
        assertCode(102, req(bob, "RESPOND_INVITE|1|MAYBE"));
    }
}
