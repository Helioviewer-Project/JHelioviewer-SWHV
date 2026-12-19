package org.helioviewer.jhv.timelines.image;

import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicReference;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.image.DecodedImage;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageFilter;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.layers.ImageData;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.math.Mat2;
import org.helioviewer.jhv.math.MathUtils;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.metadata.BasicMetaData;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.timelines.ReferenceChart;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.YAxis;
import org.helioviewer.jhv.wcs.ImageGeometry;

// The Height slice on synthetic coronagraph images: grid, sampling, shading, drawing, marks; the Latitude slice on synthetic disks.
public final class ImageSliceTest {

    private static final int N = 200;
    private static final long T0 = 1_700_000_000_000L;

    private interface Pixel {
        int at(int x, int y);
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void check(boolean ok, String what) {
        if (!ok)
            throw new AssertionError(what);
        System.out.println("ok: " + what);
    }

    private static <T> T edt(Callable<T> task) throws Exception {
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        EventQueue.invokeAndWait(() -> {
            try {
                result.set(task.call());
            } catch (Exception e) {
                failure.set(e);
            }
        });
        if (failure.get() != null)
            throw failure.get();
        return result.get();
    }

    private static void edt(Action action) throws Exception {
        edt(() -> {
            action.run();
            return null;
        });
    }

    private static Object field(Object owner, String name) throws Exception {
        for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(owner);
            } catch (NoSuchFieldException e) {
                // declared higher up
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static BasicMetaData coronagraph(double pixelSize, float inner) {
        ImageGeometry sized = new ImageGeometry(N, N, pixelSize);
        return new BasicMetaData(N, N, "check") {
            @Override
            public ImageGeometry getGeometry() {
                return sized;
            }

            @Override
            public float getInnerRadius() {
                return inner;
            }
        };
    }

    private static Frames.Frame frame(BasicMetaData meta, long t) {
        return new Frames.Frame(new JHVTime(t), meta, Frames.EMPTY_METAXML, null, 0);
    }

    private static DecodedImage image(BasicMetaData meta, Pixel f) {
        byte[] bytes = new byte[N * N];
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++)
                bytes[y * N + x] = (byte) f.at(x, y);
        return new DecodedImage(ImageBuffer.fromBytes(N, N, bytes), meta.getGeometry());
    }

    private static ImageData data(Frames.Frame frame, DecodedImage image) {
        return new ImageData(image, frame, frame.metaData().getViewpoint());
    }

    // A column standing for a minute each side.
    private static boolean put(Columns c, ImageData data, Columns.Sampling sampling) {
        long t = data.frame().time().milli;
        return c.add(data, sampling, new Columns.Interval(t - 60_000, t + 60_000));
    }

    // Distance from the image center in pixels.
    private static double distance(int x, int y) {
        return Math.hypot(x + .5 - N / 2., y + .5 - N / 2.);
    }

    @SuppressWarnings("unchecked")
    private static TreeMap<Long, float[]> columns(Columns c) throws Exception {
        TreeMap<Long, float[]> values = new TreeMap<>();
        for (Map.Entry<Long, ?> e : ((TreeMap<Long, ?>) field(c, "columns")).entrySet()) {
            Method m = e.getValue().getClass().getDeclaredMethod("values");
            m.setAccessible(true);
            values.put(e.getKey(), (float[]) m.invoke(e.getValue()));
        }
        return values;
    }

    // Starts the shading of new columns, then waits until the worker has delivered it.
    private static void shade(Columns... all) throws Exception {
        edt(() -> {
            for (Columns c : all)
                c.prepare();
        });
        long deadline = System.nanoTime() + 10_000_000_000L;
        for (Columns c : all) {
            Object worker = field(c, "worker");
            while (true) {
                boolean idle;
                synchronized (worker) {
                    idle = field(worker, "scheduled") == null && field(worker, "pending") == null;
                }
                if (idle)
                    break;
                check(System.nanoTime() < deadline, "shading finishes within 10 s");
                Thread.sleep(2);
            }
        }
        edt(() -> {}); // the delivery is queued on the EDT
    }

    @SuppressWarnings("unchecked")
    private static Map<ImageLayer, Columns> layerColumns(ImageSlice row) throws Exception {
        return (Map<ImageLayer, Columns>) field(row, "columns");
    }

