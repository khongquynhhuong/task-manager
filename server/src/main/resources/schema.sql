-- SQLite schema for the Task Management server.
-- Derived from docs/DESIGN.md (sections 7, 12 and the responses of section 14).
-- Loaded by Database.init() at every start (CREATE ... IF NOT EXISTS, so existing data is kept).
-- Database.init() removes '--' comments, then splits statements at ';' (never put ';' or '--' inside a string).
-- Timestamps are Unix epoch milliseconds set by the server; dates are 'yyyy-MM-dd' text.

-- Foreign keys are switched on per connection in Database.open() (a PRAGMA here would only
-- affect the connection that runs this file).

CREATE TABLE IF NOT EXISTS users (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    username      TEXT    NOT NULL UNIQUE,          -- ^[a-z0-9_.-]{3,32}$, unique index stops double registration (UC-01 E2)
    display_name  TEXT    NOT NULL,
    password_hash BLOB    NOT NULL,                  -- PBKDF2
    password_salt BLOB    NOT NULL,
    created_at    INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS projects (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT    NOT NULL,
    description TEXT    NOT NULL DEFAULT '',
    owner_id    INTEGER NOT NULL REFERENCES users(id),
    created_at  INTEGER NOT NULL
);

-- The owner is also a member (rule 2): inserted with role OWNER when the project is created.
CREATE TABLE IF NOT EXISTS project_members (
    project_id INTEGER NOT NULL REFERENCES projects(id),
    user_id    INTEGER NOT NULL REFERENCES users(id),
    role       TEXT    NOT NULL CHECK (role IN ('OWNER', 'MEMBER')),
    joined_at  INTEGER NOT NULL,
    PRIMARY KEY (project_id, user_id)
);

CREATE TABLE IF NOT EXISTS invitations (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id  INTEGER NOT NULL REFERENCES projects(id),
    invitee_id  INTEGER NOT NULL REFERENCES users(id),
    status      TEXT    NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    created_at  INTEGER NOT NULL
);
-- At most one PENDING invitation per (project, invitee) -> ERROR 502 even under concurrency.
CREATE UNIQUE INDEX IF NOT EXISTS one_pending_invitation
    ON invitations(project_id, invitee_id) WHERE status = 'PENDING';

CREATE TABLE IF NOT EXISTS tasks (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id  INTEGER NOT NULL REFERENCES projects(id),
    title       TEXT    NOT NULL,
    description TEXT    NOT NULL DEFAULT '',
    start_date  TEXT    NOT NULL,                    -- start_date <= due_date (rule 3)
    due_date    TEXT    NOT NULL,
    status      TEXT    NOT NULL CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED')),
    assignee_id INTEGER REFERENCES users(id),        -- NULL = not assigned ('-' on the wire)
    created_at  INTEGER NOT NULL,
    CHECK (start_date <= due_date)                   -- 'yyyy-MM-dd' text sorts like the date
);

CREATE TABLE IF NOT EXISTS comments (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    task_id    INTEGER NOT NULL REFERENCES tasks(id),
    author_id  INTEGER NOT NULL REFERENCES users(id),
    content    TEXT    NOT NULL,
    created_at INTEGER NOT NULL
);

-- Files are stored on disk as data/files/<id>.bin; the user's file name is only kept here.
CREATE TABLE IF NOT EXISTS attachments (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    task_id     INTEGER NOT NULL REFERENCES tasks(id),
    uploader_id INTEGER NOT NULL REFERENCES users(id),
    file_name   TEXT    NOT NULL,
    file_size   INTEGER NOT NULL,
    sha256_hex  TEXT    NOT NULL,
    created_at  INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS chat_messages (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    project_id INTEGER NOT NULL REFERENCES projects(id),
    sender_id  INTEGER NOT NULL REFERENCES users(id),
    content    TEXT    NOT NULL,
    created_at INTEGER NOT NULL
);
