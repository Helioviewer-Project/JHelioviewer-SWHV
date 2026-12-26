package org.helioviewer.jhv.opengl;

import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.timelines.ChartGraphics;
import org.helioviewer.jhv.timelines.DrawController;
import org.helioviewer.jhv.timelines.GraphGeometry;
import org.helioviewer.jhv.timelines.Rect;
import org.helioviewer.jhv.timelines.TimeTicks;
import org.helioviewer.jhv.timelines.TimelineChart;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.band.BandImporter;

import org.json.JSONArray;
import org.json.JSONObject;

public final class TimelineRenderingTest {
    private static final int WIDTH = 320, HEIGHT = 180;
    private static final ChartGraphics.Theme THEME = new ChartGraphics.Theme(Colors.Gray.argb(), Colors.Black.argb(),
            Colors.DarkGray.argb(), Colors.White.argb(), Colors.White.argb(), Colors.Blue.argb(), Colors.Magenta.argb());
    private static final ByteBuffer RGBA = ByteBuffer.allocateDirect(WIDTH * HEIGHT * 4);

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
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
                if (pass == 1)
                    break; // the rest does not depend on the context
                for (double scale : new double[]{1, 1.25, 1.5, 1.75, 2})
                    checkLabels(scale);
                checkGlyphSize(1.25, 1.75);
                checkGlyphSize(1.5, 1.5);
                checkGlyphSize(1.75, 1.25);
                checkEdges();
                checkCapture(0);
                checkCapture(4);
                checkGraph(chart);
                checkPlaybackWakes();
                checkRemap();
                checkBandLimits();
                checkLevelColors();
                checkFittedBars();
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
        g.setColor(Colors.Black.argb());
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(Colors.Red.argb());
        g.setClip(new Rect(5, 0, 70, 100));
        g.trace(0, 0, 80, 31);
        g.setClip(null);
        g.trace(8, 92, 8, 92);
        g.trace(20, 92, 40, Integer.MAX_VALUE);
        g.setColor(Colors.Green.argb());
        g.trace(90, 85, 100, 5);
        g.setColor(Colors.Blue.argb());
        g.fillRect(110, 0, 100, 90);
        float[] shades = {0, .5f, 1, Float.NaN};
        float[] clipped = {-.25f, .75f, 1.25f, .4999f};
        g.slice(115, 10, new float[][]{null, shades, shades, clipped, null}, new int[]{2, 1, 0, 3, -1});
        byte[] ramp = new byte[256];
        for (int i = 0; i < 256; i++)
            ramp[i] = (byte) i;
        byte[] crop = {0, 64, (byte) 128, (byte) 255};
        LUT palette = LUT.fromOpaqueRgb("ramp", ramp, ramp, ramp);
        byte[] offscreen = {1, 2, 3, 4};
        g.radio(offscreen, 2, 2, palette, -40, 50, -10, 30);
        g.radio(crop, 2, 2, palette, 130, 50, 150, 30);
        check(g.cropCount() == 1, "Offscreen radio crop should be culled");
        g.setColor(Colors.White.argb());
        g.drawString("μ T°", 160, 45);
        g.verticalLabel("MHz", 220, 80);
        g.drawCircle(240, 40, 6);
        ChartAtlas atlas = new ChartAtlas(g);
        ChartFont font = new ChartFont(ChartGraphics.TextStyle.REGULAR);
        try {
            byte[] icon = {(byte) 128, 0, 0, (byte) 128, 0, 0, 0, 0};
            atlas.icon(new SWEKIconImages.Pixels(2, 1, icon), 155, 20, 1, 1);
            g.setColor(0x80FF0000);
            font.draw(atlas, "■", 1, 1, 264, 130, false, false);
            // Force an icon page refill between two draws of the same glyph.
            byte[] green = {0, -1, 0, -1};
            byte[] blue = {0, 0, -1, -1};
            atlas.icon(new SWEKIconImages.Pixels(1, 1, green), 280, 110, 512, 512);
            atlas.icon(new SWEKIconImages.Pixels(1, 1, blue), 300, 110, 512, 512);
            font.draw(atlas, "■", 1, 1, 284, 130, false, false);
            g.end();
        } finally {
            font.dispose();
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
        check(pixel(image, 281, 115) == 0x00ff00 && pixel(image, 301, 115) == 0x0000ff, "Icon page refill");
        check(pixel(image, 268, 126) == 0x800000 && pixel(image, 288, 126) == 0x807f00, "Glyph tint over icons");
        boolean label = false, vertical = false;
        for (int y = 0; y < 90; y++) {
            for (int x = 160; x < 200; x++)
                label |= pixel(image, x, y) != 255;
            for (int x = 205; x < 225; x++)
                vertical |= pixel(image, x, y) == 0xffffff;
        }
        check(label && vertical, "Missing text");
        g.releaseUnusedCrops();
        check(g.cropCount() == 1, "Released a crop that was drawn");
        g.releaseUnusedCrops();
        check(g.cropCount() == 0, "Kept a crop that is no longer drawn");
    }