    private static boolean sampled(ImageSlice row, ImageLayer layer) throws Exception {
        Columns c = layerColumns(row).get(layer);
        return c != null && !c.isEmpty();
    }

    // The row as the chart draws it, at a device scale.
    private static BufferedImage render(ImageSlice row, int w, int h, TimeAxis axis, int scale) throws Exception {
        shade(layerColumns(row).values().toArray(Columns[]::new));
        return edt(() -> {
            BufferedImage canvas = new BufferedImage(w * scale, h * scale, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = canvas.createGraphics();
            g.scale(scale, scale);
            row.draw(new ReferenceChart(g), new Rectangle(0, 0, w, h), axis);
            g.dispose();
            return canvas;
        });
    }

    private static void draw(Columns columns, int[] pixels, int width, double[] rows, TimeAxis.Mapper mapper) {
        BufferedImage image = new BufferedImage(width, rows.length, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        columns.draw(new ReferenceChart(g), new Rectangle(width, rows.length), width, rows, mapper);
        g.dispose();
        image.getRGB(0, 0, width, rows.length, pixels, 0, width);
    }

    private static int gray(int argb) {
        return (argb >> 16) & 0xFF;
    }

    private static String shape(ImageSlice row) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Object t : (List<?>) field(row, "tracks"))
            sb.append(((List<?>) t).size()).append(' ');
        return sb.toString().trim();
    }

    private static void affineSampling(BasicMetaData meta) {
        ImageGeometry geometry = new ImageGeometry(N, N, meta.getGeometry().wcs,
                new Mat2(.1, .04, -.03, -.08), new Vec2(70, 130));
        DecodedImage ramp = image(meta, (x, y) -> 20 + x);
        Columns.Grid grid = new Columns.Grid(1.5, .03, 20);
        for (int angle : new int[]{0, 45, 90, 180, 270}) {
            float[] values = new Sector(angle, 0).sample(ramp.imageBuffer(), geometry, null, grid);
            double theta = Math.toRadians(angle);
            double xPerRadius = (-.08 * Math.sin(theta) + .04 * Math.cos(theta)) / .0068;
            for (int bin = 0; bin < values.length; bin++) {
                double radius = grid.start() + (bin + .5) * grid.step();
                double expected = (89.5 + radius * xPerRadius) / 255;
                check(Math.abs(values[bin] - expected) < 1e-6, "sheared off-center sampling at PA " + angle + ", bin " + bin);
            }
        }
    }

    // A disk of 80 pixels radius in 0.0125 Rsun pixels, seen from an observer at Carrington-based longitude lon and
    // latitude b0, in degrees.
    private static BasicMetaData disk(double lon, double b0) {
        ImageGeometry sized = new ImageGeometry(N, N, 0.0125);
        Position p = new Position(new JHVTime(T0), 215, Math.toRadians(lon), Math.toRadians(b0));
        return new BasicMetaData(N, N, "check") {
            @Override
            public ImageGeometry getGeometry() {
                return sized;
            }

            @Override
            public Position getViewpoint() {
                return p;
            }
        };
    }

