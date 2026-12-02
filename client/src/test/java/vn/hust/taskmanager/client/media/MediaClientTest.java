package vn.hust.taskmanager.client.media;

import static org.junit.jupiter.api.Assertions.*;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import vn.hust.taskmanager.common.Protocol;

/**
 * MediaClient against a fake relay on localhost: the fake answers REGISTER_OK and sends every
 * MEDIA datagram straight back (an "echo" peer), so the client receives its own frame.
 */
class MediaClientTest {

    @Test
    void registersSplitsAndRebuildsAFrame() throws Exception {
        try (DatagramSocket relay = new DatagramSocket(0)) {
            int[] maxSize = {0};
            Thread fake = new Thread(() -> {
                byte[] buf = new byte[4096];
                try {
                    while (true) {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        relay.receive(p);
                        maxSize[0] = Math.max(maxSize[0], p.getLength());
                        String text = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                        byte[] reply = text.startsWith("REGISTER|7|tok")
                                ? "REGISTER_OK|7".getBytes(StandardCharsets.UTF_8)
                                : java.util.Arrays.copyOf(p.getData(), p.getLength());
                        relay.send(new DatagramPacket(reply, reply.length, p.getSocketAddress()));
                    }
                } catch (Exception closed) {
                    // socket closed at the end of the test
                }
            });
            fake.setDaemon(true);
            fake.start();

            CompletableFuture<Void> registered = new CompletableFuture<>();
            CompletableFuture<byte[]> frame = new CompletableFuture<>();
            MediaClient client = new MediaClient("alice", "127.0.0.1", relay.getLocalPort(), 7, "tok",
                    new MediaClient.Listener() {
                        public void onRegistered() { registered.complete(null); }
                        public void onRegisterFailed() { registered.completeExceptionally(new AssertionError("failed")); }
                        public void onVideoFrame(byte[] jpeg) { frame.complete(jpeg); }
                    });
            client.start(null);
            registered.get(3, TimeUnit.SECONDS);

            byte[] data = new byte[20_000]; // ~20 KB "JPEG" -> 25 parts
            new Random(1).nextBytes(data);
            client.sendMedia("VIDEO", 1234, data);
            assertArrayEquals(data, frame.get(3, TimeUnit.SECONDS));
            assertTrue(maxSize[0] <= Protocol.MAX_DATAGRAM_BYTES, "datagram of " + maxSize[0] + " bytes");
            client.stop();
        }
    }

    @Test
    void givesUpAfterFiveRegisterTries() throws Exception {
        try (DatagramSocket silent = new DatagramSocket(0)) { // never answers (E8)
            CompletableFuture<Boolean> failed = new CompletableFuture<>();
            MediaClient client = new MediaClient("alice", "127.0.0.1", silent.getLocalPort(), 7, "tok",
                    new MediaClient.Listener() {
                        public void onRegistered() { failed.complete(false); }
                        public void onRegisterFailed() { failed.complete(true); }
                        public void onVideoFrame(byte[] jpeg) { }
                    });
            client.start(null);
            assertTrue(failed.get(8, TimeUnit.SECONDS)); // 5 x 1 s
            int count = 0;
            silent.setSoTimeout(200);
            try {
                while (true) {
                    silent.receive(new DatagramPacket(new byte[100], 100));
                    count++;
                }
            } catch (java.net.SocketTimeoutException done) {
                assertEquals(Protocol.UDP_REGISTER_MAX_TRIES, count);
            }
        }
    }
}
