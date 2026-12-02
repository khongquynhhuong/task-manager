package vn.hust.taskmanager.client.media;

import java.util.PriorityQueue;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

/**
 * Plays received audio (UC-18 step 9): packets in TIMESTAMP order with a ~100 ms buffer.
 * UDP may deliver packets late or out of order; we wait until 5 packets (5 x 20 ms) are
 * buffered before starting, then always play the oldest one. A packet older than the one
 * already played is dropped; a missing packet is just a short gap (A4).
 */
public class AudioPlayer {
    private static final int START_PACKETS = 5; // 5 x 20 ms = 100 ms buffer

    private record Packet(long timestamp, byte[] pcm) {}

    private final PriorityQueue<Packet> queue = new PriorityQueue<>((a, b) -> Long.compare(a.timestamp, b.timestamp));
    private volatile boolean running = true;
    private SourceDataLine line;
    private long lastPlayed = -1;

    /** Opens the speaker. Returns false (no sound, call continues) if there is none. */
    public boolean start() {
        try {
            line = AudioSystem.getSourceDataLine(AudioCapture.FORMAT);
            line.open(AudioCapture.FORMAT, AudioCapture.PACKET_BYTES * 10);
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
        if (queue.size() > 50) queue.poll();          // never grow without limit (1 s)
        notifyAll();
    }

    private void run() {
        boolean buffering = true;
        while (running) {
            Packet p;
            synchronized (this) {
                while (running && (queue.isEmpty() || (buffering && queue.size() < START_PACKETS))) {
                    try {
                        wait(200);
                    } catch (InterruptedException e) {
                        return;
                    }
                    if (queue.isEmpty()) buffering = true;    // silence: build the buffer again
                }
                if (!running) return;
                buffering = false;
                p = queue.poll();
                lastPlayed = p.timestamp();
            }
            line.write(p.pcm(), 0, p.pcm().length);         // blocks while the speaker plays: paces us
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