    private static void timeLatitude(ImageLayer layer) throws Exception {
        BasicMetaData face = disk(37, 0);
        ImageGeometry geometry = face.getGeometry();
        Columns.Grid grid = new Meridian(0, 0).grid(geometry, face);
        check(grid.start() == -90 && Math.abs(grid.end() - 90) < 1e-9 && grid.bins() == 252, "pole to pole, one bin per pixel at disk center: " + grid);

        // Along the central meridian the plane height is sin(latitude - B0), where the point faces the observer.
        DecodedImage ramp = image(face, (x, y) -> 20 + y);
        for (double b0 : new double[]{0, 7, -7}) {
            double tilt = Math.toRadians(b0);
            float[] values = new Meridian(0, 0).sample(ramp.imageBuffer(), geometry, disk(37, b0), grid);
            for (int bin = 0; bin < grid.bins(); bin++) {
                double latitude = Math.toRadians(grid.start() + (bin + .5) * grid.step());
                if (Math.cos(latitude - tilt) <= 0)
                    check(Float.isNaN(values[bin]), "B0 " + b0 + ": latitude " + Math.toDegrees(latitude) + " is on the far side");
                else {
                    double expected = (20 + N / 2. - .5 - Math.sin(latitude - tilt) / 0.0125) / 255;
                    check(Math.abs(values[bin] - expected) < 1e-5, "B0 " + b0 + ": bin " + bin + " samples the meridian, " + values[bin] * 255 + " for " + expected * 255);
                }
            }
        }

        // The frame's own observer, not the viewpoint it was decoded for.
        BasicMetaData tilted = disk(37, 20);
        Columns c = new Columns(null, null, false);
        put(c, new ImageData(image(tilted, (x, y) -> 20 + y), frame(tilted, T0), face.getViewpoint()), new Meridian(0, 0));
        float equator = columns(c).get(T0)[grid.bins() / 2] * 255;
        double atEquator = 20 + N / 2. - .5 - Math.sin(Math.toRadians(grid.start() + (grid.bins() / 2 + .5) * grid.step() - 20)) / 0.0125;
        check(Math.abs(equator - atEquator) < 1e-3, "sampled from the frame's observer at B0 20°: " + equator + " for " + atEquator);

        // Longitudes from and to the meridian, on a ramp across the disk: the mean of sin over [-15°, 30°] at the equator.
        DecodedImage across = image(face, (x, y) -> 20 + x);
        double a = Math.toRadians(-15), b = Math.toRadians(30);
        double meanX = (20 + N / 2. - .5 + (Math.cos(a) - Math.cos(b)) / (b - a) / 0.0125);
        float uneven = new Meridian(-15, 30).sample(across.imageBuffer(), geometry, face, grid)[grid.bins() / 2] * 255;
        check(Math.abs(uneven - meanX) < 0.05, "the longitudes span from -15° to 30°: " + uneven + " for " + meanX);

        // The row keeps the plain values: a north brighter than the south stays so in every frame.
        Pixel ns = (x, y) -> y < N / 2 ? 200 : 50;
        ImageSlice row = ImageSlice.instance();
        edt(() -> {
            row.setMode(ImageSlice.Mode.Latitude);
            row.setEnabled(true);
            for (int i = 0; i < 5; i++)
                row.add(layer, data(frame(face, T0 + i * 60_000), image(face, ns)));
        });
        YAxis axis = row.getYAxis();
        check(axis.start() == -90 && Math.abs(axis.end() - 90) < 1e-9, "the axis spans pole to pole: " + axis.start() + " .. " + axis.end());
        int ph = 180;
        BufferedImage canvas = render(row, 50, ph, new TimeAxis(T0 - 30_000, T0 + 270_000), 1);
        YAxis.Mapper m = axis.mapper(0, ph);
        int north = gray(canvas.getRGB(25, m.scaledToPixel(45))), south = gray(canvas.getRGB(25, m.scaledToPixel(-45)));
        check(north == 255 && south == 0, "north white, south black: " + north + ", " + south);

        // The longitudes are those the meridian passes while the column is drawn. The observer's longitude grows,
        // so the Carrington longitude at the meridian falls: earlier times are at positive offsets.
        double r = 360 / 27.2753 / 48; // per 30 minutes
        long half = 1_800_000;
        Frames earth = observerFrames(new long[]{0, 1, 2, 3}, half, 179.7, r);
        check(spans(meridian(earth, 1), r / 2, -r / 2), "30 min: an inner frame spans half a turn each side, across +-180°");
        check(spans(meridian(earth, 0), r, -r / 2) && spans(meridian(earth, 3), r / 2, -r),
                "the ends reach one spacing outward");
        Frames sixHours = observerFrames(new long[]{0, 1, 2}, 12 * half, 0, 12 * r);
        check(spans(meridian(sixHours, 1), 6 * r, -6 * r), "6 h: one frame's turn");
        Frames slow = observerFrames(new long[]{0, 1, 2}, half, 0, r / 5);
        check(spans(meridian(slow, 1), r / 10, -r / 10), "an observer turning slower spans less");
        Frames gap = observerFrames(new long[]{0, 1, 2, 50, 51, 52}, half, 0, r);
        check(spans(meridian(gap, 2), r / 2, -r) && spans(meridian(gap, 3), r, -r / 2),
                "into a gap the longitudes reach one spacing");
    }

