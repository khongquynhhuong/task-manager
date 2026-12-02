package vn.hust.taskmanager.server;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.handlers.AuthHandler;

/** UC-01 and UC-02 through the Dispatcher, exactly as a request from the socket. */
class AuthHandlerTest {
    @TempDir
    Path dir;
    private Database db;
    private OnlineRegistry online;
    private Dispatcher dispatcher;

    @BeforeEach
    void setUp() {
        db = new Database(dir.resolve("t.db"));
        db.init();
        online = new OnlineRegistry(db);
        dispatcher = new Dispatcher();
        new AuthHandler(db, online).registerAll(dispatcher);
    }

    private static String b64(String s) {
        return Base64Url.encodeText(s);
    }

    private String register(Session s, long id, String user, String pw, String name) {
        return dispatcher.dispatch(s, "REQ|" + id + "|REGISTER|" + user + "|" + b64(pw) + "|" + b64(name));
    }

    private String login(Session s, long id, String user, String pw) {
        return dispatcher.dispatch(s, "REQ|" + id + "|LOGIN|" + user + "|" + b64(pw));
    }

    // ---- UC-01 ----

    @Test
    void registerReturnsIdAndStaysLoggedOut() {
        TestSession s = new TestSession();
        assertEquals("RES|1|OK|1", register(s, 1, "alice", "password123", "  Alice Nguyễn  "));
        assertFalse(s.isLoggedIn());
        assertEquals("RES|2|OK|2", register(s, 2, "bob", "password123", "Bob"));
    }

    @Test
    void duplicateUsernameIs201() {
        TestSession s = new TestSession();
        register(s, 1, "alice", "password123", "Alice");
        assertTrue(register(s, 2, "alice", "otherpass1", "Alice 2").startsWith("RES|2|ERROR|201|"));
    }

    @Test
    void twoRegistersAtTheSameMomentOneWinsOtherGets201() throws Exception {
        // E2: many threads race for the same username -> exactly one OK, the rest 201 (never 900).
        // Repeated with 20 different names because a race does not show up on every run.
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            for (int round = 0; round < 20; round++) {
                String name = "same" + round;
                List<Callable<String>> jobs = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    long id = i + 1;
                    jobs.add(() -> register(new TestSession(), id, name, "password123", "Same"));
                }
                List<String> results = new ArrayList<>();
                for (Future<String> f : pool.invokeAll(jobs)) results.add(f.get());
                assertEquals(1, results.stream().filter(r -> r.contains("|OK|")).count(), results.toString());
                assertEquals(3, results.stream().filter(r -> r.contains("|ERROR|201|")).count(), results.toString());
            }
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void registerWhileLoggedInIs204() {
        TestSession s = new TestSession();
        register(s, 1, "alice", "password123", "Alice");
        login(s, 2, "alice", "password123");
        assertTrue(register(s, 3, "bob", "password123", "Bob").startsWith("RES|3|ERROR|204|"));
    }

    // ---- UC-02 ----

    @Test
    void loginOkReturnsIdAndDisplayNameAndGoesOnline() {
        TestSession s = new TestSession();
        register(s, 1, "alice", "password123", "  Alice Nguyễn  ");
        assertEquals("RES|2|OK|1|" + b64("Alice Nguyễn"), login(s, 2, "alice", "password123")); // trimmed
        assertTrue(s.isLoggedIn());
        assertSame(s, online.get("alice"));
    }

    @Test
    void wrongPasswordAndUnknownUserBothGive202() {
        TestSession s = new TestSession();
        register(s, 1, "alice", "password123", "Alice");
        assertTrue(login(s, 2, "alice", "wrongpass").startsWith("RES|2|ERROR|202|"));
        assertTrue(login(s, 3, "nobody", "password123").startsWith("RES|3|ERROR|202|"));
        assertFalse(s.isLoggedIn());
        assertFalse(online.isOnline("alice"));
    }

    @Test
    void newLoginReplacesOldSession() {
        TestSession first = new TestSession();
        TestSession second = new TestSession();
        register(first, 1, "alice", "password123", "Alice");
        login(first, 2, "alice", "password123");

        assertTrue(login(second, 1, "alice", "password123").startsWith("RES|1|OK|"));

        assertEquals(List.of("EVT|SESSION_REPLACED"), first.sent);
        assertNotNull(first.closedReason);
        assertSame(second, online.get("alice"));
    }

    @Test
    void pendingInvitationsAreQueuedAfterTheOk() throws Exception {
        TestSession s = new TestSession();
        register(s, 1, "alice", "password123", "Alice");  // user 1, owner
        register(s, 2, "bob", "password123", "Bob");      // user 2, invitee
        db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO projects (name, owner_id, created_at) VALUES (?, 1, 0)")) {
                ps.setString(1, "Đồ án");
                ps.executeUpdate();
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO invitations"
                    + " (project_id, invitee_id, status, created_at) VALUES (1, 2, 'PENDING', 0)")) {
                ps.executeUpdate();
            }
            return null;
        });

        assertTrue(login(s, 3, "bob", "password123").startsWith("RES|3|OK|2|"));
        assertEquals(List.of("EVT|INVITATION|1|1|" + b64("Đồ án") + "|alice"), s.takeAfterResponse());
    }

    @Test
    void failedLoginQueuesNothing() {
        TestSession s = new TestSession();
        login(s, 1, "nobody", "password123");
        assertEquals(List.of(), s.takeAfterResponse());
    }
}
