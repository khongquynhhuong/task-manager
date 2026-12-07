package vn.hust.taskmanager.server.handlers;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.MessageCodec;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.WireLog;
import vn.hust.taskmanager.server.Dispatcher;
import vn.hust.taskmanager.server.OnlineRegistry;
import vn.hust.taskmanager.server.Session;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.files.FileStore;

/**
 * UC-15 Attach file (STEP 14): UPLOAD_START, UPLOAD_CHUNK, UPLOAD_END, UPLOAD_ABORT.
 * UC-16 Download file (STEP 15): DOWNLOAD_START, DOWNLOAD_CHUNK - stateless, the client pulls
 * chunk by chunk and may ask for any chunk again (resume after a reconnect, A1).
 * UC-20 Delete file: DELETE_ATTACHMENT, by the uploader or the project owner.
 *
 * Files travel as Base64URL chunks of 64 KB raw inside normal REQ lines (about 87,400 characters,
 * under the 128 KB line limit), one chunk per request, stop-and-wait. Events and other requests
 * can arrive between two chunks because every response is matched by requestId (A4).
 * The Dispatcher has already checked the field rules (Base64URL, fileSize &gt;= 1, SHA-256 format...);
 * the transfer rules (601, 602, 603, 604, 406) are checked here and in FileStore.
 */
public final class FileHandler {
    private final Database db;
    private final OnlineRegistry online;
    private final FileStore files;

    public FileHandler(Database db, OnlineRegistry online, FileStore files) {
        this.db = db;
        this.online = online;
        this.files = files;
        online.addLogoutListener(files::discardAll);   // E8: connection lost / logout -> uploads deleted
    }

    public void registerAll(Dispatcher dispatcher) {
        dispatcher.register(Command.UPLOAD_START, this::start);
        dispatcher.register(Command.UPLOAD_CHUNK, this::chunk);
        dispatcher.register(Command.UPLOAD_END, this::end);
        dispatcher.register(Command.UPLOAD_ABORT, this::abort);
        dispatcher.register(Command.DOWNLOAD_START, this::downloadStart);
        dispatcher.register(Command.DOWNLOAD_CHUNK, this::downloadChunk);
        dispatcher.register(Command.DELETE_ATTACHMENT, this::delete);
    }

    /** ceil(fileSize / 65,536) */
    static long chunksFor(long fileSize) {
        return (fileSize + Protocol.CHUNK_SIZE - 1) / Protocol.CHUNK_SIZE;
    }

    /** REQ|id|UPLOAD_START|taskId|b64 fileName|fileSize|totalChunks -> RES|id|OK|uploadId */
    List<String> start(Session session, Message request) throws ProtocolException {
        long taskId = Long.parseLong(request.field(0));
        String fileName = Base64Url.decodeText(request.field(1));
        long fileSize = Long.parseLong(request.field(2));
        long totalChunks = Long.parseLong(request.field(3));

        if (fileSize > Protocol.MAX_FILE_SIZE) {
            throw new ProtocolException(ErrorCode.FILE_TOO_LARGE, "file larger than 10 MB");      // E1
        }
        if (totalChunks != chunksFor(fileSize)) {
            throw new ProtocolException(ErrorCode.INVALID_INPUT,
                    "totalChunks must be " + chunksFor(fileSize) + " for " + fileSize + " bytes"); // E2
        }
        long projectId = db.inTransaction(c ->                                                   // E3 403 / 301, E10 303
                Access.requireAssigneeOrOwner(c, taskId, session.userId()).projectId());
        FileStore.Upload u = files.start(session, taskId, projectId, fileName, fileSize, (int) totalChunks);
        return List.of(Long.toString(u.id));
    }

    /** REQ|id|UPLOAD_CHUNK|uploadId|chunkIndex|b64 data -> RES|id|OK|chunkIndex */
    List<String> chunk(Session session, Message request) throws ProtocolException {
        FileStore.Upload u = files.get(session, Long.parseLong(request.field(0)));                // E5 406
        long index = Long.parseLong(request.field(1));
        files.writeChunk(u, index, Base64Url.decodeBytes(request.field(2)));                      // E4 602
        return List.of(Long.toString(index));
    }