    private static void checkLabels(double scale) {
        GLChart g = GLTimeline.painter();
        g.begin(THEME, 0, 0, WIDTH, HEIGHT, scale, scale, 0, 0);
        g.setColor(Colors.Black.argb());
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(Colors.White.argb());
        check(g.stringWidth("1".repeat(40000)) > 200000, "Long external label");
        check(g.stringWidth("") == 0 && g.drawString("", 0, 0) == 0, "Empty label");
        int width = g.stringWidth("2026-11-11 11:11:11");
        check(width == 105 && g.drawString("2026-08-08 08:08:08", 4, 14) == width, "Tabular digits at " + scale);
        int minuteWidth = g.stringWidth("1970-01-01 00:00") + TimeTicks.LABEL_GAP;
        check(TimeTicks.step(g, 0, 60_000, minuteWidth).millis() == 60_000
                && TimeTicks.step(g, 0, 60_000, minuteWidth - 1).millis() == 120_000, "Minute tick spacing at " + scale);
        g.drawString("R☉", 4, 32);
        g.verticalLabel("R☉", 44, 44);
        g.drawString("☉", 4, 54);
        g.drawString("\uDBFF\uDFFF", 24, 54);
        g.drawString("Å", 4, 74);
        g.drawString("A\u030A", 24, 74);
        g.drawString("42 km/s", 60, 32);
        g.outlinedLabel("42 km/s", 60, 54);
        g.setFont(ChartGraphics.TextStyle.BOLD);
        g.drawString("42 km/s", 60, 74);
        g.setFont(ChartGraphics.TextStyle.ICONS);
        g.drawString(Buttons.chevronDownGlyph, 120, 32);
        g.end();

        byte[] image = read();
        int[] sun = labelMask(image, scale, 4, 54, 12, false);
        int[] missing = labelMask(image, scale, 24, 54, 12, false);
        check(ink(sun) > 0 && !Arrays.equals(sun, missing), "Missing astronomical Sun at " + scale);
        check(Arrays.equals(labelMask(image, scale, 4, 74, 12, false), labelMask(image, scale, 24, 74, 12, false)),
                "Combining ring at " + scale);
        check(Arrays.equals(labelMask(image, scale, 4, 32, 18, false), labelMask(image, scale, 44, 44, 18, true)),
                "Rotated glyph alignment at " + scale);
        int regular = ink(labelMask(image, scale, 60, 32, 44, false));
        int outline = ink(labelMask(image, scale, 60, 54, 44, false));
        int bold = ink(labelMask(image, scale, 60, 74, 44, false));
        check(regular > 0 && bold > regular && outline > bold, "Label styles at " + scale);
        check(ink(labelMask(image, scale, 120, 32, 18, false)) > 0, "Chevron at " + scale);
    }

    private static int[] labelMask(byte[] image, double scale, int x, int baseline, int width, boolean vertical) {
        int px = (int) Math.round(x * scale);
        int py = (int) Math.round(baseline * scale);
        int columns = (int) Math.round(width * scale);
        int[] mask = new int[columns * (int) (16 * scale)];
        int index = 0;
        for (int row = (int) (-12 * scale); row < 4 * scale; row++) {
            for (int col = 0; col < columns; col++) {
                int rgb = vertical ? pixel(image, px + row, py - 1 - col) : pixel(image, px + col, py + row);
                mask[index++] = rgb & 255;
            }
        }
        return mask;
    }

