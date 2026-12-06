package vn.hust.taskmanager.client.net;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.ErrorCode;
import vn.hust.taskmanager.common.Message;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.common.ProtocolException;
import vn.hust.taskmanager.common.Validators;

/**
 * File transfer over the normal TCP Connection (no second socket): UC-15 upload (STEP 14).
 *
 * Every method BLOCKS until the whole file is sent, so call it from a background thread, never
 * from the JavaFX thread. It is stop-and-wait: one chunk, wait for its OK, then the next one.
 * Events (chat, task updates) can still arrive in between, because Connection matches each
 * response to its request by requestId (UC-15 A4).
 */
public final class FileTransfer {
    private FileTransfer() {}

    /** Called after each chunk: done of total chunks. */
    @FunctionalInterface
    public interface Progress {
        void update(int done, int total);
    }

    /**
     * Why a transfer stopped. code = the server's error code (601, 603, 406...), or 0 when there
     * is none (timeout, connection lost, local file problem, unexpected response).
     */
    public static class TransferException extends Exception {
        private final int code;

        public TransferException(int code, String message) {
            super(message);
            this.code = code;
        }

        public int code() {
            return code;
        }
    }

    /** The user pressed Cancel. */
    public static class CancelledException extends Exception {
        public CancelledException() {
            super("cancelled");
        }
    }

    /** A chunk that timed out is sent again this many times in all (A2: the server accepts it twice). */
    static final int CHUNK_ATTEMPTS = 3;

    /** ceil(size / 65,536) */
    public static int chunksFor(long size) {
        return (int) ((size + Protocol.CHUNK_SIZE - 1) / Protocol.CHUNK_SIZE);
    }

    /**
     * Client checks before UPLOAD_START (field table "Client check"): 1 byte .. 10 MB, a valid file name.
     * Throws with code 601 (too large) or 102 (empty / bad name), the same codes the server would use.
     */
    public static void checkUpload(String fileName, long size) throws TransferException {
        if (size > Protocol.MAX_FILE_SIZE) throw new TransferException(601, "File is larger than 10 MB");
        if (size < 1) throw new TransferException(102, "The file is empty");
        try {
            Validators.fileName(fileName);
        } catch (ProtocolException e) {
            throw new TransferException(102, "Invalid file name: " + e.getMessage());
        }
    }

    /**
     * UC-15 main flow: UPLOAD_START, UPLOAD_CHUNK x totalChunks, UPLOAD_END. Returns the new fileId.
     * When cancelled() becomes true between two chunks, UPLOAD_ABORT is sent (A1).
     * On 602 (a bug on our side) UPLOAD_ABORT is sent too (E4).
     */
    public static long upload(Connection conn, long taskId, Path file, Progress progress, BooleanSupplier cancelled)
            throws TransferException, CancelledException {
        String name = file.getFileName().toString();
        long size;
        String sha;
        try {
            size = Files.size(file);
            checkUpload(name, size);
            sha = sha256Of(file);                                               // step 1: SHA-256 before START
        } catch (IOException e) {
            throw new TransferException(0, "Cannot read the file: " + e.getMessage());
        }
        int total = chunksFor(size);

        Message started = call(conn, Command.UPLOAD_START, Long.toString(taskId), Base64Url.encodeText(name),
                Long.toString(size), Integer.toString(total));
        String uploadId = single(started);

        try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
            byte[] buf = new byte[Protocol.CHUNK_SIZE];
            for (int i = 0; i < total; i++) {
                if (cancelled.getAsBoolean()) {
                    abortQuietly(conn, uploadId);
                    throw new CancelledException();
                }
                int len = (int) Math.min(Protocol.CHUNK_SIZE, size - (long) i * Protocol.CHUNK_SIZE);
                in.seek((long) i * Protocol.CHUNK_SIZE);
                in.readFully(buf, 0, len);
                String data = Base64Url.encodeBytes(len == buf.length ? buf : java.util.Arrays.copyOf(buf, len));
                Message ok = callWithRetry(conn, Command.UPLOAD_CHUNK, uploadId, Integer.toString(i), data);
                if (!Integer.toString(i).equals(single(ok))) {
                    throw new TransferException(0, "Unexpected server response (chunk " + i + ")");
                }
                progress.update(i + 1, total);                                  // step 3: (i + 1) / totalChunks
            }
        } catch (IOException e) {
            abortQuietly(conn, uploadId);
            throw new TransferException(0, "Cannot read the file: " + e.getMessage());
        } catch (TransferException e) {
            if (e.code() == ErrorCode.INVALID_CHUNK.code()) abortQuietly(conn, uploadId);  // E4
            throw e;
        }

        Message done = call(conn, Command.UPLOAD_END, uploadId, sha);           // step 5
        try {
            return ResponseReader.number(single(done));
        } catch (ResponseReader.UnexpectedResponseException e) {
            throw new TransferException(0, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Sends one request and waits (Connection already fails it after 10 s). ERROR -> TransferException. */
    static Message call(Connection conn, Command command, String... fields) throws TransferException {
        try {
            Message res = conn.send(command, fields).get();
            if (res.isError()) {
                int code = parseCode(res);
                String detail = res.fields().size() > 1 ? decodeQuietly(res.field(1)) : "";
                throw new TransferException(code, detail);
            }
            return res;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof TimeoutException) {
                throw new TransferException(0, "No response from the server within 10 s");
            }
            if (cause instanceof ProtocolException pe) {                        // client-side field check
                throw new TransferException(pe.error().code(), pe.getMessage());
            }
            throw new TransferException(0, "Connection lost");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransferException(0, "Interrupted");
        }
    }

    /** A2: a chunk without an answer is sent again (the server overwrites it and answers OK again). */
    private static Message callWithRetry(Connection conn, Command command, String... fields) throws TransferException {
        TransferException last = null;
        for (int attempt = 1; attempt <= CHUNK_ATTEMPTS; attempt++) {
            try {
                return call(conn, command, fields);
            } catch (TransferException e) {
                if (e.code() != 0 || !conn.isConnected()) throw e;               // real error or connection gone
                last = e;                                                       // timeout: try again
            }
        }
        throw last;
    }

    private static void abortQuietly(Connection conn, String uploadId) {
        if (conn.isConnected()) conn.send(Command.UPLOAD_ABORT, uploadId);     // no need to wait for the OK
    }

    /** The only data field of an OK response. */
    private static String single(Message res) throws TransferException {
        if (res.fields().size() != 1) {
            throw new TransferException(0, "Unexpected server response (" + res.fields().size() + " fields)");
        }
        return res.field(0);
    }

    private static int parseCode(Message res) {
        try {
            return Integer.parseInt(res.field(0));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static String decodeQuietly(String b64) {
        try {
            return Base64Url.decodeText(b64);
        } catch (ProtocolException e) {
            return "";
        }
    }

    /** SHA-256 of a file as 64 lower-case hex characters (same format as the protocol field). */
    public static String sha256Of(Path file) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buf = new byte[Protocol.CHUNK_SIZE];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
