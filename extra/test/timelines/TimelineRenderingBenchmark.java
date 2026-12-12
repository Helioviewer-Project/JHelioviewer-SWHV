package org.helioviewer.jhv.timelines.band;

import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.LongUnaryOperator;

import javax.imageio.ImageIO;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.image.nio.MappedImageFactory;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.opengl.GL;
import org.helioviewer.jhv.opengl.GLGrab;
import org.helioviewer.jhv.opengl.GLTimeline;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.chart.TimelineChart;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.GraphGeometry;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.YAxis;

import org.json.JSONArray;
import org.json.JSONObject;
import org.lwjgl.opengles.GLES30;

// Opt-in ANGLE pbuffer benchmark of the production renderer.
public final class TimelineRenderingBenchmark {
    private static final Font FONT = new Font("SansSerif", Font.PLAIN, 12);
    private static final ChartGraphics.Theme THEME = new ChartGraphics.Theme(Color.GRAY, Color.BLACK,
            Color.DARK_GRAY, Color.WHITE, Color.WHITE, Color.GRAY, Color.WHITE, FONT, FONT.deriveFont(Font.BOLD));
    private static ByteBuffer readback;
    private static final long START = 1_700_006_400_000L;
    private static final int WIDTH = 1200;
    private static final int HEIGHT = 700;
    private static final int STEPS = 12;
    private static final int WARMUP = 3;
    private static final int RUNS = 7;
    private static final Method BUILD = method(Band.class, "buildPolylines", List.class,
            TimeAxis.Mapper.class, YAxis.Mapper.class, LongUnaryOperator.class, boolean.class);
    private static final Field GRAPH = field(Band.class, "graphData");
    private static final Method SET_AXIS = method(TimeAxis.class, "set", long.class, long.class);
    private static final Method STACKED = method(GraphGeometry.class, "setStacked", boolean.class);
    private static final Field CURRENT_TIME = field(DrawController.class, "currentTime");

