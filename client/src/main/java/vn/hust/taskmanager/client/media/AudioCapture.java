package vn.hust.taskmanager.client.media;

import java.util.function.BiConsumer;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;

/**
 * Microphone -> one 20 ms PCM packet at a time (UC-18 step 7: "audio one packet per 20 ms").
 * 8000 Hz, 16-bit, mono: 20 ms = 160 samples = 320 bytes, which fits in ONE datagram
 * (427 Base64URL characters), so a lost datagram loses only 20 ms of sound.
 * Uses javax.sound.sampled from the JDK, no library.
 */
public class AudioCapture {
    public static final AudioFormat FORMAT = new AudioFormat(8000f, 16, 1, true, false);
    public static final int PACKET_BYTES = 320;

    private volatile boolean running = true;
    private volatile boolean muted = false;
    private TargetDataLine line;

    /**
     * Opens the microphone and calls sink(timestamp, pcm) every 20 ms on its own thread.
     * Returns false if there is no microphone (or macOS denied it); the call continues without it.
     */
    public boolean start(BiConsumer<Long, byte[]> sink) {
        try {
            line = AudioSystem.getTargetDataLine(FORMAT);
            line.open(FORMAT, PACKET_BYTES * 10);
            line.start();
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            line = null;
            return false;
        }
        Thread t = new Thread(() -> {
            byte[] buf = new byte[PACKET_BYTES];
            while (running) {
                int n = line.read(buf, 0, buf.length); // blocks ~20 ms until the packet is full
                if (n == PACKET_BYTES && !muted) sink.accept(System.currentTimeMillis(), buf.clone());
            }
        }, "audio-capture");
        t.setDaemon(true);
        t.start();
        return true;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
    }

    public void stop() {
        running = false;
        if (line != null) {
            line.stop();
            line.close();
        }
    }
}
