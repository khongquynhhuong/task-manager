package vn.hust.taskmanager.client.media;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.function.BiConsumer;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Video frames for a call: draws a TEST PATTERN (moving shapes + username + clock) instead of a
 * webcam, because no webcam library is in client/pom.xml yet (adding one needs the team's OK).
 * Everything after the picture is the real pipeline: JPEG-compress each frame, split it into
 * parts of <= 1200 bytes (MediaClient), rebuild and draw it on the other side.
 *
 * 5 frames per second, 240x180, JPEG quality 0.5: about 5-8 KB = 7-10 datagrams per frame.
 */
public class VideoSource {
    public static final int WIDTH = 240;
    public static final int HEIGHT = 180;
    private static final int FPS = 5;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.S");

    private final String label;
    private volatile boolean running = true;
    private volatile boolean enabled = true;

    public VideoSource(String label) {
        this.label = label;
    }

    /** Calls sink(timestamp, jpeg) FPS times per second on its own thread. */
    public void start(BiConsumer<Long, byte[]> sink) {
        Thread t = new Thread(() -> {
            long frame = 0;
            while (running) {
                long start = System.currentTimeMillis();
                if (enabled) {
                    try {
                        sink.accept(start, jpeg(draw(frame++)));
                    } catch (IOException e) {
                        // skip this frame
                    }
                }
                long sleep = 1000 / FPS - (System.currentTimeMillis() - start);
                try {
                    Thread.sleep(Math.max(10, sleep));
                } catch (InterruptedException e) {
                    return;
                }
            }
        }, "video-source");
        t.setDaemon(true);
        t.start();
    }

    private BufferedImage draw(long frame) {
        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        float hue = (frame % 100) / 100f;
        g.setPaint(new GradientPaint(0, 0, Color.getHSBColor(hue, 0.55f, 0.85f),
                WIDTH, HEIGHT, Color.getHSBColor((hue + 0.3f) % 1f, 0.6f, 0.55f)));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        // a ball bouncing left-right: shows smooth motion, or jumps when frames are lost
        int x = (int) (Math.abs((frame * 8) % (2 * (WIDTH - 40)) - (WIDTH - 40)));
        g.setColor(new Color(255, 255, 255, 200));
        g.fillOval(x, HEIGHT - 60, 40, 40);
        g.setStroke(new BasicStroke(2));
        g.drawRect(4, 4, WIDTH - 9, HEIGHT - 9);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
        g.drawString(label, 14, 36);
        g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        g.drawString(LocalTime.now().format(CLOCK) + "  #" + frame, 14, 60);
        g.dispose();
        return img;
    }

    private static byte[] jpeg(BufferedImage img) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ImageWriteParam param = writer.getDefaultWriteParam();
        param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.5f);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.write(null, new IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public void stop() {
        running = false;
    }
}