    private static int ink(int[] mask) {
        int sum = 0;
        for (int value : mask)
            sum += value;
        return sum;
    }

    private static void checkGlyphSize(double sx, double sy) {
        GLChart g = GLTimeline.painter();
        g.begin(THEME, 0, 0, WIDTH, HEIGHT, sx, sy, 0, 0);
        g.setColor(Colors.Black.argb());
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(Colors.White.argb());
        g.drawString("■", 8, 24);
        g.outlinedLabel("■", 40, 24);
        g.end();

        // U+25A0 in DejaVu Sans Condensed measures 1407 × 1568 design units per 2048 em.
        // Sum antialiased coverage through the centre to detect subpixel sizing errors.
        byte[] image = read();
        for (int x : new int[]{8, 40}) {
            int cx = (int) ((x + 4) * sx);
            int cy = (int) (20 * sy);
            double width = 0, height = 0;
            for (int i = -12; i <= 12; i++) {
                width += (pixel(image, cx + i, cy) & 255) / 255.0;
                height += (pixel(image, cx, cy + i) & 255) / 255.0;
            }
            int halo = x == 8 ? 0 : 2;
            check(Math.abs(width - (11 * 1407 / 2048.0 + halo) * sx) < 0.05, "Glyph width at " + sx + "×" + sy);
            check(Math.abs(height - (11 * 1568 / 2048.0 + halo) * sy) < 0.05, "Glyph height at " + sx + "×" + sy);
        }
    }