    private static Meridian meridian(Frames frames, int k) {
        return Meridian.of(frames, frames.valueAt(k), Columns.Interval.of(frames, frames.timeAt(k)));
    }

    private static boolean spans(Meridian m, double from, double to) {
        boolean ok = Math.abs(m.from() - from) < 1e-9 && Math.abs(m.to() - to) < 1e-9;
        if (!ok)
            System.out.println("spans " + m + ", expected " + from + " .. " + to);
        return ok;
    }

    // Frames at the given steps, the observer turning by turn degrees per step.
    private static Frames observerFrames(long[] steps, long step, double lon0, double turn) {
        List<Frames.Frame> list = new ArrayList<>();
        for (long k : steps) {
            Position p = new Position(new JHVTime(T0 + k * step), 215, Math.toRadians(MathUtils.mapToMinus180To180(lon0 + k * turn)), 0);
            BasicMetaData meta = new BasicMetaData(N, N, "check") {
                @Override
                public Position getViewpoint() {
                    return p;
                }
            };
            list.add(new Frames.Frame(p.time, meta, Frames.EMPTY_METAXML, null, 0));
        }
        return new Frames(list);
    }

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        // The slice samples only while Timelines is shown.
        Field shown = Timelines.class.getDeclaredField("shown");
        shown.setAccessible(true);
        shown.setBoolean(null, true);

        // Fine layer: 0.05 Rsun pixels, occulter at 2 Rsun, image edge at 5 Rsun.
        BasicMetaData fine = coronagraph(0.05, 2);
        affineSampling(fine);
        Columns c = new Columns(null, null, true);
        check(put(c, data(frame(fine, T0), image(fine, (x, y) -> (int) Math.min(255, distance(x, y)))), new Sector(0, 0)), "the first image stores a column");
        check(Math.abs(c.grid().start() - 2) < 1e-9 && Math.abs(c.grid().end() - 5) < 0.06, "grid from the occulter to the inscribed circle: " + c.grid());
        float[] ramp = columns(c).get(T0);
        check(Math.abs(ramp[10] * 255 - 50.5) < 1.01 && Math.abs(ramp[50] * 255 - 90.5) < 1.01, "bins sample the right heights: " + ramp[10] * 255 + ", " + ramp[50] * 255);

        Columns disk = new Columns(null, null, true);
        BasicMetaData small = coronagraph(1. / N, 0);
        put(disk, data(frame(small, T0), image(small, (x, y) -> 100)), new Sector(0, 0));
        check(disk.isEmpty(), "heights start at 1 Rsun: an image reaching 0.7 Rsun gives nothing");

        ImageGeometry halfGeometry = new ImageGeometry(N / 2, N / 2, 0.1);
        check(!put(c, data(frame(fine, T0), new DecodedImage(ImageBuffer.fromBytes(N / 2, N / 2, new byte[N * N / 4]), halfGeometry)), new Sector(0, 0))
                && columns(c).get(T0)[50] > 0.3, "a coarser image of a frame does not replace a sharper one");

        // Position angle counterclockwise from north: north half 200, south 50; east half 120, west 30.
        Pixel ns = (x, y) -> y < N / 2 ? 200 : 50;
        Pixel ew = (x, y) -> x < N / 2 ? 120 : 30;
        double[][] expected = {{0, 200, -1}, {90, -1, 120}, {180, 50, -1}, {270, -1, 30}};
        for (double[] e : expected) {
            Columns d = new Columns(null, null, true);
            put(d, data(frame(fine, T0), image(fine, ns)), new Sector(e[0], 10));
            put(d, data(frame(fine, T0 + 60_000), image(fine, ew)), new Sector(e[0], 10));
            float a = columns(d).get(T0)[20] * 255, b = columns(d).get(T0 + 60_000)[20] * 255;
            if (e[1] >= 0)
                check(Math.abs(a - e[1]) < 1, "PA " + e[0] + " gives " + e[1] + ", got " + a);
            if (e[2] >= 0)
                check(Math.abs(b - e[2]) < 1, "PA " + e[0] + " gives " + e[2] + ", got " + b);
        }
        Columns full = new Columns(null, null, true);
        put(full, data(frame(fine, T0), image(fine, ns)), new Sector(0, 360));
        check(Math.abs(columns(full).get(T0)[20] * 255 - 125) < 3, "width 360 averages the halves");

