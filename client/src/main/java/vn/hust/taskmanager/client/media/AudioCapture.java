package vn.hust.taskmanager.client.media;

import java.util.function.BiConsumer;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.TargetDataLine;

/**
 * Microphone -> one 20 ms PCM packet at a time (UC-18 step 7: "audio one packet per 20 ms").
 * 16000 Hz, 16-bit, mono: 20 ms = 320 samples = 640 bytes = 854 Base64URL characters, which still
 * fits in ONE datagram with the header (about 920 bytes), so a lost datagram loses only 20 ms.
 * 16 kHz is the highest rate that fits: 24 kHz would need 960 bytes = 1280 characters > 1200.
 * (8 kHz "telephone" quality sounded muffled and harsh after the OS resampled the 48 kHz mic.)
 * Uses javax.sound.sampled from the JDK, no library.
 */
public class AudioCapture {
    public static final AudioFormat FORMAT = new AudioFormat(16000f, 16, 1, true, false);
    public static final int PACKET_BYTES = 640;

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
