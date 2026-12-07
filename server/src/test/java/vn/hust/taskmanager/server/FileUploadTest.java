package vn.hust.taskmanager.server;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.hust.taskmanager.common.Base64Url;
import vn.hust.taskmanager.common.Protocol;
import vn.hust.taskmanager.server.db.Database;
import vn.hust.taskmanager.server.files.FileStore;
import vn.hust.taskmanager.server.handlers.AuthHandler;
import vn.hust.taskmanager.server.handlers.CommentHandler;
import vn.hust.taskmanager.server.handlers.FileHandler;
import vn.hust.taskmanager.server.handlers.MemberHandler;
import vn.hust.taskmanager.server.handlers.ProjectHandler;
import vn.hust.taskmanager.server.handlers.TaskHandler;

/** UC-15 upload and UC-16 download through the Dispatcher. alice owns project 1 with task 1, bob is a member, carol is not. */
class FileUploadTest {
    private static final int CHUNK = Protocol.CHUNK_SIZE;

    @TempDir
    Path dir;
    private Dispatcher dispatcher;
    private OnlineRegistry online;
    private FileStore files;
    private TestSession alice;
    private TestSession bob;
    private TestSession carol;
    private long nextId = 100;

    @BeforeEach
    void setUp() {
        Database db = new Database(dir.resolve("t.db"));
        db.init();
        online = new OnlineRegistry(db);
        files = new FileStore(dir.resolve("files"), 60_000).init();
        dispatcher = new Dispatcher();
        new AuthHandler(db, online).registerAll(dispatcher);
        new ProjectHandler(db).registerAll(dispatcher);
        new MemberHandler(db, online).registerAll(dispatcher);
        new TaskHandler(db, online).registerAll(dispatcher);
        new CommentHandler(db, online).registerAll(dispatcher);
        new FileHandler(db, online, files).registerAll(dispatcher);
        alice = user("alice", "Alice");
        bob = user("bob", "Bob");
        carol = user("carol", "Carol");
        req(alice, "CREATE_PROJECT|" + b64("P") + "|");
        req(alice, "INVITE_MEMBER|1|bob");
        req(bob, "RESPOND_INVITE|1|ACCEPT");
        req(alice, "CREATE_TASK|1|" + b64("T") + "||2026-12-01|2026-12-05");
        req(alice, "ASSIGN_TASK|1|bob");                                   // Rule 5: bob may attach to task 1
        for (TestSession s : List.of(alice, bob, carol)) s.sent.clear();
    }

    private TestSession user(String name, String display) {
        TestSession s = new TestSession();
        req(s, "REGISTER|" + name + "|" + b64("password123") + "|" + b64(display));
        req(s, "LOGIN|" + name + "|" + b64("password123"));
        s.takeAfterResponse();
        return s;
    }

    private String req(Session s, String rest) {
        return dispatcher.dispatch(s, "REQ|" + (nextId++) + "|" + rest);
    }

    private static String b64(String s) {
        return Base64Url.encodeText(s);
    }

    private static String ok(String res) {
        assertTrue(res.contains("|OK"), res);
        return res.substring(res.indexOf("|OK") + 3);
    }

    private static void assertCode(int code, String res) {
        assertTrue(res.contains("|ERROR|" + code + "|"), res);
    }

