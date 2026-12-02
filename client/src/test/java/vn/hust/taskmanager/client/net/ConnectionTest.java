package vn.hust.taskmanager.client.net;

import static org.junit.jupiter.api.Assertions.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.common.Command;
import vn.hust.taskmanager.common.Message;

class ConnectionTest {

    /** A fake server on a free port that runs the given script for one client. */
    private interface Script {
        void run(BufferedReader in, OutputStream out) throws Exception;
    }

    private static ServerSocket fakeServer(Script script) throws Exception {
        ServerSocket ss = new ServerSocket(0); // 0 = any free port
        Thread t = new Thread(() -> {
            try (Socket s = ss.accept()) {
                BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                script.run(in, s.getOutputStream());
            } catch (Exception ignored) {
                // test ends
            }
        });
        t.setDaemon(true);
        t.start();
        return ss;
    }

    private static void write(OutputStream out, String line) throws Exception {
        out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    @Test
    void responsesAreMatchedByIdEvenWithEventsAndOutOfOrder() throws Exception {
        try (ServerSocket ss = fakeServer((in, out) -> {
            assertEquals("REQ|1|PING", in.readLine());
            assertEquals("REQ|2|GET_PROJECTS", in.readLine());
            write(out, "EVT|MEMBER_JOINED|3|bob"); // event between request and response
            write(out, "RES|2|OK|0");              // answer the SECOND request first
            write(out, "RES|1|OK|PONG");
            Thread.sleep(500);
        })) {
            Connection c = new Connection();
            CompletableFuture<Message> event = new CompletableFuture<>();
            c.onEvent(event::complete);
            c.connect("127.0.0.1", ss.getLocalPort());

            CompletableFuture<Message> ping = c.send(Command.PING);
            CompletableFuture<Message> projects = c.send(Command.GET_PROJECTS);

            assertEquals("PONG", ping.get(2, TimeUnit.SECONDS).field(0));
            assertEquals("0", projects.get(2, TimeUnit.SECONDS).field(0));
            assertEquals("MEMBER_JOINED", event.get(2, TimeUnit.SECONDS).head());
            c.close();
        }
    }

    @Test
    void pendingRequestFailsWhenServerCloses() throws Exception {
        try (ServerSocket ss = fakeServer((in, out) -> in.readLine())) { // read, then close without answering
            Connection c = new Connection();
            CompletableFuture<String> lost = new CompletableFuture<>();
            c.onDisconnect(lost::complete);
            c.connect("127.0.0.1", ss.getLocalPort());

            CompletableFuture<Message> ping = c.send(Command.PING);
            ExecutionException e = assertThrows(ExecutionException.class, () -> ping.get(2, TimeUnit.SECONDS));
            assertEquals("connection lost", e.getCause().getMessage());
            assertNotNull(lost.get(2, TimeUnit.SECONDS));
            assertFalse(c.isConnected());
        }
    }

    @Test
    void connectionRefusedWhenNoServer() throws Exception {
        int freePort;
        try (ServerSocket ss = new ServerSocket(0)) {
            freePort = ss.getLocalPort();
        } // closed: nobody listens there now
        assertThrows(java.net.ConnectException.class, () -> new Connection().connect("127.0.0.1", freePort));
    }

    @Test
    void invalidFieldsAreRejectedBeforeSending() throws Exception {
        java.util.concurrent.CompletableFuture<String> firstLine = new java.util.concurrent.CompletableFuture<>();
        try (ServerSocket ss = fakeServer((in, out) -> firstLine.complete(in.readLine()))) {
            Connection c = new Connection();
            c.connect("127.0.0.1", ss.getLocalPort());

            // username with upper case -> 102, nothing goes on the wire
            CompletableFuture<Message> bad = c.send(Command.INVITE_MEMBER, "3", "Bob");
            ExecutionException e = assertThrows(ExecutionException.class, () -> bad.get(1, TimeUnit.SECONDS));
            assertEquals(vn.hust.taskmanager.common.ErrorCode.INVALID_INPUT,
                    ((vn.hust.taskmanager.common.ProtocolException) e.getCause()).error());

            // the next valid request is the FIRST line the server sees, and still gets id 1
            c.send(Command.PING);
            assertEquals("REQ|1|PING", firstLine.get(2, TimeUnit.SECONDS));
            c.close();
        }
    }
}
