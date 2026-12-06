package vn.hust.taskmanager.server;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.handlers.AuthHandler;
import vn.hust.taskmanager.server.handlers.CommentHandler;
import vn.hust.taskmanager.server.handlers.MemberHandler;
import vn.hust.taskmanager.server.handlers.ProjectHandler;
import vn.hust.taskmanager.server.handlers.TaskHandler;

/**
 * UC-12, UC-13, UC-14 through the Dispatcher.
 * alice owns project 1, bob and dave are members, carol is not. Task 1 is assigned to bob, task 2 to nobody.
 */
class TaskDetailHandlerTest {
    @TempDir
    Path dir;
    private Database db;
    private Dispatcher dispatcher;
    private TestSession alice;
    private TestSession bob;
    private TestSession carol;
    private TestSession dave;
    private long nextId = 100;

    @BeforeEach
    void setUp() {
        db = new Database(dir.resolve("t.db"));
        db.init();
        OnlineRegistry online = new OnlineRegistry(db);
        dispatcher = new Dispatcher();
        new AuthHandler(db, online).registerAll(dispatcher);
        new ProjectHandler(db).registerAll(dispatcher);
        new MemberHandler(db, online).registerAll(dispatcher);
        new TaskHandler(db, online).registerAll(dispatcher);
        new CommentHandler(db, online).registerAll(dispatcher);
        alice = user("alice", "Alice");
        bob = user("bob", "Bob");
        carol = user("carol", "Carol");
        dave = user("dave", "Dave");
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        req(alice, "INVITE_MEMBER|1|bob");
        req(bob, "RESPOND_INVITE|1|ACCEPT");
        req(alice, "INVITE_MEMBER|1|dave");
        req(dave, "RESPOND_INVITE|2|ACCEPT");
        req(alice, "CREATE_TASK|1|" + b64("T1") + "||2026-12-01|2026-12-05");
        req(alice, "CREATE_TASK|1|" + b64("T2") + "||2026-12-01|2026-12-05");
        req(alice, "ASSIGN_TASK|1|bob");
        for (TestSession s : List.of(alice, bob, carol, dave)) s.sent.clear();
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

    // ---- UC-13 ----

    @Test
    void assigneeChangesStatusAndOthersAreTold() {
        assertEquals("|1|IN_PROGRESS", ok(req(bob, "UPDATE_TASK_STATUS|1|IN_PROGRESS")));
        assertEquals(List.of("EVT|TASK_STATUS_CHANGED|1|1|IN_PROGRESS|bob"), alice.sent);
        assertEquals(List.of("EVT|TASK_STATUS_CHANGED|1|1|IN_PROGRESS|bob"), dave.sent);
        assertEquals(List.of(), bob.sent);                                    // sender gets the RES
        assertEquals(List.of(), carol.sent);
        assertTrue(ok(req(alice, "GET_TASKS|1")).contains(",IN_PROGRESS,bob"));
    }

    @Test
    void ownerMayChangeAnyTaskAndReopen() {
        assertEquals("|1|COMPLETED", ok(req(alice, "UPDATE_TASK_STATUS|1|COMPLETED")));
        assertEquals("|1|NOT_STARTED", ok(req(alice, "UPDATE_TASK_STATUS|1|NOT_STARTED")));    // A1 reopen
        assertEquals("|2|IN_PROGRESS", ok(req(alice, "UPDATE_TASK_STATUS|2|IN_PROGRESS")));    // A3 unassigned
    }

    @Test
    void sameStatusIsOkWithoutEvent() {
        assertEquals("|1|NOT_STARTED", ok(req(bob, "UPDATE_TASK_STATUS|1|NOT_STARTED")));      // A2
        assertEquals(List.of(), alice.sent);
    }

    @Test
    void statusExceptionFlows() {
        assertCode(303, req(dave, "UPDATE_TASK_STATUS|1|COMPLETED"));        // E1 member, not assignee
        assertCode(303, req(bob, "UPDATE_TASK_STATUS|2|COMPLETED"));         // A3 unassigned: only the owner
        req(alice, "ASSIGN_TASK|1|dave");
        assertCode(303, req(bob, "UPDATE_TASK_STATUS|1|COMPLETED"));         // E1 reassigned meanwhile
        assertCode(102, req(alice, "UPDATE_TASK_STATUS|1|DONE"));            // E2
        assertCode(102, req(alice, "UPDATE_TASK_STATUS|1|completed"));
        assertCode(403, req(alice, "UPDATE_TASK_STATUS|99|COMPLETED"));      // E3
        assertCode(301, req(carol, "UPDATE_TASK_STATUS|1|COMPLETED"));       // E4
        assertTrue(ok(req(alice, "GET_TASKS|1")).contains(",NOT_STARTED,dave"));
    }

    // ---- UC-14 ----

    @Test
    void addCommentStoresTrimmedAndPushes() {
        String[] r = ok(req(dave, "ADD_COMMENT|1|" + b64("  Xin chào | dòng 1\ndòng 2  "))).substring(1).split("\\|");
        assertEquals("1", r[0]);                                              // commentId
        long ts = Long.parseLong(r[1]);
        assertTrue(Math.abs(System.currentTimeMillis() - ts) < 5000);         // server time
        String evt = "EVT|COMMENT_ADDED|1|1|1|dave|" + b64("Xin chào | dòng 1\ndòng 2") + "|" + ts;
        assertEquals(List.of(evt), alice.sent);
        assertEquals(List.of(evt), bob.sent);
        assertEquals(List.of(), dave.sent);
        assertEquals(List.of(), carol.sent);
    }

    @Test
    void addCommentExceptionFlows() {
        assertCode(101, req(bob, "ADD_COMMENT|1|" + b64("   ")));              // E1
        assertCode(102, req(bob, "ADD_COMMENT|1|" + b64("x".repeat(2001))));   // E2 too long
        assertCode(102, req(bob, "ADD_COMMENT|1|" + b64("a\u0000b")));          // E2 control character
        assertCode(100, req(bob, "ADD_COMMENT|1|abc=="));                       // bad Base64URL
        assertCode(403, req(bob, "ADD_COMMENT|99|" + b64("hi")));               // E3
        assertCode(301, req(carol, "ADD_COMMENT|1|" + b64("hi")));              // E4
        assertEquals("|0", ok(req(bob, "GET_COMMENTS|1")));
    }

    // ---- UC-12 ----

    @Test
    void commentsOldestFirstPerTask() {
        req(bob, "ADD_COMMENT|1|" + b64("first"));
        req(alice, "ADD_COMMENT|2|" + b64("other task"));
        req(alice, "ADD_COMMENT|1|" + b64("second"));
        String[] list = ok(req(dave, "GET_COMMENTS|1")).substring(1).split("\\|");
        assertEquals("2", list[0]);
        assertTrue(list[1].startsWith("1,bob," + b64("first") + ","), list[1]);
        assertTrue(list[2].startsWith("3,alice," + b64("second") + ","), list[2]);
        assertEquals(4, list[1].split(",").length);
        assertTrue(ok(req(dave, "GET_COMMENTS|2")).startsWith("|1|2,alice,"));  // only that task's comments
    }

    @Test
    void attachmentsNewestFirst() throws Exception {
        assertEquals("|0", ok(req(bob, "GET_ATTACHMENTS|1")));                // A1: no files
        db.inTransaction(c -> {                                               // uploads come in STEP 14
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO attachments"
                    + " (task_id, uploader_id, file_name, file_size, sha256_hex, created_at) VALUES (1, ?, ?, ?, ?, ?)")) {
                for (int i = 1; i <= 2; i++) {
                    ps.setLong(1, i);
                    ps.setString(2, "báo cáo " + i + ".pdf");
                    ps.setLong(3, 1000L * i);
                    ps.setString(4, "0".repeat(64));
                    ps.setLong(5, 1764579600000L + i);
                    ps.executeUpdate();
                }
            }
            return null;
        });
        assertEquals("|2|2," + b64("báo cáo 2.pdf") + ",2000,bob,1764579600002"
                        + "|1," + b64("báo cáo 1.pdf") + ",1000,alice,1764579600001",
                ok(req(dave, "GET_ATTACHMENTS|1")));
    }

    @Test
    void descriptionIsLoadedWhenATaskIsOpened() {
        String text = "Bước 1: thiết kế | bước 2: code\nDòng 2";
        req(alice, "CREATE_TASK|1|" + b64("T3") + "|" + b64(text) + "|2026-12-01|2026-12-05");   // task 3
        assertEquals("|" + b64(text), ok(req(dave, "GET_TASK_DESCRIPTION|3")));                  // any member
        String empty = req(bob, "GET_TASK_DESCRIPTION|1");                                       // A1: none
        assertTrue(empty.endsWith("|OK|"), empty);
        assertEquals("", ok(empty).substring(1));
    }

    @Test
    void detailExceptionFlows() {
        assertCode(403, req(bob, "GET_COMMENTS|99"));                          // E1
        assertCode(403, req(bob, "GET_ATTACHMENTS|99"));
        assertCode(403, req(bob, "GET_TASK_DESCRIPTION|99"));
        assertCode(301, req(carol, "GET_COMMENTS|1"));                         // E2
        assertCode(301, req(carol, "GET_ATTACHMENTS|1"));
        assertCode(301, req(carol, "GET_TASK_DESCRIPTION|1"));
        assertCode(101, req(bob, "GET_TASK_DESCRIPTION|"));
        assertCode(203, req(new TestSession(), "GET_COMMENTS|1"));
    }
}