    private static void checkEdges() {
        GLChart g = GLTimeline.painter();
        g.begin(THEME, 0, 0, WIDTH, HEIGHT, 1.5, 1.5, -2, -3);
        g.setColor(Colors.Black.argb());
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setClip(new Rect(5, 5, 4, 4));
        g.setColor(Colors.Red.argb());
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setClip(null);
        g.drawLine(0, Integer.MAX_VALUE, WIDTH, Integer.MAX_VALUE);
        g.drawLine(Integer.MIN_VALUE, 0, Integer.MIN_VALUE, HEIGHT);
        g.setColor(Colors.Green.argb());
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
                    g.setColor(Colors.Blue.argb());
                    g.fillRect(0, 0, w, graph);
                    g.setColor(Colors.Green.argb());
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
        DrawController.setSelectedInterval(start, start + 180_000);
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
            first.setDataColor(Colors.Red.argb());
            second.setDataColor(Colors.Green.argb());
            DrawController.setSelectedInterval(start, start + 120_000);
            check(!first.isRemapping() && !second.isRemapping(), "Projected before measuring the new layout");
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
            int right = DrawController.getGeometry().area().right();
            before = wakes[0];
            DrawController.pan(120, 87, 10, 6);
            check(wakes[0] == before + 1, "Diagonal pan issued multiple redraws");
            grab.renderFrame(frame, chart);
            check(framePixel(frame, 120, 93) == 0x00ff00 && framePixel(frame, right - 5, 93) != 0x00ff00,
                    "Pending pan lost the crossing segment or extended past the last sample");
            DrawController.pan(120, 87, 0, -6);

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

    // A segment has the color of the level at which it starts.
    private static void checkLevelColors() throws Exception {
        LinkedBlockingQueue<Runnable> queue = holdCallbacks();
        TimelineChart chart = new TimelineChart(THEME, () -> {});
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 120_000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        chart.setActive(true);
        try {
            JSONObject type = new JSONObject().put("name", "levels").put("range", new JSONArray("[0,16]"))
                    .put("levels", new JSONArray("[{'range':[0,8],'color':'#ff0000'},{'range':[8,16],'color':'#00ff00'}]"));
            BandImporter.loadBand(new JSONObject().put("fullResolution", true).put("bandType", type)
                    .put("data", new JSONArray("[[1700000000,4],[1700000060,12],[1700000120,12]]")));
            while (TimelineLayers.get().isEmpty())
                pendingWake(queue).run();
            ((Band) TimelineLayers.get().getFirst()).setMulticolor(true);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            byte[] image = read();
            Rect plot = DrawController.getGeometry().area();
            check(columnHas(image, plot, .45, 0xff0000) && !columnHas(image, plot, .45, 0x00ff00), "First segment lost the color of its start");
            check(columnHas(image, plot, .75, 0x00ff00) && !columnHas(image, plot, .75, 0xff0000), "Second segment lost the color of its start");
        } finally {
            chart.setActive(false);
            while (!TimelineLayers.get().isEmpty())
                TimelineLayers.remove(TimelineLayers.get().getFirst());
        }
    }

    private static boolean columnHas(byte[] image, Rect plot, double fraction, int color) {
        int x = plot.x() + (int) (fraction * plot.width());
        for (int y = plot.y(); y < plot.bottom(); y++) {
            if (pixel(image, x, y) == color)
                return true;
        }
        return false;
    }

    private static void checkBandLimits() throws Exception {
        LinkedBlockingQueue<Runnable> queue = holdCallbacks();
        TimelineChart chart = new TimelineChart(THEME, () -> {});
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 120_000);
        DrawController.timeChanged(start - 60_000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        chart.setActive(true);
        try {
            JSONObject type = new JSONObject().put("name", "limits").put("scale", "logarithmic")
                    .put("range", new JSONArray("[0.1,10]"))
                    .put("warningLevels", new JSONArray().put(new JSONObject().put("value", 0).put("label", "invalid")));
            BandImporter.loadBand(new JSONObject().put("fullResolution", true).put("bandType", type)
                    .put("data", new JSONArray("[[1700000000,1],[1700000020,1],[1700000030,0],[1700000060,2],"
                            + "[1700000090,0],[1700000100,4],[1700000120,4],[1700000120,1]]")));
            while (TimelineLayers.get().isEmpty())
                pendingWake(queue).run();
            Band band = (Band) TimelineLayers.get().getFirst();
            band.setDataColor(Colors.Red.argb());
            band.zoomToFitAxis();
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            byte[] image = read();
            GraphGeometry geometry = DrawController.getGeometry();
            check(pixel(image, 70, geometry.area().bottom() - 1) == 0xff0000, "Fitted minimum was clipped");
            check(pixel(image, 180, 87) == 0xff0000, "Isolated sample missing");
            check(pixel(image, geometry.area().right() - 1, 87) == 0xff0000, "Vertical run at the final timestamp was clipped");
            check(pixel(image, 150, 87) != 0xff0000 && pixel(image, 150, 87) != 0xffffff,
                    "Joined a gap or drew a non-finite warning");

            // At half scale the last logical pixel rounds onto the exclusive clip edge.
            chart.resize(2 * WIDTH, 2 * HEIGHT, 2 * WIDTH, 2 * HEIGHT);
            GLGrab grab = new GLGrab(WIDTH, HEIGHT, 1, 0);
            try {
                ByteBuffer frame = ByteBuffer.allocate(WIDTH * HEIGHT * 3);
                grab.renderFrame(frame, chart);
                check(framePixel(frame, 35, geometry.area().bottom() / 2 - 1) == 0xff0000, "Export clipped the fitted minimum");
                check(framePixel(frame, geometry.area().right() / 2 - 1, 87) == 0xff0000, "Export clipped the final timestamp");
            } finally {
                grab.dispose();
            }
            chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
            for (String unit : new String[]{"degree", "log₁₀(1/cm³)"}) {
                int count = TimelineLayers.get().size();
                BandImporter.loadBand(new JSONObject().put("bandType", new JSONObject().put("name", unit).put("unitLabel", unit)));
                while (TimelineLayers.get().size() == count)
                    pendingWake(queue).run();
            }
            GLChart g = GLTimeline.painter();
            chart.prepare(g);
            g.setFont(ChartGraphics.TextStyle.BOLD);
            check(geometry.axisX(1) + g.stringWidth("degree") < geometry.axisX(2)
                    && geometry.axisX(2) + g.stringWidth("log₁₀(1/cm³)") <= geometry.rightEdge(), "Axis titles overlap");
            check(geometry.yAxisHit(geometry.axisX(1), 50) == geometry.axes().get(1)
                    && geometry.yAxisHit(geometry.axisX(2) - 1, 50) == geometry.axes().get(1)
                    && geometry.yAxisHit(geometry.axisX(2), 50) == geometry.axes().get(2), "Axis hit bounds differ from labels");
            Rect plot = geometry.area();
            check(!plot.contains(plot.x(), plot.bottom()) && geometry.inXAxisOrAbove(plot.x(), plot.bottom()),
                    "Plot bottom boundary overlapped the X-axis hit zone");
            ImageLayer movie = ImageLayer.create();
            try {
                Method setFrames = ImageLayer.class.getDeclaredMethod("setFrames", Frames.class);
                setFrames.setAccessible(true);
                setFrames.invoke(movie, Frames.synthetic(start, start + 120_000, 1));
                Layers.setActiveImageLayer(movie);
                DrawController.setSelectedInterval(start, start + 120_000);
                chart.prepare(g);
                Player.setTime(new JHVTime(start + 60_000));
                DrawController.timeChanged(start + 60_000);
                int lineX = chart.linePosition();
                check(chart.press(lineX, plot.y() + 5, true, false, false) == TimelineChart.Cursor.RESIZE,
                        "Movie line press did not enter resize mode");
                chart.drag(plot.right(), plot.y() + 5);
                check(Player.getTime().milli == start + 120_000, "Movie line drag did not reach the right endpoint");
                chart.drag(plot.x() - 20, plot.y() + 5);
                check(Player.getTime().milli == start, "Movie line drag did not clamp to the left endpoint");
                chart.release(plot.x() - 20, plot.y() + 5);
                Player.setTime(new JHVTime(start + 119_000));
                DrawController.timeChanged(start + 119_000);
                chart.press(plot.right(), plot.y() + 5, true, false, false);
                chart.release(plot.right(), plot.y() + 5);
                chart.click(plot.right(), plot.y() + 5, 0, 0, 1);
                check(Player.getTime().milli == start + 119_000, "Stationary click on exclusive right edge moved the movie frame");
            } finally {
                Layers.remove(movie);
                DrawController.timeChanged(start - 60_000);
            }

            int pointerX = geometry.axisX(1) + 6, pointerY = 55;
            chart.resize(WIDTH - 1, HEIGHT, WIDTH - 1, HEIGHT);
            chart.prepare(g);
            chart.move(pointerX, pointerY);
            chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            byte[] resized = read();
            chart.exit();
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            check(!Arrays.equals(resized, read()), "Resize lost the highlight on a measured axis");
            chart.move(pointerX, pointerY);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            check(Arrays.equals(resized, read()), "Moving back onto the same axis changed its highlight");
            chart.exit();
            chart.resize(180, HEIGHT, 180, HEIGHT);
            GLTimeline.present(chart, 0, 0, 0, 180, HEIGHT, 0);
            check(geometry.area().width() >= 40, "Long unit label consumed the narrow plot");
            chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
            long day = 1_700_006_400_000L;
            DrawController.setSelectedInterval(day + 3_660_000, day + 3_720_000);
            GLTimeline.presentStrip(chart, 0, 0, WIDTH - 50, 20);
            check(pixel(read(), 11, HEIGHT - 1) == 0, "One-minute strip selection disappeared");
        } finally {
            chart.setActive(false);
            while (!TimelineLayers.get().isEmpty())
                TimelineLayers.remove(TimelineLayers.get().getFirst());
        }
    }

    private static void checkFittedBars() throws Exception {
        LinkedBlockingQueue<Runnable> queue = holdCallbacks();
        TimelineChart chart = new TimelineChart(THEME, () -> {});
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 120_000);
        DrawController.timeChanged(start - 60_000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        chart.setActive(true);
        try {
            for (String mode : new String[]{"positive", "negative", "logarithmic", "mixed"}) {
                int sign = mode.equals("negative") ? -1 : 1;
                JSONObject type = new JSONObject().put("name", "bars").put("plotType", "bar").put("barWidth", 20);
                if (mode.equals("logarithmic"))
                    type.put("scale", mode).put("range", new JSONArray("[0.1,10]"));
                String data = mode.equals("mixed") ? "[[1700000020,0.05],[1700000100,-10]]" : "[[1700000020,1],[1700000100,4]]";
                BandImporter.loadBand(new JSONObject().put("fullResolution", true).put("bandType", type)
                        .put("multiplier", sign).put("data", new JSONArray(data)));
                while (TimelineLayers.get().isEmpty())
                    pendingWake(queue).run();
                Band band = (Band) TimelineLayers.get().getFirst();
                band.setDataColor(Colors.Red.argb());
                band.zoomToFitAxis();
                chart.prepare(GLTimeline.painter());
                GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
                byte[] image = read();
                GraphGeometry geometry = DrawController.getGeometry();
                int y = sign > 0 && !mode.equals("mixed") ? geometry.area().bottom() - 1 : geometry.area().y();
                check(pixel(image, 70, y) == 0xff0000 && pixel(image, 70, 87) != 0xff0000,
                        "Fitted bar lost its baseline or height for " + mode);
                if (mode.equals("mixed"))
                    check(pixel(image, 70, y + 1) != 0xff0000, "Subpixel bar exceeded one row");
                else if (mode.equals("logarithmic"))
                    check(band.getYAxis().start() == 1, "Logarithmic bar axis included zero");
                else
                    check(pixel(image, 70, y - 20 * sign) == 0xff0000, "Fitted bar collapsed for " + mode);
                TimelineLayers.remove(band);
            }
        } finally {
            chart.setActive(false);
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
            GLChart painter = GLTimeline.painter();
            int initial = wakes[0];
            DrawController.timeChanged(start + 1000);
            Runnable tick = pendingWake(queue);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            tick.run();
            check(wakes[0] == initial, "Timer requested a second swap for a displayed movie line");

            long revision = chart.prepare(painter);
            DrawController.timeChanged(start + 600000);
            DrawController.dataChanged();
            DrawController.dataChanged();
            grab.renderFrame(ByteBuffer.allocate(WIDTH * HEIGHT * 3), chart);
            check(chart.prepare(painter) == revision + 1, "Export missed or repeated a pending graph update");
            pendingWake(queue).run();
            check(wakes[0] == initial + 1, "An exported graph still needs exactly one display wake");
            check(queue.poll(120, TimeUnit.MILLISECONDS) == null, "Timer kept polling an idle graph");

            DrawController.dataChanged();
            DrawController.timeChanged(start - 600000);
            tick = pendingWake(queue);
            GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
            tick.run();
            check(wakes[0] == initial + 1 && chart.prepare(painter) == revision + 2 && chart.linePosition() == -1,
                    "Graph and line changes should share one presentation");
            int beforeInput = wakes[0];
            DrawController.dataChanged();
            DrawController.moveX(1);
            check(wakes[0] == beforeInput + 1, "Pending data delayed a pan");
            long panned = chart.prepareForDisplay(painter, revision + 2);
            DrawController.zoomXY(WIDTH / 2, HEIGHT / 2, 1, false, false, false);
            check(wakes[0] == beforeInput + 2 && chart.prepareForDisplay(painter, panned) == panned + 1, "Zoom waited for a timer");

            int beforeEdit = wakes[0];
            DrawController.drawRequest();
            check(wakes[0] == beforeEdit + 1 && chart.prepareForDisplay(painter, panned + 1) == panned + 2, "Edit waited for a timer");
            long first = panned + 2;
            long begin = System.nanoTime();
            long last = first;
            for (int i = 0; i < 100; i++) {
                DrawController.dataChanged();
                DrawController.timeChanged(start + i * 1000L);
                last = chart.prepareForDisplay(painter, last);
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
        GLChart painter = GLTimeline.painter();
        long start = 1_700_000_000_000L;
        DrawController.setSelectedInterval(start, start + 3600000);
        chart.resize(WIDTH, HEIGHT, WIDTH, HEIGHT);
        DrawController.timeChanged(start + 1800000);
        chart.drawRequest();
        GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
        long revision = chart.prepare(painter);
        byte[] whole = read();
        int oldX = chart.linePosition();
        check(pixel(whole, oldX, 3) == 0xff00ff, "Missing movie line");
        checkTiles(chart, whole);
        DrawController.timeChanged(start + 900000);
        GLTimeline.present(chart, 0, 0, 0, WIDTH, HEIGHT, 0);
        byte[] moved = read();
        check(pixel(moved, oldX, 3) != 0xff00ff && pixel(moved, chart.linePosition(), 3) == 0xff00ff,
                "Stale movie line");
        check(chart.prepare(painter) == revision, "Rebuilt base on line movement");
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
