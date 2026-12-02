package vn.hust.taskmanager.client.media;

import java.util.PriorityQueue;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * Plays received audio (UC-18 step 9): packets in TIMESTAMP order with a ~100 ms buffer.
 * UDP may deliver packets late or out of order; we wait until 5 packets (5 x 20 ms) are
 * buffered before starting, then always play the oldest one. A packet older than the one
 * already played is dropped (A4).
 *
 * The speaker must never run dry: an empty sound card buffer is heard as a click ("crackle").
 * So when no packet is ready we write 20 ms of SILENCE instead, and if too many packets pile
 * up (more than 200 ms behind) we drop the oldest ones to keep the delay small.
 */
public class AudioPlayer {
    private static final int START_PACKETS = 5;  // 5 x 20 ms = 100 ms buffer
    private static final int MAX_PACKETS = 10;   // more than 200 ms waiting -> drop the oldest

    private record Packet(long timestamp, byte[] pcm) {}

    private final PriorityQueue<Packet> queue = new PriorityQueue<>((a, b) -> Long.compare(a.timestamp, b.timestamp));
    private final byte[] silence = new byte[AudioCapture.PACKET_BYTES];
    private volatile boolean running = true;
    private SourceDataLine line;
    private long lastPlayed = -1;

    /** Opens the speaker. Returns false (no sound, call continues) if there is none. */
    public boolean start() {
        try {
            line = AudioSystem.getSourceDataLine(AudioCapture.FORMAT);
            line.open(AudioCapture.FORMAT, AudioCapture.PACKET_BYTES * 8); // 160 ms sound card buffer
            line.start();
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException e) {
            line = null;
            return false;
        }
        Thread t = new Thread(this::run, "audio-play");
        t.setDaemon(true);
        t.start();
        return true;
    }

    /** Called by the UDP receive thread. */
    public synchronized void offer(long timestamp, byte[] pcm) {
        if (timestamp <= lastPlayed) return;          // too late: its time has passed
        queue.add(new Packet(timestamp, pcm));
        while (queue.size() > MAX_PACKETS) queue.poll(); // keep the delay under ~200 ms
        notifyAll();
    }

    private void run() {
        // wait for the first 100 ms before playing anything
        synchronized (this) {
            while (running && queue.size() < START_PACKETS) {
                try {
                    wait(100);
                } catch (InterruptedException e) {
                    return;
                }
            }
        }
        while (running) {
            byte[] pcm;
            synchronized (this) {
                Packet p = queue.poll();
                if (p != null) lastPlayed = p.timestamp();
                pcm = p != null ? p.pcm() : silence;     // nothing ready: 20 ms of silence, no click
            }
            line.write(pcm, 0, pcm.length);              // blocks while the speaker plays: paces this loop
        }
    }

    public void stop() {
        running = false;
        synchronized (this) {
            notifyAll();
        }
        if (line != null) {
            line.stop();
            line.close();
        }
    }
}