        Columns masked = new Columns(null, null, true);
        put(masked, data(frame(fine, T0), image(fine, (x, y) -> distance(x, y) < 70 ? 0 : 100)), new Sector(0, 10));
        float[] maskedColumn = columns(masked).get(T0);
        check(Float.isNaN(maskedColumn[10]) && maskedColumn[50] * 255 > 99, "zero pixels are masked: 2.5 Rsun empty, 4.5 Rsun sampled");

        // Brightness relative to the median orders the grays: 61 frames a minute apart at 95, 100 and 105 in turn,
        // single frames at other levels.
        int frames = 61;
        int[] probes = {12, 24, 36, 48}, probeLevels = {110, 85, 255, 1};
        Columns bg = new Columns(null, null, true);
        for (int i = 0; i < frames; i++) {
            int level = 95 + 5 * (i % 3);
            for (int k = 0; k < probes.length; k++)
                if (probes[k] == i)
                    level = probeLevels[k];
            int l = level;
            put(bg, data(frame(fine, T0 + i * 60_000L), image(fine, (x, y) -> l)), new Sector(90, 10));
        }
        int w = frames * 10, h = 60;
        double[] heightOfRow = new double[h];
        for (int row = 0; row < h; row++)
            heightOfRow[row] = 2.5 + row * 0.03;
        int[] pixels = new int[w * h];
        TimeAxis.Mapper bgMapper = new TimeAxis(T0 - 30_000, T0 + frames * 60_000L - 30_000).mapper(0, w);
        edt(() -> draw(bg, pixels, w, heightOfRow, bgMapper));
        check(pixels[30 * w + 5] == 0, "nothing drawn before the shading is computed");
        shade(bg);
        edt(() -> draw(bg, pixels, w, heightOfRow, bgMapper));
        int white = gray(pixels[30 * w + 365]), above = gray(pixels[30 * w + 125]), mid = gray(pixels[30 * w + 315]);
        int below = gray(pixels[30 * w + 245]), black = gray(pixels[30 * w + 485]);
        check(pixels[30 * w + 5] >>> 24 == 0xFF, "opaque where there is data");
        check(white == 255 && above > mid && mid > below && black == 0,
                "110 > 100 > 85 in gray, 255 and 1 clipped: " + white + " " + above + " " + mid + " " + below + " " + black);

        // A frame stands for halfway to each neighbor in its list, at most one median spacing.
        Frames list = observerFrames(new long[]{0, 1, 2, 3, 10}, 60_000, 0, 0);
        Columns.Interval middle = Columns.Interval.of(list, list.timeAt(1)), first = Columns.Interval.of(list, list.timeAt(0));
        Columns.Interval beforeGap = Columns.Interval.of(list, list.timeAt(3)), last = Columns.Interval.of(list, list.timeAt(4));
        check(middle.start() == T0 + 30_000 && middle.end() == T0 + 90_000, "an inner frame reaches halfway to each neighbor: " + middle);
        check(first.start() == T0 - 60_000 && last.end() == T0 + 660_000, "the ends reach one spacing outward: " + first + ", " + last);
        check(beforeGap.end() == T0 + 240_000, "into a gap a frame reaches one spacing: " + beforeGap);

