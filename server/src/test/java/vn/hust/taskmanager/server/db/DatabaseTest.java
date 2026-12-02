package vn.hust.taskmanager.server.db;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.ProtocolException;

class DatabaseTest {
    @TempDir
    Path dir;
    private Database db;

    @BeforeEach
    void setUp() {
        db = new Database(dir.resolve("data").resolve("taskmanager.db"));
        db.init();
    }

    private static void insertUser(Connection c, String username) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "INSERT INTO users (username, display_name, password_hash, password_salt, created_at)"
                        + " VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, username);
            ps.setString(2, username);
            ps.setBytes(3, new byte[] {1});
            ps.setBytes(4, new byte[] {2});
            ps.setLong(5, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    private int countUsers() throws ProtocolException {
        return db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM users");
                 ResultSet rs = ps.executeQuery()) {
                return rs.getInt(1);
            }
        });
    }

    @Test
    void initCreatesFileAndTablesAndCanRunTwice() throws Exception {
        assertTrue(Files.exists(dir.resolve("data").resolve("taskmanager.db")));
        db.init(); // second start: IF NOT EXISTS, no error
        assertEquals(0, countUsers());
    }

    @Test
    void commitKeepsData() throws Exception {
        db.inTransaction(c -> { insertUser(c, "alice"); return null; });
        assertEquals(1, countUsers());
    }

    @Test
    void failureHalfWaySavesNothing() throws Exception {
        // first insert works, second one breaks the UNIQUE username -> the first is rolled back too
        assertThrows(Database.DatabaseException.class, () -> db.inTransaction(c -> {
            insertUser(c, "alice");
            insertUser(c, "alice");
            return null;
        }));
        assertEquals(0, countUsers());
    }

    @Test
    void businessErrorRollsBackAndKeepsItsCode() throws Exception {
        ProtocolException e = assertThrows(ProtocolException.class, () -> db.inTransaction(c -> {
            insertUser(c, "alice");
            throw new ProtocolException(ErrorCode.NOT_PROJECT_OWNER, "only the owner");
        }));
        assertEquals(ErrorCode.NOT_PROJECT_OWNER, e.error());
        assertEquals(0, countUsers());
    }

    @Test
    void uniqueViolationIsRecognised() throws Exception {
        db.inTransaction(c -> { insertUser(c, "alice"); return null; });
        Database.DatabaseException e = assertThrows(Database.DatabaseException.class,
                () -> db.inTransaction(c -> { insertUser(c, "alice"); return null; }));
        assertTrue(Database.isUniqueViolation((SQLException) e.getCause()));
    }

    @Test
    void foreignKeysAreEnforced() {
        // project owned by user 999 who does not exist
        assertThrows(Database.DatabaseException.class, () -> db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO projects (name, owner_id, created_at) VALUES (?, ?, ?)")) {
                ps.setString(1, "P");
                ps.setLong(2, 999);
                ps.setLong(3, 0);
                return ps.executeUpdate();
            }
        }));
    }

    @Test
    void sqlInjectionIsJustText() throws Exception {
        String evil = "x'); DROP TABLE users; --";
        db.inTransaction(c -> { insertUser(c, evil); return null; });
        String stored = db.inTransaction(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT username FROM users WHERE username = ?")) {
                ps.setString(1, evil);
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next() ? rs.getString(1) : null;
                }
            }
        });
        assertEquals(evil, stored);   // stored as a value, table still there
        assertEquals(1, countUsers());
    }

    @Test
    void splitRemovesCommentsWithSemicolons() {
        var parts = Database.splitStatements("-- a; b\nCREATE TABLE t (x INT); -- c;\n\nCREATE TABLE u (y INT);");
        assertEquals(java.util.List.of("CREATE TABLE t (x INT)", "CREATE TABLE u (y INT)"), parts);
    }
}
