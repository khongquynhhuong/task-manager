package vn.hust.taskmanager.server.files;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.WireLog;
import vn.hust.taskmanager.server.Session;

/**
 * Upload state and stored files on the server (UC-15, UC-16).
 *  - temp file per upload (files/tmp/upload-&lt;id&gt;.part), chunk i written at offset i * CHUNK_SIZE,
 *    received-chunk bitmap
 *  - 60 s idle timer per upload; uploads bound to the session that started them (406 for anyone else)
 *  - final file stored as files/&lt;fileId&gt;.bin (never the user's file name: a crafted name such as
 *    "../../x" can never write outside the storage folder)
 *  - SHA-256 of the temp file computed at UPLOAD_END
 *  - every upload of a session is deleted when the session ends (UC-15 E8, UC-19 step 2)
 *
 * Upload state lives only in memory: after a server restart, unfinished uploads are gone (the client
 * starts again from UPLOAD_START) and their temp files are deleted by init().
 *
 * Thread safety: the map is concurrent; each Upload is locked while it is written, hashed, moved or
 * discarded, because the idle timer and the logout clean-up run on other threads than the session's.
 */
public class FileStore {

    /** One upload in progress. */
    public static final class Upload {
        public final long id;
        public final Session owner;
        public final long taskId;
        public final long projectId;
        public final String fileName;
        public final long fileSize;
        public final int totalChunks;
        final Path temp;
        final BitSet received = new BitSet();
        FileChannel channel;
        volatile long lastActivity;
        boolean closed = false;

        Upload(long id, Session owner, long taskId, long projectId, String fileName, long fileSize,
               int totalChunks, Path temp, long now) {
            this.id = id;
            this.owner = owner;
            this.taskId = taskId;
            this.projectId = projectId;
            this.fileName = fileName;
            this.fileSize = fileSize;
            this.totalChunks = totalChunks;
            this.temp = temp;
            this.lastActivity = now;
        }

        /** Raw size chunk i must have: CHUNK_SIZE, the last one the remainder. */
        public int expectedSize(int index) {
            if (index < totalChunks - 1) return Protocol.CHUNK_SIZE;
            return (int) (fileSize - (long) (totalChunks - 1) * Protocol.CHUNK_SIZE);
        }
    }

    private final Path dir;
    private final Path tmpDir;
    private final long idleTimeoutMs;
    private final Map<Long, Upload> uploads = new ConcurrentHashMap<>();
    private final AtomicLong nextUploadId = new AtomicLong(1);
    private ScheduledExecutorService timer;

    public FileStore(Path dir) {
        this(dir, Protocol.UPLOAD_IDLE_TIMEOUT_MS);
    }

    /** idleTimeoutMs is shorter in unit tests. */
    public FileStore(Path dir, long idleTimeoutMs) {
        this.dir = dir;
        this.tmpDir = dir.resolve("tmp");
        this.idleTimeoutMs = idleTimeoutMs;
    }

