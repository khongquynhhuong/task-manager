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
import vn.hust.taskmanager.server.handlers.TaskHandler;

/** UC-09, UC-10, UC-11 through the Dispatcher. alice owns project 1, bob is a member, carol is not. */
class TaskHandlerTest {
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
        new TaskHandler(db, online).registerAll(dispatcher);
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

    private static String ok(String res) {
        assertTrue(res.contains("|OK"), res);
        return res.substring(res.indexOf("|OK") + 3);
    }

    private static void assertCode(int code, String res) {
        assertTrue(res.contains("|ERROR|" + code + "|"), res);
    }

    private String create(String title, String start, String due) {
        return req(alice, "CREATE_TASK|1|" + b64(title) + "||" + start + "|" + due);
    }

    // ---- UC-09 ----

    @Test
    void createStoresTrimmedTitleAndTellsOtherMembers() {
        assertEquals("|1", ok(req(alice, "CREATE_TASK|1|" + b64("  Thiết kế DB  ") + "|"
                + b64("schema + index") + "|2026-12-01|2026-12-05")));
        assertEquals(List.of("EVT|TASK_CREATED|1|1|" + b64("Thiết kế DB") + "|2026-12-01|2026-12-05|NOT_STARTED|-"),
                bob.sent);
        assertEquals(List.of(), alice.sent);   // the sender gets the RES, not the event
        assertEquals(List.of(), carol.sent);   // not a member
    }

    @Test
    void createAlternativeFlows() {
        assertEquals("|1", ok(create("Empty description", "2026-12-01", "2026-12-02")));   // A1
        assertEquals("|2", ok(create("One-day task", "2026-12-03", "2026-12-03")));        // A2
        assertEquals("|3", ok(create("Done last year", "2025-01-01", "2025-01-10")));      // A3 past dates
    }

    @Test
    void createExceptionFlows() {
        assertCode(101, req(alice, "CREATE_TASK|1|" + b64("   ") + "||2026-12-01|2026-12-02")); // E1 title
        assertCode(101, req(alice, "CREATE_TASK|1|" + b64("T") + "|||2026-12-02"));           // E1 date
        assertCode(102, create("T", "2026-12-05", "2026-12-01"));                           // E2 start > due
        assertCode(102, create("T", "2026-02-30", "2026-03-01"));                           // E2 impossible date
        assertCode(102, create("T", "2026-1-5", "2026-03-01"));                             // E2 format
        assertCode(102, create("x".repeat(201), "2026-12-01", "2026-12-02"));               // E2 too long
        assertCode(402, req(alice, "CREATE_TASK|99|" + b64("T") + "||2026-12-01|2026-12-02")); // E3
        assertCode(301, req(carol, "CREATE_TASK|1|" + b64("T") + "||2026-12-01|2026-12-02")); // E4 not a member
        assertCode(302, req(bob, "CREATE_TASK|1|" + b64("T") + "||2026-12-01|2026-12-02"));   // E4 not the owner
        assertCode(203, req(new TestSession(), "CREATE_TASK|1|" + b64("T") + "||2026-12-01|2026-12-02"));
        assertEquals("|0", ok(req(alice, "GET_TASKS|1")));                                   // nothing stored
        assertEquals(List.of(), bob.sent);                                                   // nothing pushed
    }

    // ---- UC-10 ----

    @Test
    void assignTellsOtherMembersAndShowsInList() {
        create("T", "2026-12-01", "2026-12-02");
        bob.sent.clear();
        assertEquals("|1", ok(req(alice, "ASSIGN_TASK|1|bob")));
        assertEquals(List.of("EVT|TASK_ASSIGNED|1|1|bob"), bob.sent);
        assertEquals(List.of(), alice.sent);
        assertEquals("|1|1," + b64("T") + ",2026-12-01,2026-12-02,NOT_STARTED,bob", ok(req(bob, "GET_TASKS|1")));
    }

    @Test
    void assignAlternativeFlows() {
        create("T", "2026-12-01", "2026-12-02");
        req(alice, "ASSIGN_TASK|1|bob");
        bob.sent.clear();
        assertEquals("|1", ok(req(alice, "ASSIGN_TASK|1|bob")));          // A3 same assignee: OK, no event
        assertEquals(List.of(), bob.sent);
        assertEquals("|1", ok(req(alice, "ASSIGN_TASK|1|alice")));        // A1 reassign, A2 owner to self
        assertEquals(List.of("EVT|TASK_ASSIGNED|1|1|alice"), bob.sent);
    }

    @Test
    void assignExceptionFlows() {
        create("T", "2026-12-01", "2026-12-02");
        assertCode(403, req(alice, "ASSIGN_TASK|99|bob"));                // E1
        assertCode(301, req(carol, "ASSIGN_TASK|1|bob"));                 // E2 not a member
        assertCode(302, req(bob, "ASSIGN_TASK|1|bob"));                   // E2 not the owner
        assertCode(401, req(alice, "ASSIGN_TASK|1|nobody"));              // E3
        assertCode(304, req(alice, "ASSIGN_TASK|1|carol"));               // E4
        assertCode(102, req(alice, "ASSIGN_TASK|1|Bob"));                 // username rule
        assertTrue(ok(req(alice, "GET_TASKS|1")).endsWith(",NOT_STARTED,-"));   // still unassigned
    }

    // ---- UC-11 GET_TASKS ----

    @Test
    void listOrderedByStartDateThenId() {
        create("C", "2026-12-10", "2026-12-12");
        create("A", "2026-12-01", "2026-12-05");
        create("B", "2026-12-10", "2026-12-11");
        assertEquals("|3"
                        + "|2," + b64("A") + ",2026-12-01,2026-12-05,NOT_STARTED,-"
                        + "|1," + b64("C") + ",2026-12-10,2026-12-12,NOT_STARTED,-"
                        + "|3," + b64("B") + ",2026-12-10,2026-12-11,NOT_STARTED,-",
                ok(req(bob, "GET_TASKS|1")));
    }

    @Test
    void listErrors() {
        assertCode(402, req(alice, "GET_TASKS|99"));                      // E1
        assertCode(301, req(carol, "GET_TASKS|1"));                       // E2
    }
}
