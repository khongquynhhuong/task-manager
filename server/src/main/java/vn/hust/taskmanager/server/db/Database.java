package vn.hust.taskmanager.server.db;

/**
 * SQLite through JDBC (jdbc:sqlite:data/taskmanager.db).
 *
 *  - creates the tables from resources/schema.sql on first start
 *  - inTransaction(work): runs work in ONE transaction (14.0: a database failure
 *    saves nothing and returns 900). Use PreparedStatement only (no string concatenation).
 *  - SQLite allows one writer at a time: keep transactions short.
 *
 * STEP 06 - implement.
 */
public class Database {
    // TODO STEP 06
}