    private static Method method(Class<?> type, String name, Class<?>... parameters) {
        try {
            Method result = type.getDeclaredMethod(name, parameters);
            result.setAccessible(true);
            return result;
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static Field field(Class<?> type, String name) {
        try {
            Field result = type.getDeclaredField(name);
            result.setAccessible(true);
            return result;
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.US);
        Platform.init();
        Path output = Path.of(args[0]);
        Files.createDirectories(output);
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        Path ffmpeg = Path.of(Directories.libCacheDir, "ffmpeg");
        Files.copy(Path.of(args[1]), ffmpeg, StandardCopyOption.REPLACE_EXISTING);
        if (!ffmpeg.toFile().setExecutable(true))
            throw new IllegalStateException("Cannot make benchmark FFmpeg executable");
        AppInit.loadSpice();
        System.out.printf("JVM=%s OS=%s %s arch=%s%n", System.getProperty("java.runtime.version"),
                System.getProperty("os.name"), System.getProperty("os.version"), System.getProperty("os.arch"));
        try {
            EventQueue.invokeAndWait(() -> {
                try {
                    run(output);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        } finally {
            // AWT and application executors may otherwise retain the benchmark process.
            System.out.flush();
        }
        System.exit(0);
    }

    private static void run(Path output) throws Exception {
        int scale = Integer.getInteger("jhv.benchmark.scale", 2);
        readback = ByteBuffer.allocateDirect(WIDTH * HEIGHT * scale * scale * 4);
        AngleRenderer renderer = AngleRenderer.pbuffer(WIDTH * scale, HEIGHT * scale);
        try {
            checkCache(scale);
            runFixtures(output, scale);
        } finally {
            renderer.destroy();
        }
    }

    private static void runFixtures(Path output, int scale) throws Exception {
        for (String workload : List.of("reduced", "full", "multicolor")) {
            String selected = System.getProperty("jhv.benchmark.workload");
            if (selected != null && !selected.equals(workload))
                continue;
            List<Band> bands = fixture(workload);
            try {
                for (boolean stacked : new boolean[]{false, true}) {
                    String name = workload + "-" + (stacked ? "stacked" : "overlay") + "-" + scale + "x";
                    measure(bands, stacked, scale, name, output);
                }
            } finally {
                bands.forEach(Band::remove);
            }
        }
    }

    private static void checkCache(int scale) throws Exception {
        Band band = new Band(new BandType(new JSONObject().put("name", "cache-check")
                .put("range", new JSONArray(List.of(0, 100)))), true);
        Class<?> type = TimelineChart.class;
        TimelineChart chart = new TimelineChart(THEME, () -> {});
        try {
            band.setDataColor(Color.RED);
            BandCache cache = (BandCache) field(Band.class, "bandCache").get(band);
            cache.addToCache(band.getYAxis(), new float[]{50, 50, 50, Float.NaN, 50, 50},
                    new long[]{START, START + 20_000, START + 40_000, START + 50_000, START + 60_000, START + 100_000});
            field(type, "layers").set(chart, List.of(band));
            chart.resize(WIDTH, HEIGHT, WIDTH * scale, HEIGHT * scale);
            GraphGeometry geometry = DrawController.getGeometry();
            geometry.setSize(WIDTH, HEIGHT);
            STACKED.invoke(geometry, false);
            geometry.layout(List.of(band));
            SET_AXIS.invoke(DrawController.selectedAxis, START, START + 100_000);
            CURRENT_TIME.setLong(null, START - 1000);
            prepare(List.of(band), geometry, scale);
            chart.drawRequest();
            present(chart);
            BufferedImage frame = snapshot(chart);
            if (frame.getWidth() != WIDTH * scale || frame.getHeight() != HEIGHT * scale)
                throw new AssertionError("Recording lost device resolution");
            int x = scale * geometry.xMapper(DrawController.selectedAxis).toPixel(START + 30_000);
            int gap = scale * geometry.xMapper(DrawController.selectedAxis).toPixel(START + 50_000);
            int y = scale * geometry.yMapper(band.getYAxis()).dataToPixel(50);
            int red = 0;
            for (int dy = -3; dy <= 3; dy++) {
                if (frame.getRGB(x, y + dy) == Color.RED.getRGB())
                    red++;
                if (frame.getRGB(gap, y + dy) == Color.RED.getRGB())
                    throw new AssertionError("Chart cache bridges a data gap");
            }
            if (red != 1)
                throw new AssertionError("Chart cache has " + red + " red pixels across a one-device-pixel stroke");
            if (frame.getRGB(x, y) != Color.RED.getRGB())
                throw new AssertionError("Three-vertex trace misses its exact device-pixel row");
            JSONArray levels = new JSONArray()
                    .put(new JSONObject().put("range", new JSONArray(List.of(0, 49))).put("color", "#ff0000"))
                    .put(new JSONObject().put("range", new JSONArray(List.of(50, 100))).put("color", "#00ff00"));
            Band colored = new Band(new BandType(new JSONObject().put("name", "color-check")
                    .put("range", new JSONArray(List.of(0, 100))).put("levels", levels)), true);
            try {
                colored.setDataColor(Color.BLUE);
                BandCache colors = (BandCache) field(Band.class, "bandCache").get(colored);
                colors.addToCache(colored.getYAxis(), new float[]{25, 25, 75, 75, Float.NaN, 25, 25},
                        new long[]{START, START + 20_000, START + 40_000, START + 60_000,
                                START + 70_000, START + 80_000, START + 100_000});
                field(type, "layers").set(chart, List.of(colored));
                geometry.layout(List.of(colored));
                prepare(List.of(colored), geometry, scale);
                chart.drawRequest();
                present(chart);
                frame = snapshot(chart);
                for (int i = 0; i < 2; i++) {
                    int cx = scale * geometry.xMapper(DrawController.selectedAxis).toPixel(START + (i == 0 ? 10_000 : 50_000));
                    int cy = scale * geometry.yMapper(colored.getYAxis()).dataToPixel(i == 0 ? 25 : 75);
                    int expected = (i == 0 ? Color.RED : Color.GREEN).getRGB();
                    int pixels = 0;
                    for (int dy = -3; dy <= 3; dy++)
                        if (frame.getRGB(cx, cy + dy) == expected)
                            pixels++;
                    if (pixels != 1)
                        throw new AssertionError("Multicolor run lost its color or one-device-pixel stroke");
                    if (frame.getRGB(cx, cy) != expected)
                        throw new AssertionError("Multicolor run misses its exact device-pixel row");
                }
                int gapX = scale * geometry.xMapper(DrawController.selectedAxis).toPixel(START + 75_000);
                for (int row = scale * geometry.area().y; row < scale * geometry.graphBottom(); row++) {
                    int rgb = frame.getRGB(gapX, row);
                    if (rgb == Color.RED.getRGB() || rgb == Color.GREEN.getRGB())
                        throw new AssertionError("Multicolor runs bridge a data gap");
                }
            } finally {
                colored.remove();
                field(type, "layers").set(chart, List.of(band));
                geometry.layout(List.of(band));
            }
            System.out.println("CHECK multicolor runs, one-pixel strokes and gaps passed");
            chart.resize(WIDTH - 100, HEIGHT - 100, (WIDTH - 100) * scale, (HEIGHT - 100) * scale);
            geometry.setSize(WIDTH - 100, HEIGHT - 100);
            geometry.layout(List.of(band));
            prepare(List.of(band), geometry, scale);
            chart.drawRequest();
            present(chart);
            frame = snapshot(chart);
            if (frame.getWidth() != (WIDTH - 100) * scale || frame.getHeight() != (HEIGHT - 100) * scale)
                throw new AssertionError("Recording dimensions did not follow resize");
            System.out.println("CHECK cache resolution, one-pixel stroke, exact placement, gaps and resize passed");
        } finally {
            band.remove();
        }
    }

    private static List<Band> fixture(String workload) throws Exception {
        List<Band> bands = new ArrayList<>();
        Color[] colors = {Color.WHITE, Color.CYAN, Color.YELLOW, Color.GREEN, Color.MAGENTA};
        int count = "reduced".equals(workload) ? 4320 : 100_000;
        long cadence = "reduced".equals(workload) ? 60_000 : 1000;
        for (int layer = 0; layer < 5; layer++) {
            JSONObject type = new JSONObject().put("name", "trace-" + layer).put("unitLabel", "counts")
                    .put("range", new JSONArray(List.of(0, 100)));
            if ("multicolor".equals(workload)) {
                JSONArray levels = new JSONArray();
                String[] names = {"green", "yellow", "red"};
                for (int i = 0; i < names.length; i++)
                    levels.put(new JSONObject().put("range", new JSONArray(List.of(i * 34, (i + 1) * 34))).put("color", names[i]));
                type.put("levels", levels);
            }
            Band band = new Band(new BandType(type), !"reduced".equals(workload));
            band.setDataColor(colors[layer]);
            long[] dates = new long[count];
            float[] values = new float[count];
            for (int i = 0; i < count; i++) {
                dates[i] = START + cadence * i;
                values[i] = i % 997 == 0 ? Float.NaN : (float) (50 + 30 * Math.sin(i * .019 + layer)
                        + 15 * Math.sin(i * .0013 + layer));
            }
            BandCache cache = (BandCache) field(Band.class, "bandCache").get(band);
            cache.addToCache(band.getYAxis(), values, dates);
            bands.add(band);
        }
        System.out.printf("FIXTURE %s layers=5 samples/layer=%d cadence=%d ms fullResolution=%s%n",
                workload, count, cadence, !"reduced".equals(workload));
        return bands;
    }

    private static void prepare(List<Band> bands, GraphGeometry geometry, int scale) throws Exception {
        for (Band band : bands) {
            Rectangle area = geometry.getLayerArea(band);
            BandCache cache = (BandCache) field(Band.class, "bandCache").get(band);
            List<List<BandCache.DateValue>> raw = cache.getValues(scale * area.width,
                    DrawController.selectedAxis.start(), DrawController.selectedAxis.end());
            GRAPH.set(band, BUILD.invoke(null, raw, geometry.xMapper(DrawController.selectedAxis),
                    geometry.yMapper(band.getYAxis(), area), LongUnaryOperator.identity(), band.isMulticolor()));
        }
    }

    private static void measure(List<Band> bands, boolean stacked, int scale, String name, Path output) throws Exception {
        TimelineChart chart = new TimelineChart(THEME, () -> {});
        field(TimelineChart.class, "layers").set(chart, new ArrayList<TimelineLayer>(bands));
        chart.resize(WIDTH, HEIGHT, WIDTH * scale, HEIGHT * scale);
        GraphGeometry geometry = DrawController.getGeometry();
        geometry.setSize(WIDTH, HEIGHT);
        STACKED.invoke(geometry, stacked);
        geometry.layout(new ArrayList<TimelineLayer>(bands));
        long duration = "reduced".equals(name.split("-")[0]) ? 86_400_000 : 50_000_000;
        GLGrab grab = new GLGrab(WIDTH, 696, 1, 0);
        ByteBuffer frame = ByteBuffer.allocateDirect(WIDTH * 696 * 3);
        try {
            for (String action : List.of("pan", "zoom", "cached", "export-cached", "export-redraw")) {
                double[][] values = new double[4][RUNS];
                BufferedImage completed = null;
                for (int run = -WARMUP; run < RUNS; run++) {
                    double prep = 0, capture = 0;
                    SET_AXIS.invoke(DrawController.selectedAxis, START, START + duration);
                    prepare(bands, geometry, scale);
                    chart.drawRequest();
                    present(chart);
                    read(chart);
                    if (action.startsWith("export"))
                        grab.renderFrame(frame, chart);
                    long before = System.nanoTime();
                    for (int step = 0; step < STEPS; step++) {
                        boolean redraw = !"cached".equals(action) && !"export-cached".equals(action);
                        long begin = System.nanoTime();
                        if (redraw) {
                            long shift = duration * step / 100;
                            long span = "zoom".equals(action) ? (long) (duration * Math.pow(.9, step)) : duration;
                            SET_AXIS.invoke(DrawController.selectedAxis, START + shift, START + shift + span);
                            prepare(bands, geometry, scale);
                            chart.drawRequest();
                        }
                        long prepared = System.nanoTime();
                        CURRENT_TIME.setLong(null, DrawController.selectedAxis.start() + duration * step / STEPS);
                        present(chart);
                        long painted = System.nanoTime();
                        if (action.startsWith("export")) {
                            grab.renderFrame(frame, chart);
                        }
                        long captured = System.nanoTime();
                        prep += prepared - begin;
                        capture += captured - painted;
                    }
                    long queued = System.nanoTime();
                    GLES30.glFinish();
                    if (run >= 0) {
                        values[0][run] = (System.nanoTime() - before) / 1e6 / STEPS;
                        values[3][run] = (queued - before) / 1e6 / STEPS;
                        values[1][run] = prep / 1e6 / STEPS;
                        values[2][run] = capture / 1e6 / STEPS;
                        if (run == RUNS - 1)
                            completed = pixels(chart);
                    }
                }
                String key = name + "-" + action;
                System.out.printf("RESULT %s total=%.3f prep=%.3f capture=%.3f submitted=%.3f ms/frame%n",
                        key, median(values[0]), median(values[1]), median(values[2]), median(values[3]));
                Path image = output.resolve(key + ".png");
                ImageIO.write(completed, "png", image.toFile());
            }
            if (scale == 2 && !stacked)
                movie(chart, grab, bands, geometry, scale, name, output);
        } finally {
            grab.dispose();
        }
    }

    private static void movie(TimelineChart chart, GLGrab grab, List<Band> bands, GraphGeometry geometry,
                              int scale, String name, Path output) throws Exception {
        Class<?> writerType = Class.forName("org.helioviewer.jhv.movie.ExportWriter");
        Class<?> formatType = Class.forName("org.helioviewer.jhv.movie.ExportFormat");
        Constructor<?> constructor = writerType.getDeclaredConstructor(formatType, int.class, int.class, int.class);
        constructor.setAccessible(true);
        Method encode = method(writerType, "encode", BufferedImage.class);
        Method close = method(writerType, "close");
        for (boolean redraw : new boolean[]{false, true}) {
            Object writer = constructor.newInstance(formatType.getField("H264").get(null), WIDTH, 696, 30);
            double captured = 0, encoded = 0;
            long before = System.nanoTime();
            for (int i = 0; i < 60; i++) {
                long frameStart = System.nanoTime();
                if (redraw) {
                    long start = START + 100_000 * i;
                    SET_AXIS.invoke(DrawController.selectedAxis, start, start + 50_000_000);
                    prepare(bands, geometry, scale);
                    chart.drawRequest();
                }
                CURRENT_TIME.setLong(null, DrawController.selectedAxis.start() + 800_000 * i);
                present(chart);
                BufferedImage frame = MappedImageFactory.createRGBImage(grab.w, grab.h);
                long captureEnd;
                try {
                    grab.renderFrame(MappedImageFactory.getByteBuffer(frame), chart);
                    captureEnd = System.nanoTime();
                    encode.invoke(writer, frame);
                } finally {
                    MappedImageFactory.free(frame);
                }
                captured += captureEnd - frameStart;
                encoded += System.nanoTime() - captureEnd;
            }
            long closeStart = System.nanoTime();
            Path movie = Path.of((String) close.invoke(writer));
            double closeMillis = (System.nanoTime() - closeStart) / 1e6;
            Files.move(movie, output.resolve(name + (redraw ? "-redraw.mp4" : "-cached.mp4")), StandardCopyOption.REPLACE_EXISTING);
            System.out.printf("MOVIE %s %s capture=%.3f write=%.3f ms/frame ffmpeg=%.1f total=%.1f ms frames=60%n",
                    name, redraw ? "redraw" : "cached", captured / 1e6 / 60, encoded / 1e6 / 60,
                    closeMillis, (System.nanoTime() - before) / 1e6);
        }
    }

    private static void present(TimelineChart chart) {
        GLTimeline.present(chart, 0, 0, 0, chart.pixelWidth(), chart.pixelHeight(), 0);
    }

    private static void read(TimelineChart chart) {
        GL.glReadPixels(0, 0, chart.pixelWidth(), chart.pixelHeight(), GL.RGBA, GL.UNSIGNED_BYTE, readback.clear());
        if (GL.glGetError() != GL.NO_ERROR)
            throw new AssertionError("GL error during chart benchmark");
    }

    private static BufferedImage snapshot(TimelineChart chart) {
        read(chart);
        return pixels(chart);
    }

    private static BufferedImage pixels(TimelineChart chart) {
        int w = chart.pixelWidth(), h = chart.pixelHeight();
        BufferedImage result = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = h - 1; y >= 0; y--)
            for (int x = 0; x < w; x++)
                result.setRGB(x, y, readback.getInt() >>> 8);
        return result;
    }

    private static double median(double[] values) {
        Arrays.sort(values);
        return values[values.length / 2];
    }
}
