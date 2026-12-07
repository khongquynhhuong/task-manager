package vn.hust.taskmanager.client.net;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Protocol;

/** UC-15 client side against a small fake server that answers the upload commands. */
class FileTransferTest {
    @TempDir
    Path dir;

    /** What the fake server saw. */
    static final class Seen {
        final List<String> commands = new ArrayList<>();
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        String sha;
    }

    /** Answers UPLOAD_START with uploadId 5, each chunk with its index, END with fileId 9 (or errorAtEnd). */
    private static ServerSocket fakeServer(Seen seen, String errorAtEnd) throws Exception {
        ServerSocket ss = new ServerSocket(0);
        Thread t = new Thread(() -> {
            try (Socket s = ss.accept()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                OutputStream out = s.getOutputStream();
                String line;
                while ((line = in.readLine()) != null) {
                    String[] f = line.split("\\|", -1);
                    String id = f[1];
                    synchronized (seen) {
                        seen.commands.add(f[2]);
                    }
                    String res = switch (f[2]) {
                        case "UPLOAD_START" -> "RES|" + id + "|OK|5";
                        case "UPLOAD_CHUNK" -> {
                            seen.data.write(Base64Url.decodeBytes(f[5]));
                            yield "RES|" + id + "|OK|" + f[4];
                        }
                        case "UPLOAD_END" -> {
                            seen.sha = f[4];
                            yield errorAtEnd != null ? "RES|" + id + "|ERROR|" + errorAtEnd : "RES|" + id + "|OK|9";
                        }
                        case "UPLOAD_ABORT" -> "RES|" + id + "|OK";
                        default -> "RES|" + id + "|ERROR|103|eA";
                    };
                    out.write((res + "\n").getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            } catch (Exception ignored) {
                // test ends
            }
        });
        t.setDaemon(true);
        t.start();
        return ss;
    }

    private Path file(String name, int size) throws Exception {
        byte[] b = new byte[size];
        new Random(size).nextBytes(b);
        return Files.write(dir.resolve(name), b);
    }

    @Test
    void sendsEveryChunkInOrderThenTheSha() throws Exception {
        Seen seen = new Seen();
        Path f = file("báo cáo.bin", 2 * Protocol.CHUNK_SIZE + 100);
        List<String> progress = new ArrayList<>();
        try (ServerSocket ss = fakeServer(seen, null)) {
            Connection c = new Connection();
            c.connect("127.0.0.1", ss.getLocalPort());
            long fileId = FileTransfer.upload(c, 3, f, (d, t) -> progress.add(d + "/" + t), () -> false);
            c.close();
            assertEquals(9, fileId);
        }
        assertEquals(List.of("UPLOAD_START", "UPLOAD_CHUNK", "UPLOAD_CHUNK", "UPLOAD_CHUNK", "UPLOAD_END"), seen.commands);
        assertArrayEquals(Files.readAllBytes(f), seen.data.toByteArray());   // same bytes, in order
        assertEquals(FileTransfer.sha256Of(f), seen.sha);
        assertEquals(64, seen.sha.length());
        assertEquals(List.of("1/3", "2/3", "3/3"), progress);
    }

    @Test
    void cancelSendsAbort() throws Exception {
        Seen seen = new Seen();
        Path f = file("x.bin", 3 * Protocol.CHUNK_SIZE);
        AtomicBoolean cancel = new AtomicBoolean(false);
        try (ServerSocket ss = fakeServer(seen, null)) {
            Connection c = new Connection();
            c.connect("127.0.0.1", ss.getLocalPort());
            assertThrows(FileTransfer.CancelledException.class,
                    () -> FileTransfer.upload(c, 3, f, (d, t) -> cancel.set(d == 1), cancel::get));
            Thread.sleep(300);                                               // let the ABORT arrive
            c.close();
        }
        synchronized (seen) {
            assertEquals(List.of("UPLOAD_START", "UPLOAD_CHUNK", "UPLOAD_ABORT"), seen.commands);
        }
    }

    @Test
    void serverErrorKeepsItsCode() throws Exception {
        Seen seen = new Seen();
        Path f = file("x.bin", 10);
        try (ServerSocket ss = fakeServer(seen, "603|" + Base64Url.encodeText("SHA-256 differs"))) {
            Connection c = new Connection();
            c.connect("127.0.0.1", ss.getLocalPort());
            FileTransfer.TransferException e = assertThrows(FileTransfer.TransferException.class,
                    () -> FileTransfer.upload(c, 3, f, (d, t) -> { }, () -> false));
            c.close();
            assertEquals(603, e.code());
            assertEquals("SHA-256 differs", e.getMessage());
        }
    }

    @Test
    void clientChecksBeforeSending() throws Exception {
        assertEquals(601, assertThrows(FileTransfer.TransferException.class,
                () -> FileTransfer.checkUpload("a.bin", Protocol.MAX_FILE_SIZE + 1)).code());
        assertEquals(102, assertThrows(FileTransfer.TransferException.class,
                () -> FileTransfer.checkUpload("a.bin", 0)).code());
        FileTransfer.checkUpload("a.bin", Protocol.MAX_FILE_SIZE);           // exactly 10 MB is fine
        assertEquals(1, FileTransfer.chunksFor(1));
        assertEquals(1, FileTransfer.chunksFor(Protocol.CHUNK_SIZE));
        assertEquals(2, FileTransfer.chunksFor(Protocol.CHUNK_SIZE + 1));
        assertEquals(160, FileTransfer.chunksFor(Protocol.MAX_FILE_SIZE));
    }
}
