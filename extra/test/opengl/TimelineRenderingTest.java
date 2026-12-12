package org.helioviewer.jhv.opengl;

import java.awt.Color;
import java.awt.Font;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.IndexColorModel;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.band.BandImporter;
import org.helioviewer.jhv.timelines.chart.TimelineChart;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawController;

import org.json.JSONArray;
import org.json.JSONObject;

public final class TimelineRenderingTest {
    private static final int WIDTH = 320, HEIGHT = 180;
    private static final Font FONT = new Font("SansSerif", Font.PLAIN, 12);
    private static final ChartGraphics.Theme THEME = new ChartGraphics.Theme(Color.GRAY, Color.BLACK,
            Color.DARK_GRAY, Color.WHITE, Color.WHITE, Color.BLUE, Color.MAGENTA, FONT, FONT.deriveFont(Font.BOLD));
    private static final ByteBuffer RGBA = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4);

    public static void main(String[] args) throws Exception {
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        TimelineChart chart = new TimelineChart(THEME, () -> {});
        for (int pass = 0; pass < 2; pass++) {
            AngleRenderer renderer = AngleRenderer.pbuffer(WIDTH, HEIGHT);
            try {
                GLRenderer.reshape(WIDTH, HEIGHT);
                GLRenderer.display(Sun.StartEarth, true);
                GLRenderer.present(0, 0, 0, WIDTH, HEIGHT);
                checkDrawing();
                checkEdges();
                checkCapture(0);
                checkCapture(4);
                checkGraph(chart);
                checkPlaybackWakes();
                checkRemap();
                check(!GLException.checkErrors("end"), "GL errors");
            } finally {
                renderer.destroy();
            }
        }
        System.out.println("PASS: GL chart, tiled presentation, traces, radio, slices, movie readback and context recreation");
    }

    private static void check(boolean value, String message) {
        if (!value)
            throw new AssertionError(message);
    }

    private static byte[] read() {
        GL.glReadPixels(0, 0, WIDTH, HEIGHT, GL.RGBA, GL.UNSIGNED_BYTE, RGBA.clear());
        check(!GLException.checkErrors("read"), "GL error while drawing a chart");
        byte[] image = new byte[RGBA.capacity()];
        RGBA.get(image);
        return image;
    }

    private static int pixel(byte[] image, int x, int y) {
        int i = ((HEIGHT - 1 - y) * WIDTH + x) * 4;
        return (image[i] & 255) << 16 | (image[i + 1] & 255) << 8 | (image[i + 2] & 255);
    }

    private static void checkDrawing() {
        GLChart g = GLTimeline.painter();
        g.begin(THEME, 0, 0, WIDTH, HEIGHT, 1, 1, 0, 0);
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(Color.RED);
        g.setClip(new Rectangle(5, 0, 70, 100));
        g.trace(0, 0, 80, 31);
        g.setClip(null);
        g.trace(8, 92, 8, 92);
        g.trace(20, 92, 40, Integer.MAX_VALUE);
        g.setColor(Color.GREEN);
        g.trace(90, 85, 100, 5);
        g.setColor(Color.BLUE);
        g.fillRect(110, 0, 100, 90);
        float[] shades = {0, .5f, 1, Float.NaN};
        float[] clipped = {-.25f, .75f, 1.25f, .4999f};
        g.slice(new Rectangle(115, 10, 5, 5), new float[][]{null, shades, shades, clipped, null}, new int[]{2, 1, 0, 3, -1});
        byte[] ramp = new byte[256];
        for (int i = 0; i < 256; i++)
            ramp[i] = (byte) i;
        byte[] crop = {0, 64, (byte) 128, (byte) 255};
        IndexColorModel palette = new IndexColorModel(8, 256, ramp, ramp, ramp);
        g.radio(crop, 2, 2, palette, 130, 50, 150, 30);
        g.setColor(Color.WHITE);
        g.drawString("μ T°", 160, 45);
        g.verticalLabel("MHz", 220, 80);
        g.drawCircle(240, 40, 6);
        ChartAtlas atlas = new ChartAtlas(g);
        try {
            byte[] icon = {(byte) 128, 0, 0, (byte) 128, 0, 0, 0, 0};
            atlas.icon(new SWEKIconImages.Pixels(2, 1, icon), 155, 20, 1, 1);
            g.end();
        } finally {
            atlas.delete();
        }
        byte[] image = read();
        for (int i = 0; i < 81; i++) {
            for (int y = 0; y <= 31; y++) {
                int rgb = pixel(image, i, y);
                if (i < 5 || i >= 75 || Math.abs(80 * y - 31 * i) > 40)
                    check(rgb == 0, "Outside clipped trace " + i + "," + y);
                else if (Math.abs(80 * y - 31 * i) < 40)
                    check(rgb == 0xff0000, "Missing clipped trace " + i + "," + y);
            }
            int x = (int) Math.round(100 - i * .125);
            check(pixel(image, x, i + 5) == 0x00ff00, "Steep trace " + i);
        }
        check(pixel(image, 8, 92) == 0xff0000 && pixel(image, 20, 179) == 0xff0000, "Extreme and zero length");
        check(pixel(image, 115, 10) == 255 && pixel(image, 116, 10) == 0xffffff
                && pixel(image, 117, 11) == 0x808080 && pixel(image, 116, 12) == 0
                && pixel(image, 116, 13) == 255 && pixel(image, 117, 14) == 255, "Slice indices and gaps");
        check(pixel(image, 118, 10) == 0xffffff && pixel(image, 118, 12) == 0, "Slice shade clipping");
        check(pixel(image, 118, 11) == 0xbfbfbf && pixel(image, 118, 13) == 0x808080, "Half-float slice rounding");
        check(pixel(image, 130, 30) == 0x808080 && pixel(image, 149, 49) == 0x404040, "Radio flip or palette");
        check(pixel(image, 155, 20) == 0x4000bf, "Event icon filtering and premultiplied alpha");
        boolean label = false, vertical = false;
        for (int y = 0; y < 90; y++) {
            for (int x = 160; x < 200; x++)
                label |= pixel(image, x, y) != 255;
            for (int x = 205; x < 225; x++)
                vertical |= pixel(image, x, y) == 0xffffff;
        }
        check(label && vertical, "Missing text");
    }

    private static void checkEdges() {
        GLChart g = GLTimeline.painter();
        g.begin(THEME, 0, 0, WIDTH, HEIGHT, 1.5, 1.5, -2, -3);
        g.setColor(Color.BLACK);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setClip(new Rectangle(5, 5, 4, 4));
        g.setColor(Color.RED);
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setClip(null);
        g.setColor(Color.GREEN);
        g.trace(40, 35, 44, 35);
        g.trace(20, Integer.MIN_VALUE, 20, Integer.MAX_VALUE);
        g.trace(Integer.MAX_VALUE, 20, Integer.MIN_VALUE, 20);
        g.trace(46, Integer.MAX_VALUE, 46, 35);
        g.trace(47, 35, 51, 35);
        check(pixel(read(), 58, 50) == 0, "An extreme axis-aligned trace flushed the preceding trace");
        g.end();
        byte[] image = read();
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                boolean trace = x == 28 || y == 27 || x == 67 && y >= 50
                        || y == 50 && (x >= 58 && x <= 64 || x >= 69 && x <= 75);
                int expected = trace ? 0x00ff00 : x >= 6 && x < 12 && y >= 5 && y < 11 ? 0xff0000 : 0;
                check(pixel(image, x, y) == expected, "Fractional clip or extreme trace at " + x + "," + y);
            }
        }
    }

    private static void checkCapture(int samples) {
        int w = 17, scene = 11, graph = 7;
        GLGrab capture = new GLGrab(w, scene + graph, 1, scene, samples);
        ByteBuffer pixels = ByteBuffer.allocate(w * (scene + graph) * 3);
        try {
            for (int frame = 0; frame < 3; frame++) {
                capture.bindForRender();
                GL.glClearColor(1, 0, 0, 1);
                GL.glClear(GL.COLOR_BUFFER_BIT);
                capture.resolveScene();
                if (frame == 0) {
                    GLChart g = GLTimeline.painter();
                    g.begin(THEME, 0, scene, w, graph, 1, 1, 0, 0);
                    g.setColor(Color.BLUE);
                    g.fillRect(0, 0, w, graph);
                    g.setColor(Color.GREEN);
                    g.fillRect(0, 0, w, 1);
                    g.end();
                }
                int line = frame == 2 ? -1 : 3 + frame;
                capture.readPixels(pixels, line, 1, 0xff00ff);
                for (int y = 0; y < scene + graph; y++) {
                    for (int x = 0; x < w; x++) {
                        int rgb = (pixels.get() & 255) << 16 | (pixels.get() & 255) << 8 | (pixels.get() & 255);
                        int expected = y < scene ? 0xff0000 : x == line ? 0xff00ff : y == scene ? 0x00ff00 : 255;
                        check(rgb == expected, "Capture boundary, orientation or stale line at " + x + "," + y);
                    }
                }
            }
        } finally {
            GL.glBindFramebuffer(GL.FRAMEBUFFER, 0);
            capture.dispose();
        }
    }

    private static LinkedBlockingQueue<Runnable> holdCallbacks() {
        Thread owner = Thread.currentThread();
        LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
        UiThread.install(new UiThread.Impl() {
            @Override public boolean isUiThread() { return Thread.currentThread() == owner; }
            @Override public void post(Runnable task) { queue.add(task); }
        });
        return queue;
    }

    private static void checkRemap() throws Exception {
        LinkedBlockingQueue<Runnable> queue = holdCallbacks();
        int[] wakes = {0};
        TimelineChart chart = new TimelineChart(THEME, () -> wakes[0]++);
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 120_000);
        DrawController.timeChanged(start - 60_000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        chart.setActive(true);
        GLGrab grab = new GLGrab(WIDTH, HEIGHT, 1, 0);
        try {
            for (int i = 0; i < 2; i++) {
                BandImporter.loadBand(new JSONObject().put("fullResolution", true)
                        .put("bandType", new JSONObject().put("name", "band " + i))
                        .put("data", new JSONArray("[[1700000000,0.5],[1700000060,0.5],[1700000120,0.5]]")));
                while (TimelineLayers.get().size() <= i)
                    pendingWake(queue).run();
            }
            Band first = (Band) TimelineLayers.get().get(0);
            Band second = (Band) TimelineLayers.get().get(1);
            first.setDataColor(Color.RED);
            second.setDataColor(Color.GREEN);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            byte[] overlay = read();
            check(pixel(overlay, 120, 87) == 0x00ff00, "Initial trace missing");

            DrawController.setStacked(true);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            check(first.isRemapping() && second.isRemapping(), "Did not start both layout workers");
            check(Arrays.equals(overlay, read()), "Replaced complete tiles during stacking");
            ByteBuffer frame = ByteBuffer.allocate(WIDTH * HEIGHT * 3);
            int before = wakes[0];
            grab.renderFrame(frame, chart);
            check(framePixel(frame, 120, 51) == 0xff0000 && framePixel(frame, 120, 122) == 0x00ff00,
                    "Export missed stacked traces");
            check(wakes[0] == before + 1, "Export consumed the display wake for the new layout");
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            byte[] stacked = read();
            check(pixel(stacked, 120, 51) == 0xff0000 && pixel(stacked, 120, 122) == 0x00ff00,
                    "Display missed exported layout");

            DrawController.setStacked(false);
            grab.renderFrame(frame, chart);
            check(framePixel(frame, 120, 87) == 0x00ff00, "Export before display missed layout");
            DrawController.moveX(1);
            grab.renderFrame(frame, chart);
            check(framePixel(frame, 200, 87) == 0x00ff00 && framePixel(frame, 120, 87) != 0x00ff00,
                    "Export missed pending pan");

            chart.resize(WIDTH, 160, WIDTH, 160);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, 160, 0);
            check(pixel(read(), 200, 97) == 0x00ff00, "Resize missed the new trace position");
        } finally {
            chart.setActive(false);
            grab.dispose();
            DrawController.setStacked(false);
            while (!TimelineLayers.get().isEmpty())
                TimelineLayers.remove(TimelineLayers.get().getFirst());
        }
    }

    private static int framePixel(ByteBuffer frame, int x, int y) {
        int i = 3 * (y * WIDTH + x);
        return (frame.get(i) & 255) << 16 | (frame.get(i + 1) & 255) << 8 | (frame.get(i + 2) & 255);
    }

    private static void checkPlaybackWakes() throws Exception {
        // Hold the real queued callback until the host has had a chance to draw.
        LinkedBlockingQueue<Runnable> queue = holdCallbacks();
        int[] wakes = {0};
        TimelineChart chart = new TimelineChart(THEME, () -> wakes[0]++);
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 3600000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        chart.setActive(true);
        GLGrab grab = new GLGrab(WIDTH, HEIGHT, 1, 0);
        try {
            int initial = wakes[0];
            DrawController.timeChanged(start + 1000);
            Runnable tick = pendingWake(queue);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            tick.run();
            check(wakes[0] == initial, "Timer requested a second swap for a displayed movie line");

            long revision = chart.prepare();
            DrawController.timeChanged(start + 600000);
            DrawController.dataChanged();
            DrawController.dataChanged();
            grab.renderFrame(ByteBuffer.allocate(WIDTH * HEIGHT * 3), chart);
            check(chart.prepare() == revision + 1, "Export missed or repeated a pending graph update");
            pendingWake(queue).run();
            check(wakes[0] == initial + 1, "An exported graph still needs exactly one display wake");
            check(queue.poll(120, TimeUnit.MILLISECONDS) == null, "Timer kept polling an idle graph");

            DrawController.dataChanged();
            DrawController.timeChanged(start - 600000);
            tick = pendingWake(queue);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            tick.run();
            check(wakes[0] == initial + 1 && chart.prepare() == revision + 2 && chart.linePosition() == -1,
                    "Graph and line changes should share one presentation");
            int beforeInput = wakes[0];
            DrawController.dataChanged();
            DrawController.moveX(1);
            check(wakes[0] == beforeInput + 1, "Pending data delayed a pan");
            long panned = chart.prepareForDisplay(revision + 2);
            DrawController.zoomXY(new Point(WIDTH / 2, HEIGHT / 2), 1, false, false, false);
            check(wakes[0] == beforeInput + 2 && chart.prepareForDisplay(panned) == panned + 1, "Zoom waited for a timer");

            int beforeEdit = wakes[0];
            DrawController.drawRequest();
            check(wakes[0] == beforeEdit + 1 && chart.prepareForDisplay(panned + 1) == panned + 2, "Edit waited for a timer");
            long first = panned + 2;
            long begin = System.nanoTime();
            long last = first;
            for (int i = 0; i < 100; i++) {
                DrawController.dataChanged();
                DrawController.timeChanged(start + i * 1000L);
                last = chart.prepareForDisplay(last);
            }
            check(last - first <= 1 + (System.nanoTime() - begin) / 50_000_000L, "Rebuilt base on every data change");
            DrawController.dataChanged();
            tick = pendingWake(queue);
            int hidden = wakes[0];
            chart.setActive(false);
            tick.run();
            check(wakes[0] == hidden, "Queued wake survived deactivation");
        } finally {
            chart.setActive(false);
            grab.dispose();
        }
    }

    private static Runnable pendingWake(LinkedBlockingQueue<Runnable> queue) throws InterruptedException {
        Runnable tick = queue.poll(3, TimeUnit.SECONDS);
        check(tick != null, "Missing fallback wake");
        return tick;
    }

    private static void checkGraph(TimelineChart chart) {
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 3600000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        DrawController.timeChanged(start + 1800000);
        chart.drawRequest();
        GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
        long revision = chart.prepare();
        byte[] whole = read();
        int oldX = chart.linePosition();
        check(pixel(whole, oldX, 3) == 0xff00ff, "Missing movie line");
        checkTiles(chart, whole);
        DrawController.timeChanged(start + 900000);
        GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
        byte[] moved = read();
        check(pixel(moved, oldX, 3) != 0xff00ff && pixel(moved, chart.linePosition(), 3) == 0xff00ff,
                "Stale movie line");
        check(chart.prepare() == revision, "Rebuilt base on line movement");
        GLGrab grab = new GLGrab(WIDTH, HEIGHT, 1, 0);
        try {
            ByteBuffer data = ByteBuffer.allocate(WIDTH * HEIGHT * 3);
            grab.renderFrame(data, chart);
            int i = (3 * WIDTH + chart.linePosition()) * 3;
            check((data.get(i) & 255) == 255 && data.get(i + 1) == 0 && (data.get(i + 2) & 255) == 255, "Timeline-only frame");
        } finally {
            grab.dispose();
        }

        chart.resize(WIDTH / 2, HEIGHT, WIDTH, HEIGHT * 2);
        GLGrab retina = new GLGrab(WIDTH, HEIGHT, 2, 0);
        try {
            ByteBuffer data = ByteBuffer.allocate(WIDTH * HEIGHT * 3);
            for (int scroll : new int[]{0, 137}) {
                chart.setViewport(HEIGHT, scroll);
                GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, scroll);
                byte[] screen = read();
                retina.renderFrame(data, chart);
                int line = chart.linePosition() * 2;
                for (int y = 0; y < HEIGHT; y++) {
                    for (int x = 0; x < WIDTH; x++) {
                        int rgb = (data.get() & 255) << 16 | (data.get() & 255) << 8 | (data.get() & 255);
                        check(rgb == pixel(screen, x, y), "Scrolled Retina capture at " + x + "," + y);
                        check((rgb == 0xff00ff) == (x == line - 1 || x == line), "Movie line width at " + x);
                    }
                }
            }
        } finally {
            retina.dispose();
        }

        chart.resize(213, 120, WIDTH, HEIGHT);
        GLTimeline.dispose();
        GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
        checkTiles(chart, read());
    }

    private static void checkTiles(TimelineChart chart, byte[] whole) {
        int limit = GL.maxRenderbufferSize;
        try {
            GLTimeline.dispose();
            GL.maxRenderbufferSize = 128;
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            check(Arrays.equals(whole, read()), "Tile seams or changes to clipping");
            GLTimeline.present(chart, 0, 0, 13, WIDTH, 120, 47);
            byte[] scrolled = read();
            int first = HEIGHT - 13 - 120;
            for (int row = 0; row < HEIGHT; row++) {
                int source = row >= first && row < first + 120 ? 47 + row - first : row;
                int stride = WIDTH * 4;
                int from = (HEIGHT - source - 1) * stride;
                int to = (HEIGHT - row - 1) * stride;
                check(Arrays.equals(whole, from, from + stride, scrolled, to, to + stride), "Scroll crop at " + row);
            }
        } finally {
            GL.maxRenderbufferSize = limit;
        }
    }
}