        // Frames 1 and 2 of the list never shown: their times stay empty.
        Columns holes = new Columns(null, null, true);
        for (int k : new int[]{0, 3})
            holes.add(data(frame(fine, list.timeAt(k).milli), image(fine, (x, y) -> 100)), new Sector(90, 10), Columns.Interval.of(list, list.timeAt(k)));
        int hw = 40;
        int[] holePixels = new int[hw * h];
        TimeAxis.Mapper holeMapper = new TimeAxis(T0 - 20_000, T0 + 200_000).mapper(0, hw);
        shade(holes);
        edt(() -> draw(holes, holePixels, hw, heightOfRow, holeMapper));
        // 5.5 s per pixel column: T0 + 13 s in frame 0, T0 + 79 s in frame 1, T0 + 183.5 s in frame 3.
        check(holePixels[30 * hw + 6] >>> 24 == 0xFF && holePixels[30 * hw + 37] >>> 24 == 0xFF, "shown frames draw over their intervals");
        check(holePixels[30 * hw + 18] == 0, "a frame never shown leaves its interval empty");
        // One pixel from T0 + 100 s to T0 + 160 s: mostly frame 2, never shown, and 10 s of frame 3.
        int[] widePixel = new int[h];
        edt(() -> draw(holes, widePixel, 1, heightOfRow, new TimeAxis(T0 + 100_000, T0 + 160_000).mapper(0, 1)));
        check(widePixel[30] >>> 24 == 0xFF, "a pixel shows a shown frame whose interval overlaps it");

        // The Height slice: an inner fine layer and an outer coarse layer.
        BasicMetaData coarse = coronagraph(0.2, 4);
        ImageLayer inner = edt(ImageLayer::create);
        ImageLayer outer = edt(ImageLayer::create);
        ImageSlice row = ImageSlice.instance();
        edt(() -> {
            inner.setEnabled(true);
            outer.setEnabled(true);
            row.add(inner, data(frame(fine, T0), image(fine, (x, y) -> 100)));
        });
        check(!sampled(row, inner), "a disabled slice samples nothing");
        // Thirteen frames each at 100; frame 6 is bright in the inner layer and dark in the outer one.
        edt(() -> {
            row.setEnabled(true);
            for (int i = 0; i < 13; i++) {
                int up = i == 6 ? 200 : 100, down = i == 6 ? 1 : 100;
                row.add(inner, data(frame(fine, T0 + i * 60_000), image(fine, (x, y) -> up)));
                row.add(outer, data(frame(coarse, T0 + i * 60_000 + 30_000), image(coarse, (x, y) -> down)));
            }
        });
        YAxis axis = row.getYAxis();
        check(Math.abs(axis.start() - 2) < 1e-9 && Math.abs(axis.end() - 20) < 0.2, "the axis spans both layers: " + axis.start() + " .. " + axis.end());

        edt(() -> {
            axis.reset(5, 10);
            ImageLayers.arrangeMultiView();
        });
        check(axis.start() == 5 && axis.end() == 10, "the height zoom stays while the heights stay");
        edt(row::resetAxis);
        check(Math.abs(axis.start() - 2) < 1e-9 && Math.abs(axis.end() - 20) < 0.2, "an explicit reset fits the heights again");

        int ph = 560;
        YAxis.Mapper m = axis.mapper(0, ph);
        TimeAxis plotAxis = new TimeAxis(T0 - 120_000, T0 + 780_000);
        BufferedImage canvas = render(row, 300, ph, plotAxis, 1);
        int late = 163; // T0 + 369 s: nearest to frame 6 of both layers
        check(gray(canvas.getRGB(late, m.scaledToPixel(3))) > 140, "3 Rsun: inside the outer occulter, the inner layer");
        check(gray(canvas.getRGB(late, m.scaledToPixel(4.5))) < 115, "4 to 5 Rsun: the later layer draws over the earlier one");
        check(gray(canvas.getRGB(late, m.scaledToPixel(10))) < 115, "10 Rsun: only the outer layer");
        check(canvas.getRGB(5, m.scaledToPixel(10)) >>> 24 == 0, "no data before the first frame");

        edt(() -> Layers.reorderImageLayer(1, 0));
        canvas = render(row, 300, ph, plotAxis, 1);
        check(gray(canvas.getRGB(late, m.scaledToPixel(4.5))) > 140, "reordering the image layers reorders the slice");

        edt(() -> outer.setEnabled(false));
        canvas = render(row, 300, ph, plotAxis, 1);
        check(Math.abs(axis.end() - 5) < 0.06, "a hidden layer does not contribute: axis " + axis.start() + " .. " + axis.end());
        check(gray(canvas.getRGB(late, axis.mapper(0, ph).scaledToPixel(4.5))) > 140, "and the inner layer shows where it was covered");

