package vn.hust.taskmanager.client.media;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import com.github.eduramiba.webcamcapture.drivers.NativeDriver;
import com.github.sarxos.webcam.Webcam;

/**
 * Video frames for a call (UC-18 step 7): the WEBCAM through webcam-capture + its native driver
 * (AVFoundation on macOS, Media Foundation on Windows). If there is no camera, or the OS denies
 * access, it draws a TEST PATTERN instead (moving ball + username + clock), so a call still works.
 * Each frame is scaled to 240x180 and JPEG-compressed; MediaClient splits it into parts <= 1200 bytes.
 *
 * Camera opened at the size closest to 640x480, center-cropped to 4:3 and scaled DOWN to 320x240
 * (downscaling keeps it sharp), JPEG quality 0.7, 8 frames per second: roughly 10-20 KB =
 * 13-25 datagrams per frame. Bigger frames would mean more datagrams, so more chances to lose a part.
 */
public class VideoSource {
    public static final int WIDTH = 320;
    public static final int HEIGHT = 240;
    private static final int FPS = 8;
    private static final float JPEG_QUALITY = 0.7f;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.S");

    private static boolean driverSet = false;

    private final String label;
    private volatile boolean running = true;
    private volatile boolean enabled = true;
    private Webcam camera; // null = test pattern

    public VideoSource(String label) {
        this.label = label;
    }

    /**
     * Calls sink(timestamp, jpeg) FPS times per second on its own thread.
     * onSource gets "camera: <name>" or "test pattern (...)" once the source is known.
     */
    public void start(BiConsumer<Long, byte[]> sink, Consumer<String> onSource) {
        Thread t = new Thread(() -> {
            onSource.accept(openCamera());
            long frame = 0;
            while (running) {
                long start = System.currentTimeMillis();
                if (enabled) {
                    try {
                        BufferedImage img = camera != null ? scaled(camera.getImage()) : null;
                        sink.accept(start, jpeg(img != null ? img : draw(frame)));
                        frame++;
                    } catch (IOException | RuntimeException e) {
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
            closeCamera();
        }, "video-source");
        t.setDaemon(true);
        t.start();
    }

    /** First webcam, or null. Never on the JavaFX thread: listing and opening may take a second. */
    private String openCamera() {
        try {
            synchronized (VideoSource.class) {
                if (!driverSet) {
                    Webcam.setDriver(new NativeDriver()); // native driver instead of BridJ (no Apple Silicon)
                    driverSet = true;
                }
            }
            List<Webcam> cams = Webcam.getWebcams(5000);
            if (cams.isEmpty()) return "test pattern (no camera found)";
            Webcam cam = cams.get(0);
            cam.getLock().disable(); // let 2 clients on the same PC share the camera (one-machine demo)
            Dimension size = closestTo640x480(cam);
            if (size != null) cam.setViewSize(size); // default is often tiny (176x144) -> blurry
            if (!cam.open()) return "test pattern (camera busy or access denied)";
            camera = cam;
            return "camera: " + cam.getName();
        } catch (Throwable e) { // no native library, macOS privacy denial, timeout...
            return "test pattern (" + e.getClass().getSimpleName() + ")";
        }
    }

    private void closeCamera() {
        try {
            if (camera != null) camera.close();
        } catch (RuntimeException ignored) {
            // closing anyway
        }
    }

    private static Dimension closestTo640x480(Webcam cam) {
        Dimension best = null;
        try {
            for (Dimension d : cam.getViewSizes()) {
                if (best == null || Math.abs(d.width - 640) < Math.abs(best.width - 640)) best = d;
            }
        } catch (RuntimeException e) {
            return null; // driver cannot list sizes: keep its default
        }
        return best;
    }

    /** Camera image -> center crop to 4:3 (no squashed faces from 16:9) -> 320x240. */
    private static BufferedImage scaled(BufferedImage src) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        int cropW = Math.min(w, h * 4 / 3);
        int cropH = Math.min(h, w * 3 / 4);
        int x = (w - cropW) / 2;
        int y = (h - cropH) / 2;
        BufferedImage img = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, WIDTH, HEIGHT, x, y, x + cropW, y + cropH, null);
        g.dispose();
        return img;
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
        param.setCompressionQuality(JPEG_QUALITY);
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
