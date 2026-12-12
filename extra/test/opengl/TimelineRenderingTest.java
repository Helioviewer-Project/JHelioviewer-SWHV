package org.helioviewer.jhv.opengl;

import java.awt.Color;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.IndexColorModel;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Arrays;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.timelines.chart.TimelineChart;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawController;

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
                checkCapture(0);
                checkCapture(4);
                checkGraph(chart);
                checkPlaybackWakes();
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
        g.slice(new Rectangle(115, 10, 4, 5), new float[][]{null, shades, shades, null}, new int[]{2, 1, 0, 3, -1});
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

    private static void checkCapture(int samples) {
        int w = 17, scene = 11, graph = 7;
        GLFrameCapture capture = new GLFrameCapture(w, scene + graph, scene, samples);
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

    private static void checkPlaybackWakes() throws Exception {
        // Drive the timer callback between presentations without depending on wall-clock timing.
        Method tick = DrawController.class.getDeclaredMethod("flushDrawRequests");
        tick.setAccessible(true);
        int[] wakes = {0};
        TimelineChart chart = new TimelineChart(THEME, () -> wakes[0]++);
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 3600000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        tick.invoke(null);
        DrawController.addDrawListener(chart);
        GLGrab grab = new GLGrab(WIDTH, HEIGHT, 1, 0);
        try {
            DrawController.timeChanged(start + 1000);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            tick.invoke(null);
            check(wakes[0] == 0, "Timer requested a second swap for a displayed movie line");

            DrawController.timeChanged(start + 600000);
            grab.renderFrame(ByteBuffer.allocate(WIDTH * HEIGHT * 3), chart);
            tick.invoke(null);
            tick.invoke(null);
            check(wakes[0] == 1, "An exported line still needs exactly one display wake");

            long revision = chart.prepare();
            DrawController.drawRequest();
            DrawController.timeChanged(start - 600000);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            tick.invoke(null);
            check(wakes[0] == 2 && chart.prepare() > revision, "Clearing the line should leave the graph redraw pending");
        } finally {
            DrawController.removeDrawListener(chart);
            grab.dispose();
        }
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
        int limit = GL.maxTextureSize;
        try {
            GLTimeline.dispose();
            GL.maxTextureSize = 128;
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
            GL.maxTextureSize = limit;
        }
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
    }
}