    private static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        new Random(n).nextBytes(b);
        return b;
    }

    private static String sha(byte[] data) throws Exception {
        Path tmp = Files.createTempFile("sha", ".bin");
        Files.write(tmp, data);
        try {
            return FileStore.sha256Of(tmp);
        } finally {
            Files.delete(tmp);
        }
    }

    private static int chunks(int size) {
        return (size + CHUNK - 1) / CHUNK;
    }

    private String chunk(byte[] data, int i) {
        return Base64Url.encodeBytes(Arrays.copyOfRange(data, i * CHUNK, Math.min(data.length, (i + 1) * CHUNK)));
    }

    /** UPLOAD_START -> uploadId */
    private long start(TestSession s, String name, int size) {
        return Long.parseLong(ok(req(s, "UPLOAD_START|1|" + b64(name) + "|" + size + "|" + chunks(size))).substring(1));
    }

    // ---- main flow ----

    @Test
    void uploadInChunksIsVerifiedStoredAndListed() throws Exception {
        byte[] data = randomBytes(2 * CHUNK + 1234);                       // 3 chunks, last one smaller
        long up = start(bob, "báo cáo.pdf", data.length);
        assertEquals(1, up);
        for (int i = 0; i < 3; i++) {
            assertEquals("|" + i, ok(req(bob, "UPLOAD_CHUNK|" + up + "|" + i + "|" + chunk(data, i))));
        }
        assertEquals("|1", ok(req(bob, "UPLOAD_END|" + up + "|" + sha(data))));       // fileId 1

        Path stored = dir.resolve("files").resolve("1.bin");               // never the user's name
        assertArrayEquals(data, Files.readAllBytes(stored));
        assertEquals(0, files.openUploads());
        assertEquals(List.of("EVT|FILE_ATTACHED|1|1|1|" + b64("báo cáo.pdf") + "|" + data.length + "|bob"), alice.sent);
        assertEquals(List.of(), bob.sent);
        assertEquals(List.of(), carol.sent);
        assertTrue(ok(req(alice, "GET_ATTACHMENTS|1")).startsWith("|1|1," + b64("báo cáo.pdf") + "," + data.length + ",bob,"));
        assertEquals(0, Files.list(dir.resolve("files").resolve("tmp")).count()); // temp file moved away
    }

    @Test
    void exactlyTenMegabytesAndOneByteFiles() throws Exception {
        byte[] one = {42};
        long up = start(alice, "a.txt", 1);
        req(alice, "UPLOAD_CHUNK|" + up + "|0|" + Base64Url.encodeBytes(one));
        assertEquals("|1", ok(req(alice, "UPLOAD_END|" + up + "|" + sha(one))));
        assertTrue(ok(req(alice, "UPLOAD_START|1|" + b64("big.bin") + "|10485760|160")).startsWith("|"));
    }

    // ---- alternative flows ----

    @Test
    void abortDeletesTheUpload() {
        long up = start(bob, "x.bin", 10);
        assertEquals("", ok(req(bob, "UPLOAD_ABORT|" + up)));               // A1: RES|id|OK
        assertEquals(0, files.openUploads());
        assertCode(406, req(bob, "UPLOAD_CHUNK|" + up + "|0|" + Base64Url.encodeBytes(new byte[10])));
    }

    @Test
    void sameChunkTwiceAndChunksOutOfOrder() throws Exception {
        byte[] data = randomBytes(CHUNK + 5);
        long up = start(bob, "x.bin", data.length);
        req(bob, "UPLOAD_CHUNK|" + up + "|1|" + chunk(data, 1));            // any order: written at its offset
        assertEquals("|0", ok(req(bob, "UPLOAD_CHUNK|" + up + "|0|" + chunk(data, 0))));
        assertEquals("|0", ok(req(bob, "UPLOAD_CHUNK|" + up + "|0|" + chunk(data, 0)))); // A2: idempotent
        assertEquals("|1", ok(req(bob, "UPLOAD_END|" + up + "|" + sha(data))));
    }

    @Test
    void sameNameTwiceGetsTwoFileIds() throws Exception {
        byte[] d = {1, 2, 3};
        for (int i = 1; i <= 2; i++) {                                      // A3
            long up = start(bob, "same.txt", 3);
            req(bob, "UPLOAD_CHUNK|" + up + "|0|" + Base64Url.encodeBytes(d));
            assertEquals("|" + i, ok(req(bob, "UPLOAD_END|" + up + "|" + sha(d))));
        }
    }

    // ---- exception flows ----

    @Test
    void startChecks() {
        assertCode(601, req(bob, "UPLOAD_START|1|" + b64("big") + "|10485761|161"));     // E1
        assertCode(102, req(bob, "UPLOAD_START|1|" + b64("empty") + "|0|0"));           // E2 empty file
        assertCode(102, req(bob, "UPLOAD_START|1|" + b64("x") + "|70000|1"));           // E2 totalChunks wrong
        assertCode(102, req(bob, "UPLOAD_START|1|" + b64("../x") + "|1|1"));            // E2 bad name
        assertCode(102, req(bob, "UPLOAD_START|1|" + b64("..") + "|1|1"));
        assertCode(101, req(bob, "UPLOAD_START|1||1|1"));
        assertCode(403, req(bob, "UPLOAD_START|99|" + b64("x") + "|1|1"));              // E3
        assertCode(301, req(carol, "UPLOAD_START|1|" + b64("x") + "|1|1"));
        assertEquals(0, files.openUploads());
    }

    @Test
    void chunkChecks() {
        long up = start(bob, "x.bin", CHUNK + 10);                          // 2 chunks: 65536 + 10
        assertCode(602, req(bob, "UPLOAD_CHUNK|" + up + "|2|" + Base64Url.encodeBytes(new byte[10])));    // E4 index
        assertCode(602, req(bob, "UPLOAD_CHUNK|" + up + "|0|" + Base64Url.encodeBytes(new byte[10])));    // E4 size
        assertCode(602, req(bob, "UPLOAD_CHUNK|" + up + "|1|" + Base64Url.encodeBytes(new byte[11])));    // last chunk
        assertCode(100, req(bob, "UPLOAD_CHUNK|" + up + "|0|a="));                                         // bad b64
        assertCode(406, req(bob, "UPLOAD_CHUNK|999|0|" + Base64Url.encodeBytes(new byte[10])));           // unknown
        assertCode(406, req(alice, "UPLOAD_CHUNK|" + up + "|1|" + Base64Url.encodeBytes(new byte[10])));  // E5 not hers
        assertCode(406, req(alice, "UPLOAD_ABORT|" + up));
        assertEquals(1, files.openUploads());                               // still bob's
    }

    @Test
    void endWithMissingChunksStaysOpen() throws Exception {
        byte[] data = randomBytes(3 * CHUNK);
        long up = start(bob, "x.bin", data.length);
        req(bob, "UPLOAD_CHUNK|" + up + "|0|" + chunk(data, 0));
        String res = req(bob, "UPLOAD_END|" + up + "|" + sha(data));
        assertCode(604, res);                                               // E6
        assertTrue(new String(Base64Url.decodeBytes(res.substring(res.lastIndexOf('|') + 1))).contains("2 chunk(s) missing"));
        req(bob, "UPLOAD_CHUNK|" + up + "|1|" + chunk(data, 1));            // send the missing ones, END again
        req(bob, "UPLOAD_CHUNK|" + up + "|2|" + chunk(data, 2));
        assertEquals("|1", ok(req(bob, "UPLOAD_END|" + up + "|" + sha(data))));
    }

    @Test
    void checksumMismatchDeletesTheUpload() throws Exception {
        long up = start(bob, "x.bin", 3);
        req(bob, "UPLOAD_CHUNK|" + up + "|0|" + Base64Url.encodeBytes(new byte[] {1, 2, 3}));
        assertCode(603, req(bob, "UPLOAD_END|" + up + "|" + sha(new byte[] {1, 2, 4})));   // E7
        assertCode(406, req(bob, "UPLOAD_END|" + up + "|" + sha(new byte[] {1, 2, 3})));   // deleted
        assertEquals("|0", ok(req(bob, "GET_ATTACHMENTS|1")));
        assertCode(102, req(bob, "UPLOAD_END|" + up + "|ABC"));                             // sha format
    }

    @Test
    void idleUploadsExpire() {
        long up = start(bob, "x.bin", 10);
        files.expireIdle(System.currentTimeMillis() + 59_000);              // not yet
        assertEquals(1, files.openUploads());
        files.expireIdle(System.currentTimeMillis() + 61_000);              // E5: 60 s without a chunk
        assertEquals(0, files.openUploads());
        assertCode(406, req(bob, "UPLOAD_CHUNK|" + up + "|0|" + Base64Url.encodeBytes(new byte[10])));
    }

    @Test
    void sessionEndDeletesItsUploads() throws Exception {
        start(bob, "a.bin", 10);
        start(bob, "b.bin", 10);
        long alices = start(alice, "c.bin", 10);
        online.logout(bob);                                                 // E8 (also LOGOUT, closed socket)
        assertEquals(1, files.openUploads());
        assertEquals(1, Files.list(dir.resolve("files").resolve("tmp")).count());
        assertEquals("", ok(req(alice, "UPLOAD_ABORT|" + alices)));
    }

    // ---- UC-16 download ----

    /** Uploads data as bob and returns the fileId. */
    private long uploadAll(String name, byte[] data) throws Exception {
        long up = start(bob, name, data.length);
        for (int i = 0; i < chunks(data.length); i++) req(bob, "UPLOAD_CHUNK|" + up + "|" + i + "|" + chunk(data, i));
        return Long.parseLong(ok(req(bob, "UPLOAD_END|" + up + "|" + sha(data))).substring(1));
    }

    @Test
    void downloadGivesMetadataThenAnyChunk() throws Exception {
        byte[] data = randomBytes(2 * CHUNK + 1234);
        long id = uploadAll("báo cáo.pdf", data);
        assertEquals("|" + b64("báo cáo.pdf") + "|" + data.length + "|3|" + sha(data),
                ok(req(alice, "DOWNLOAD_START|" + id)));
        java.io.ByteArrayOutputStream got = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < 3; i++) {
            String[] f = ok(req(alice, "DOWNLOAD_CHUNK|" + id + "|" + i)).split("\\|");
            assertEquals(Integer.toString(i), f[1]);
            got.write(Base64Url.decodeBytes(f[2]));
        }
        assertArrayEquals(data, got.toByteArray());
        assertEquals("|1|" + chunk(data, 1), ok(req(alice, "DOWNLOAD_CHUNK|" + id + "|1")));   // again: no state (A1)
        assertEquals("|2|" + chunk(data, 2), ok(req(bob, "DOWNLOAD_CHUNK|" + id + "|2")));     // last chunk = the rest
    }

    @Test
    void downloadExceptionFlows() throws Exception {
        long id = uploadAll("x.bin", new byte[] {1, 2, 3});
        assertCode(405, req(alice, "DOWNLOAD_START|99"));                    // E1
        assertCode(405, req(alice, "DOWNLOAD_CHUNK|99|0"));
        assertCode(301, req(carol, "DOWNLOAD_START|" + id));                 // E2
        assertCode(301, req(carol, "DOWNLOAD_CHUNK|" + id + "|0"));
        assertCode(602, req(alice, "DOWNLOAD_CHUNK|" + id + "|1"));          // E3: only chunk 0
        assertCode(102, req(alice, "DOWNLOAD_CHUNK|" + id + "|-1"));
        Files.delete(dir.resolve("files").resolve(id + ".bin"));
        assertCode(900, req(alice, "DOWNLOAD_START|" + id));                 // E4 missing on disk
        assertCode(900, req(alice, "DOWNLOAD_CHUNK|" + id + "|0"));
    }

    @Test
    void onlyAssigneeOrOwnerMayAttach() throws Exception {                 // Rule 5, E10
        TestSession dave = user("dave", "Dave");
        req(alice, "INVITE_MEMBER|1|dave");
        req(dave, "RESPOND_INVITE|2|ACCEPT");
        assertCode(303, req(dave, "UPLOAD_START|1|" + b64("x.bin") + "|1|1"));     // member, not the assignee
        assertCode(301, req(carol, "UPLOAD_START|1|" + b64("x.bin") + "|1|1"));    // not a member
        ok(req(alice, "UPLOAD_START|1|" + b64("x.bin") + "|1|1"));                 // owner

        byte[] data = {7};
        long up = start(bob, "y.bin", 1);                                  // bob is the assignee
        req(bob, "UPLOAD_CHUNK|" + up + "|0|" + chunk(data, 0));
        req(alice, "ASSIGN_TASK|1|dave");                                  // reassigned during the upload
        assertCode(303, req(bob, "UPLOAD_END|" + up + "|" + sha(data)));
        assertCode(406, req(bob, "UPLOAD_END|" + up + "|" + sha(data)));   // the upload was discarded
    }

    // ---- UC-20 delete ----

    @Test
    void uploaderDeletesOwnFile() throws Exception {
        long id = uploadAll("x.bin", new byte[] {1, 2, 3});                  // uploaded by bob
        Path stored = dir.resolve("files").resolve(id + ".bin");
        assertTrue(Files.exists(stored));
        alice.sent.clear();

        assertEquals("|" + id, ok(req(bob, "DELETE_ATTACHMENT|" + id)));
        assertFalse(Files.exists(stored));                                   // step 2: removed from disk
        assertEquals(List.of("EVT|FILE_DELETED|1|1|" + id + "|bob"), alice.sent);   // step 3
        assertEquals("|0", ok(req(alice, "GET_ATTACHMENTS|1")));             // no longer listed
        assertCode(405, req(alice, "DOWNLOAD_CHUNK|" + id + "|0"));          // A1: a running download stops
        assertCode(405, req(bob, "DELETE_ATTACHMENT|" + id));                // E1 / A2: already deleted
    }

    @Test
    void ownerDeletesAnyFileOthersCannot() throws Exception {
        long bobs = uploadAll("b.bin", new byte[] {1});
        byte[] data = {4, 5};
        long up = start(alice, "a.bin", data.length);
        req(alice, "UPLOAD_CHUNK|" + up + "|0|" + chunk(data, 0));
        long alices = Long.parseLong(ok(req(alice, "UPLOAD_END|" + up + "|" + sha(data))).substring(1));

        assertCode(305, req(bob, "DELETE_ATTACHMENT|" + alices));           // E3: member, not the uploader
        assertCode(301, req(carol, "DELETE_ATTACHMENT|" + bobs));           // E2: not a member
        assertCode(102, req(bob, "DELETE_ATTACHMENT|0"));                   // bad ID
        assertEquals("|" + bobs, ok(req(alice, "DELETE_ATTACHMENT|" + bobs)));     // owner may delete bob's file
        assertEquals("EVT|FILE_DELETED|1|1|" + bobs + "|alice", bob.sent.get(bob.sent.size() - 1));
    }

    @Test
    void fileMissingOnDiskIsStillDeleted() throws Exception {              // A3
        long id = uploadAll("x.bin", new byte[] {1});
        Files.delete(dir.resolve("files").resolve(id + ".bin"));
        assertEquals("|" + id, ok(req(bob, "DELETE_ATTACHMENT|" + id)));
        assertEquals("|0", ok(req(alice, "GET_ATTACHMENTS|1")));
    }

    @Test
    void leftoverTempFilesAreDeletedAtStart() throws Exception {
        Path tmp = dir.resolve("files").resolve("tmp");
        Files.write(tmp.resolve("upload-9.part"), new byte[] {1});
        new FileStore(dir.resolve("files")).init();
        assertFalse(Files.exists(tmp.resolve("upload-9.part")));
    }
}