    /** Creates the folders and deletes temp files left by a previous run. */
    public FileStore init() {
        try {
            Files.createDirectories(tmpDir);
            try (DirectoryStream<Path> old = Files.newDirectoryStream(tmpDir, "*.part")) {
                for (Path p : old) Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot prepare " + dir, e);
        }
        return this;
    }

    /** Starts the 60 s idle check (checked every second). Not started in unit tests. */
    public void startTimer() {
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "upload-timer");
            t.setDaemon(true);
            return t;
        });
        timer.scheduleWithFixedDelay(() -> expireIdle(System.currentTimeMillis()), 1, 1, TimeUnit.SECONDS);
    }

    /** files/&lt;fileId&gt;.bin */
    public Path storedFile(long fileId) {
        return dir.resolve(fileId + ".bin");
    }

    // ---------------------------------------------------------------- upload life cycle

    /** UPLOAD_START (after all checks): creates the empty temp file and the upload bound to this session. */
    public Upload start(Session owner, long taskId, long projectId, String fileName, long fileSize, int totalChunks) {
        long id = nextUploadId.getAndIncrement();
        Path temp = tmpDir.resolve("upload-" + id + ".part");
        Upload u = new Upload(id, owner, taskId, projectId, fileName, fileSize, totalChunks, temp,
                System.currentTimeMillis());
        try {
            u.channel = FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
                    StandardOpenOption.READ, StandardOpenOption.WRITE);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot create " + temp, e);        // -> 900 (E9)
        }
        uploads.put(id, u);
        return u;
    }

    /** The upload if it exists and belongs to this session; otherwise 406 (E5). Restarts its idle timer. */
    public Upload get(Session session, long uploadId) throws ProtocolException {
        Upload u = uploads.get(uploadId);
        if (u == null || u.owner != session) {
            // one code for "unknown", "expired" and "someone else's", so other uploads cannot be probed
            throw new ProtocolException(ErrorCode.UPLOAD_NOT_FOUND, "upload unknown, expired or not yours");
        }
        u.lastActivity = System.currentTimeMillis();
        return u;
    }

    /**
     * UPLOAD_CHUNK: index 0..totalChunks-1 and the exact size, else 602 (E4).
     * Written at offset index * CHUNK_SIZE; the same chunk twice simply overwrites it (A2).
     */
    public void writeChunk(Upload u, long index, byte[] data) throws ProtocolException {
        if (index >= u.totalChunks) {
            throw new ProtocolException(ErrorCode.INVALID_CHUNK,
                    "chunkIndex must be 0.." + (u.totalChunks - 1) + ", got " + index);
        }
        int i = (int) index;
        if (data.length != u.expectedSize(i)) {
            throw new ProtocolException(ErrorCode.INVALID_CHUNK,
                    "chunk " + i + " must have " + u.expectedSize(i) + " bytes, got " + data.length);
        }
        synchronized (u) {
            if (u.closed) throw new ProtocolException(ErrorCode.UPLOAD_NOT_FOUND, "upload expired");
            try {
                ByteBuffer buf = ByteBuffer.wrap(data);
                long offset = (long) i * Protocol.CHUNK_SIZE;
                while (buf.hasRemaining()) {
                    offset += u.channel.write(buf, offset);
                }
            } catch (IOException e) {
                discard(u, "disk error");
                throw new UncheckedIOException(e);                              // -> 900 (E9)
            }
            u.received.set(i);
            u.lastActivity = System.currentTimeMillis();
        }
    }

    /** Number of chunks not received yet (UPLOAD_END: 604 if &gt; 0). */
    public int missingChunks(Upload u) {
        synchronized (u) {
            return u.totalChunks - u.received.cardinality();
        }
    }

    /** SHA-256 (64 lower-case hex characters) of the temp file. */
    public String sha256(Upload u) {
        synchronized (u) {
            try {
                u.channel.force(false);
                return sha256Of(u.temp);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /**
     * Moves the verified temp file to files/&lt;fileId&gt;.bin and forgets the upload.
     * Called inside the database transaction that inserts the attachment row, so a failed
     * move rolls the row back (never a listed file that is missing on disk).
     */
    public void finish(Upload u, long fileId) throws IOException {
        synchronized (u) {
            if (u.closed) throw new IOException("upload " + u.id + " was discarded");
            u.channel.close();
            Files.move(u.temp, storedFile(fileId), StandardCopyOption.REPLACE_EXISTING);
            u.closed = true;
            uploads.remove(u.id);
        }
    }

    /** Deletes the upload and its temp file (abort, checksum mismatch, timeout, logout, failure). */
    public void discard(Upload u, String reason) {
        synchronized (u) {
            if (u.closed) return;
            u.closed = true;
            uploads.remove(u.id);
            try {
                u.channel.close();
                Files.deleteIfExists(u.temp);
            } catch (IOException e) {
                WireLog.socket("cannot delete " + u.temp + ": " + e.getMessage());
            }
        }
        WireLog.socket("upload " + u.id + " (" + u.fileName + ") discarded: " + reason);
    }

    /** UC-15 E8 / UC-19 step 2: the session ended -> all its uploads are deleted. */
    public void discardAll(Session session) {
        for (Upload u : List.copyOf(uploads.values())) {
            if (u.owner == session) discard(u, "session ended");
        }
    }

    /** E5: uploads without a chunk for 60 s are discarded; later requests get 406. */
    public void expireIdle(long now) {
        for (Upload u : List.copyOf(uploads.values())) {
            if (now - u.lastActivity >= idleTimeoutMs) {
                discard(u, "no chunk for " + idleTimeoutMs / 1000 + " s");
            }
        }
    }

    // ---------------------------------------------------------------- download (UC-16)

    /**
     * DOWNLOAD_CHUNK: the raw bytes of chunk index of files/&lt;fileId&gt;.bin, read at offset
     * index * CHUNK_SIZE (the last chunk is the rest). The server keeps no download state:
     * every chunk is read on its own, so a client can resume after a reconnect (A1).
     * A missing or short file throws IOException -> the handler answers 900 (E4).
     */
    public byte[] readChunk(long fileId, long fileSize, int index) throws IOException {
        long offset = (long) index * Protocol.CHUNK_SIZE;
        int len = (int) Math.min(Protocol.CHUNK_SIZE, fileSize - offset);
        ByteBuffer buf = ByteBuffer.allocate(len);
        try (FileChannel ch = FileChannel.open(storedFile(fileId), StandardOpenOption.READ)) {
            while (buf.hasRemaining()) {
                int n = ch.read(buf, offset + buf.position());
                if (n < 0) throw new IOException(storedFile(fileId) + " is shorter than " + fileSize + " bytes");
            }
        }
        return buf.array();
    }

    /** Uploads in progress (for tests). */
    public int openUploads() {
        return uploads.size();
    }

    // ---------------------------------------------------------------- helpers

    public static String sha256Of(Path file) throws IOException {
        MessageDigest md = sha256();
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[Protocol.CHUNK_SIZE];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return HexFormat.of().formatHex(md.digest());                          // lower-case hex
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);                                 // every JDK has SHA-256
        }
    }
}
