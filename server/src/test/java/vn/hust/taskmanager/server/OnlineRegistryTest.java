package vn.hust.taskmanager.server;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.server.db.Database;

class OnlineRegistryTest {
    @TempDir
    Path dir;
    private Database db;
    private OnlineRegistry online;

    @BeforeEach
    void setUp() throws Exception {
        db = new Database(dir.resolve("t.db"));
        db.init();
        online = new OnlineRegistry(db);
        // users 1 alice (owner), 2 bob (member), 3 carol (member), 4 dave (not a member); project 1
        db.inTransaction(c -> {
            for (String u : List.of("alice", "bob", "carol", "dave")) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO users (username, display_name,"
                        + " password_hash, password_salt, created_at) VALUES (?, ?, x'00', x'00', 0)")) {
                    ps.setString(1, u);
                    ps.setString(2, u);
                    ps.executeUpdate();
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO projects (name, owner_id, created_at) VALUES ('P', 1, 0)")) {
                ps.executeUpdate();
            }
            for (long[] m : new long[][] {{1, 0}, {2, 1}, {3, 1}}) {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO project_members"
                        + " (project_id, user_id, role, joined_at) VALUES (1, ?, ?, 0)")) {
                    ps.setLong(1, m[0]);
                    ps.setString(2, m[1] == 0 ? "OWNER" : "MEMBER");
                    ps.executeUpdate();
                }
            }
            return null;
        });
    }

    @Test
    void eventGoesToOtherOnlineMembersOnly() throws Exception {
        TestSession alice = new TestSession(1, "alice");
        TestSession bob = new TestSession(2, "bob");
        TestSession dave = new TestSession(4, "dave");
        online.put("alice", alice);
        online.put("bob", bob);
        online.put("dave", dave);
        // carol is a member but offline

        online.sendToProjectMembers(1, 1, "EVT|TASK_CREATED|1|5");

        assertEquals(List.of(), alice.sent);                          // the sender
        assertEquals(List.of("EVT|TASK_CREATED|1|5"), bob.sent);      // online member
        assertEquals(List.of(), dave.sent);                           // not a member
    }

    @Test
    void sendToUserOnlyIfOnline() {
        TestSession bob = new TestSession(2, "bob");
        online.put("bob", bob);
        online.sendToUser("bob", "EVT|INVITATION|1|1|UA|alice");
        online.sendToUser("carol", "EVT|INVITATION|2|1|UA|alice"); // offline: nothing, no error
        assertEquals(1, bob.sent.size());
    }

    @Test
    void oldSessionClosingDoesNotRemoveNewOne() {
        TestSession oldS = new TestSession(1, "alice");
        TestSession newS = new TestSession(1, "alice");
        assertNull(online.put("alice", oldS));
        assertSame(oldS, online.put("alice", newS)); // new login returns the replaced one
        online.remove("alice", oldS);                // old connection cleans up later
        assertSame(newS, online.get("alice"));       // new session still online
        online.remove("alice", newS);
        assertFalse(online.isOnline("alice"));
    }
}