    /**
     * REQ|id|UPLOAD_END|uploadId|sha256Hex -> RES|id|OK|fileId
     * + EVT|FILE_ATTACHED|projectId|taskId|fileId|b64 fileName|fileSize|uploaderUsername to the other members.
     */
    List<String> end(Session session, Message request) throws ProtocolException {
        FileStore.Upload u = files.get(session, Long.parseLong(request.field(0)));                // 406
        String clientSha = request.field(1);

        int missing = files.missingChunks(u);
        if (missing > 0) {                                                                        // E6: stays open
            throw new ProtocolException(ErrorCode.UPLOAD_INCOMPLETE, missing + " chunk(s) missing");
        }
        if (!files.sha256(u).equals(clientSha)) {                                                 // E7
            files.discard(u, "SHA-256 mismatch");
            throw new ProtocolException(ErrorCode.CHECKSUM_MISMATCH, "SHA-256 of the received file differs");
        }

        long fileId;
        try {
            fileId = db.inTransaction(c -> {
                Access.requireAssigneeOrOwner(c, u.taskId, session.userId());   // E10: reassigned meanwhile
                long id;
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO attachments"
                                + " (task_id, uploader_id, file_name, file_size, sha256_hex, created_at)"
                                + " VALUES (?, ?, ?, ?, ?, ?)", Statement.RETURN_GENERATED_KEYS)) {
                    ps.setLong(1, u.taskId);
                    ps.setLong(2, session.userId());
                    ps.setString(3, u.fileName);
                    ps.setLong(4, u.fileSize);
                    ps.setString(5, clientSha);
                    ps.setLong(6, System.currentTimeMillis());
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        id = keys.getLong(1);
                    }
                }
                try {
                    files.finish(u, id);        // inside the transaction: a failed move rolls the row back
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return id;
            });
        } catch (ProtocolException | RuntimeException e) {
            files.discard(u, "could not be stored: " + e.getMessage());                          // E9
            throw e;
        }

        online.sendToProjectMembers(u.projectId, session.userId(), MessageCodec.event("FILE_ATTACHED",
                Long.toString(u.projectId), Long.toString(u.taskId), Long.toString(fileId),
                Base64Url.encodeText(u.fileName), Long.toString(u.fileSize), session.username()));
        return List.of(Long.toString(fileId));
    }

    // ---------------------------------------------------------------- UC-16 download

    /** One attachment row, after the access checks. */
    private record StoredFile(long id, String fileName, long fileSize, String sha256Hex) {
        int totalChunks() {
            return (int) chunksFor(fileSize);
        }
    }

    /** E1 405 if the file does not exist, E2 301 if the sender is not a member of its project. */
    private StoredFile requireFile(Session session, long fileId) throws ProtocolException {
        return db.inTransaction(c -> {
            long projectId;
            StoredFile f;
            try (PreparedStatement ps = c.prepareStatement("SELECT a.file_name, a.file_size, a.sha256_hex, t.project_id"
                    + " FROM attachments a JOIN tasks t ON t.id = a.task_id WHERE a.id = ?")) {
                ps.setLong(1, fileId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new ProtocolException(ErrorCode.FILE_NOT_FOUND, "file not found");
                    f = new StoredFile(fileId, rs.getString(1), rs.getLong(2), rs.getString(3));
                    projectId = rs.getLong(4);
                }
            }
            Access.requireMember(c, projectId, session.userId());
            return f;
        });
    }

    /** E4: the row exists but the file is gone from the server's disk -> 900. */
    private static ProtocolException missingOnDisk(StoredFile f, IOException e) {
        WireLog.socket("file " + f.id() + " cannot be read: " + e.getMessage());
        return new ProtocolException(ErrorCode.INTERNAL_ERROR, "file missing on the server");
    }

    /** REQ|id|DOWNLOAD_START|fileId -> RES|id|OK|b64 fileName|fileSize|totalChunks|sha256Hex */
    List<String> downloadStart(Session session, Message request) throws ProtocolException {
        StoredFile f = requireFile(session, Long.parseLong(request.field(0)));
        try {
            if (Files.size(files.storedFile(f.id())) != f.fileSize()) {
                throw new IOException("size on disk differs from " + f.fileSize());
            }
        } catch (IOException e) {
            throw missingOnDisk(f, e);                                                            // E4
        }
        return List.of(Base64Url.encodeText(f.fileName()), Long.toString(f.fileSize()),
                Integer.toString(f.totalChunks()), f.sha256Hex());
    }

    /** REQ|id|DOWNLOAD_CHUNK|fileId|chunkIndex -> RES|id|OK|chunkIndex|b64 data */
    List<String> downloadChunk(Session session, Message request) throws ProtocolException {
        StoredFile f = requireFile(session, Long.parseLong(request.field(0)));                   // checked every chunk
        long index = Long.parseLong(request.field(1));
        if (index >= f.totalChunks()) {
            throw new ProtocolException(ErrorCode.INVALID_CHUNK,
                    "chunkIndex must be 0.." + (f.totalChunks() - 1) + ", got " + index);           // E3
        }
        byte[] data;
        try {
            data = files.readChunk(f.id(), f.fileSize(), (int) index);
        } catch (IOException e) {
            throw missingOnDisk(f, e);                                                            // E4
        }
        return List.of(Long.toString(index), Base64Url.encodeBytes(data));
    }

    // ---------------------------------------------------------------- UC-20 delete

    /** What the delete needs to know about the file, read inside the transaction. */
    private record DeletedFile(long projectId, long taskId) {}

    /**
     * REQ|id|DELETE_ATTACHMENT|fileId -> RES|id|OK|fileId
     * + EVT|FILE_DELETED|projectId|taskId|fileId|byUsername to the other members.
     * 405 file gone (E1, A2), 301 / 402 not a member (E2), 305 not the uploader nor the owner (E3).
     */
    List<String> delete(Session session, Message request) throws ProtocolException {
        long fileId = Long.parseLong(request.field(0));
        DeletedFile f = db.inTransaction(c -> {
            long projectId;
            long taskId;
            long uploaderId;
            try (PreparedStatement ps = c.prepareStatement("SELECT t.project_id, a.task_id, a.uploader_id"
                    + " FROM attachments a JOIN tasks t ON t.id = a.task_id WHERE a.id = ?")) {
                ps.setLong(1, fileId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new ProtocolException(ErrorCode.FILE_NOT_FOUND, "file not found");
                    projectId = rs.getLong(1);
                    taskId = rs.getLong(2);
                    uploaderId = rs.getLong(3);
                }
            }
            String role = Access.requireMember(c, projectId, session.userId());
            if (uploaderId != session.userId() && !"OWNER".equals(role)) {
                throw new ProtocolException(ErrorCode.NOT_UPLOADER_OR_OWNER,
                        "only the uploader or the owner can delete this file");                  // E3
            }
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM attachments WHERE id = ?")) {
                ps.setLong(1, fileId);
                ps.executeUpdate();
            }
            return new DeletedFile(projectId, taskId);
        });
        // After the commit: no row points to the file any more, so a failure here only leaves
        // an unreachable file behind, never a listed file that is missing (A3).
        try {
            if (!Files.deleteIfExists(files.storedFile(fileId))) {
                WireLog.socket("file " + fileId + " was already missing on disk");
            }
        } catch (IOException e) {
            WireLog.socket("file " + fileId + " could not be removed from disk: " + e.getMessage());
        }
        online.sendToProjectMembers(f.projectId(), session.userId(), MessageCodec.event("FILE_DELETED",
                Long.toString(f.projectId()), Long.toString(f.taskId()), Long.toString(fileId),
                session.username()));
        return List.of(Long.toString(fileId));
    }

    /** REQ|id|UPLOAD_ABORT|uploadId -> RES|id|OK (A1: the user cancelled; temp file deleted). */
    List<String> abort(Session session, Message request) throws ProtocolException {
        files.discard(files.get(session, Long.parseLong(request.field(0))), "aborted by the client");
        return List.of();
    }
}