        // Device resolution: a front rising 0.2 Rsun per frame, 60 bins in 40 rows; at 2x, paired rows differ.
        edt(() -> {
            row.setSector(90, 10);
            for (int i = 0; i < 13; i++) {
                double front = 2.5 + 0.2 * i;
                row.add(inner, data(frame(fine, T0 + i * 60_000), image(fine,
                        (x, y) -> Math.abs(distance(x, y) * 0.05 - front) < 0.1 ? 200 : 100)));
            }
            row.resetAxis();
        });
        TimeAxis frontAxis = new TimeAxis(T0 - 30_000, T0 + 13 * 60_000 - 30_000);
        BufferedImage twoX = render(row, 130, 40, frontAxis, 2);
        int split = 0;
        for (int y = 0; y + 1 < twoX.getHeight(); y += 2)
            for (int x = 0; x < twoX.getWidth(); x++)
                if (twoX.getRGB(x, y) != twoX.getRGB(x, y + 1))
                    split++;
        check(split > 0, "at 2x the row has its own device rows: " + split + " pixels differ from the row above");
        edt(() -> {
            BufferedImage fractional = new BufferedImage(210, 80, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = fractional.createGraphics();
            g.scale(1.25, 1.25);
            row.draw(new ReferenceChart(g), new Rectangle(61, 5, 101, 41), frontAxis);
            g.dispose();
            // The right edge is round(162 * 1.25) = 203, one past round(61 * 1.25) + round(101 * 1.25).
            check(fractional.getRGB(202, 25) >>> 24 != 0 && fractional.getRGB(203, 25) == 0,
                    "fractional-scale slice reaches the rounded right edge");
        });
        edt(() -> outer.setEnabled(true));

        // Marks.
        edt(() -> row.setSector(45, 20));
        check(!sampled(row, inner) && !sampled(row, outer), "a sector change clears every layer");
        edt(() -> row.add(inner, data(frame(fine, T0), image(fine, (x, y) -> 100))));
        Columns before = layerColumns(row).get(inner);
        edt(() -> {
            inner.getProcessingSettings().setFilter(ImageFilter.Type.WOW);
            row.add(inner, data(frame(fine, T0 + 60_000), image(fine, (x, y) -> 100)));
        });
        Columns after = layerColumns(row).get(inner);
        check(after != before && columns(after).keySet().equals(Set.of(T0 + 60_000)) && after.grid() == before.grid(),
                "a new filter starts new columns on the same heights");
        edt(() -> {
            inner.getProcessingSettings().setFilter(ImageFilter.Type.None);
            row.setEnabled(false);
            row.setEnabled(true);
        });
        int fw = 200;
        Rectangle area = new Rectangle(0, 0, fw, ph);
        TimeAxis frameAxis = new TimeAxis(T0, T0 + 20 * 60_000L);
        TimeAxis.Mapper xm = frameAxis.mapper(0, fw);
        check(!edt(() -> row.markPoint(new Point(20, 400), area, xm, false)) && shape(row).isEmpty(), "without data a Shift+click is left to the chart");
        edt(() -> row.add(outer, data(frame(coarse, T0), image(coarse, (x, y) -> 100))));

        Action releaseShift = () -> edt(row::endMarks);
        check(edt(() -> row.markPoint(new Point(20, 400), area, xm, false)), "a Shift+click with data is taken");
        edt(() -> {
            row.markPoint(new Point(60, 350), area, xm, false);
            row.markPoint(new Point(100, 280), area, xm, false);
        });
        check(shape(row).equals("3"), "three Shift+clicks make one line of two segments: " + shape(row));
        releaseShift.run();
        edt(() -> {
            row.markPoint(new Point(40, 200), area, xm, false);
            row.markPoint(new Point(80, 150), area, xm, false);
        });
        check(shape(row).equals("3 2"), "after Shift is released, Shift+clicks start a second line: " + shape(row));
        check(edt(() -> row.markPoint(new Point(60, 351), area, xm, true)) && shape(row).equals("2 2"), "Alt+click on a point deletes it: " + shape(row));
        check(!edt(() -> row.markPoint(new Point(150, 50), area, xm, true)) && shape(row).equals("2 2"), "Alt+click on empty space is left to the chart: " + shape(row));
        edt(() -> row.markPoint(new Point(120, 100), area, xm, false));
        check(shape(row).equals("2 3"), "while Shift stays down, Alt+clicks do not end the line: " + shape(row));
        edt(() -> row.markPoint(new Point(120, 300), area, xm, false));
        check(shape(row).equals("2 3"), "a second point at the same time is ignored: " + shape(row));
        edt(() -> {
            row.markPoint(new Point(40, 200), area, xm, true);
            row.markPoint(new Point(80, 150), area, xm, true);
            row.markPoint(new Point(120, 100), area, xm, true);
        });
        check(shape(row).equals("2"), "deleting all points of a line removes it: " + shape(row));
        edt(() -> row.markPoint(new Point(140, 120), area, xm, false));
        check(shape(row).equals("2 1"), "then a Shift+click starts a new line: " + shape(row));
        edt(() -> {
            row.markPoint(new Point(160, 60), area, xm, false);
            row.markPoint(new Point(180, 30), area, xm, false);
        });
        check(shape(row).equals("2 3"), "and it extends: " + shape(row));
        releaseShift.run();
        edt(() -> row.markPoint(new Point(20, 400), area, xm, true));
        check(shape(row).equals("3"), "deleting an ended line down to one point removes it: " + shape(row));
        edt(() -> row.markPoint(new Point(30, 450), area, xm, false));
        check(shape(row).equals("3 1"), "a first point shows while drawing: " + shape(row));
        releaseShift.run();
        check(shape(row).equals("3"), "releasing Shift after one point leaves no lone point: " + shape(row));
        edt(() -> {
            row.markPoint(new Point(10, 500), area, xm, false);
            row.markPoint(new Point(30, 480), area, xm, false);
            row.markPoint(new Point(10, 500), area, xm, true);
        });
        check(shape(row).equals("3 1"), "the line being drawn keeps its one point after a delete: " + shape(row));
        releaseShift.run();
        check(shape(row).equals("3"), "until Shift is released: " + shape(row));

        // Labels stay inside the plot: a steep line along the right edge and a flat one along the top.
        edt(() -> {
            row.clearMarks();
            row.markPoint(new Point(fw - 8, 500), area, xm, false);
            row.markPoint(new Point(fw - 4, 100), area, xm, false);
        });
        releaseShift.run();
        edt(() -> {
            row.markPoint(new Point(10, 5), area, xm, false);
            row.markPoint(new Point(150, 6), area, xm, false);
        });
        releaseShift.run();
        check(shape(row).equals("2 2"), "two edge lines: " + shape(row));
        int margin = 40;
        for (int scale = 1; scale <= 2; scale++) {
            int s = scale;
            BufferedImage plot = new BufferedImage((fw + 2 * margin) * scale, (ph + 2 * margin) * scale, BufferedImage.TYPE_INT_RGB);
            edt(() -> {
                Graphics2D pg = plot.createGraphics();
                pg.setColor(Color.BLUE);
                pg.fillRect(0, 0, plot.getWidth(), plot.getHeight());
                pg.scale(s, s);
                pg.translate(margin, margin);
                pg.setColor(Color.GRAY);
                pg.fill(area);
                pg.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
                pg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                row.drawOver(new ReferenceChart(pg), area, frameAxis);
                pg.dispose();
            });
            int outside = 0;
            for (int y = 0; y < plot.getHeight(); y++)
                for (int x = 0; x < plot.getWidth(); x++) {
                    boolean in = x >= (margin - 4) * scale && x < (margin + fw + 4) * scale && y >= (margin - 4) * scale && y < (margin + ph + 4) * scale;
                    if (!in && (plot.getRGB(x, y) & 0xFFFFFF) != 0x0000FF)
                        outside++;
                }
            check(outside == 0, scale + "x: nothing drawn beyond the marks' own size outside the plot, " + outside + " pixels");
        }

        timeLatitude(outer);

        // Hiding Timelines stops sampling and keeps the row on.
        long hidden = T0 + 3_600_000;
        edt(Timelines::hide);
        edt(() -> row.add(outer, data(frame(coarse, hidden), image(coarse, (x, y) -> 100))));
        check(row.isEnabled() && !columns(layerColumns(row).get(outer)).containsKey(hidden), "with Timelines hidden the slice samples nothing");

        System.out.println("PASS");
        System.exit(0);
    }

}
