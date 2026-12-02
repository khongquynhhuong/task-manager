package vn.hust.taskmanager.server.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import org.sqlite.SQLiteConfig;
import vn.hust.taskmanager.common.ProtocolException;

/**
 * SQLite through JDBC (jdbc:sqlite:data/taskmanager.db).
 *
 *  - creates the tables from resources/schema.sql on first start
 *  - inTransaction(work): runs work in ONE transaction (14.0: a database failure
 *    saves nothing and returns 900). Use PreparedStatement only (no string concatenation).
 *  - SQLite allows one writer at a time: keep transactions short.
 *
 * Usage in a handler (step 07+):
 * <pre>
 * long id = db.inTransaction(c -&gt; {
 *     try (PreparedStatement ps = c.prepareStatement("INSERT INTO ... VALUES (?, ?)", RETURN_GENERATED_KEYS)) {
 *         ps.setString(1, name);              // values are sent apart from the SQL text
 *         ...
 *     }
 *     if (notOwner) throw new ProtocolException(ErrorCode.NOT_PROJECT_OWNER, "...");  // -> rollback
 *     return newId;
 * });
 * </pre>
 */
public class Database {
    /** SQLite waits this long for another writer to finish instead of failing at once with SQLITE_BUSY. */
    private static final int BUSY_TIMEOUT_MS = 5_000;

    private final Path file;
    private final String url;

    /** The work of one command. May throw ProtocolException for a business error (-> rollback). */
    @FunctionalInterface
    public interface Work<T> {
        T run(Connection c) throws SQLException, ProtocolException;
    }

    /** A database failure. Unchecked, so the Dispatcher's RuntimeException branch answers 900. */
    public static class DatabaseException extends RuntimeException {
        public DatabaseException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public Database(Path file) {
        this.file = file;
        this.url = "jdbc:sqlite:" + file;
    }

    /** Creates the data folder and every table that does not exist yet. */
    public void init() {
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            String schema = readSchema();
            inTransaction(c -> {
                for (String sql : splitStatements(schema)) {
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.execute();
                    }
                }
                return null;
            });
        } catch (IOException | ProtocolException e) {
            throw new DatabaseException("cannot initialise " + file, e);
        }
    }

    /**
     * Runs work in one transaction: commit if it returns, rollback if it throws.
     * ProtocolException is passed on unchanged (the Dispatcher answers with its code);
     * SQLException becomes DatabaseException (-> 900). Nothing is half-saved either way.
     */
    public <T> T inTransaction(Work<T> work) throws ProtocolException {
        try (Connection c = open()) {
            c.setAutoCommit(false); // start a transaction: nothing is visible to others until commit()
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | ProtocolException | RuntimeException e) {
                c.rollback(); // undo every statement of this command
                throw e;
            }
        } catch (SQLException e) {
            throw new DatabaseException("database error: " + e.getMessage(), e);
        }
    }

    /** True if e was caused by a UNIQUE index (e.g. two REGISTER with the same username at the same time). */
    public static boolean isUniqueViolation(SQLException e) {
        return e.getMessage() != null && e.getMessage().contains("UNIQUE constraint failed");
    }

    /**
     * One connection per transaction: simple, each client thread has its own, and opening
     * a local SQLite file is cheap. Settings are applied to EVERY connection:
     *  - foreign_keys ON: SQLite ignores REFERENCES unless this is set per connection
     *  - busy_timeout 5 s: wait for another writer instead of failing at once
     *  - IMMEDIATE transactions: take the write lock at BEGIN. With the default DEFERRED mode two
     *    threads can both read, then both ask to write, and SQLite fails one with SQLITE_BUSY
     *    at once (deadlock, busy_timeout does not help) -> 900 instead of 201 in UC-01 E2.
     */
    private Connection open() throws SQLException {
        SQLiteConfig config = new SQLiteConfig();
        config.enforceForeignKeys(true);
        config.setBusyTimeout(BUSY_TIMEOUT_MS);
        config.setTransactionMode(SQLiteConfig.TransactionMode.IMMEDIATE);
        return DriverManager.getConnection(url, config.toProperties());
    }

    private static String readSchema() throws IOException {
        try (InputStream in = Database.class.getResourceAsStream("/schema.sql")) {
            if (in == null) throw new IOException("schema.sql not found on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** Removes "--" comments, then splits at ';'. Package-private for the test. */
    static java.util.List<String> splitStatements(String script) {
        StringBuilder noComments = new StringBuilder();
        for (String line : script.split("\n")) {
            int dash = line.indexOf("--");
            noComments.append(dash >= 0 ? line.substring(0, dash) : line).append('\n');
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String sql : noComments.toString().split(";")) {
            if (!sql.isBlank()) out.add(sql.trim());
        }
        return out;
    }
}
