package org.helioviewer.jhv.timelines.image;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;

import javax.annotation.Nullable;

import org.helioviewer.jhv.base.ArrayUtils;
import org.helioviewer.jhv.image.DecodedImage;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageFilter;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.layers.ImageData;
import org.helioviewer.jhv.metadata.MetaData;
import org.helioviewer.jhv.thread.AppThread;
import org.helioviewer.jhv.thread.LatestWorker;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.wcs.ImageGeometry;

// One image layer's samples for one origin: a column per frame time on a fixed grid of bins.
// Never cleared; a change of origin or sampling gives new columns. EDT only.
final class Columns {

    static final int MAX_BINS = 1024;
    private static final float CLIP = 0.01f; // fraction of the samples clipped to black and to white
    private static final float FLOOR = 1 / 255f; // one 8-bit gray step: the least median plus spread to divide by

    private static final ExecutorService pool = AppThread.createIdleExecutor("Timeline-Columns", 1);

    // What the columns are sampled from.
    record Origin(Frames frames, ImageFilter.Type filter, ImageProcessingSettings.FITSParameters fits) {}

    // Bin k stands for the value start + (k + 0.5) * step.
    record Grid(double start, double step, int bins) {
        double end() {
            return start + bins * step;
        }
    }

    // The time a frame stands for in its list: halfway to each neighbor, at most one median spacing;
    // the ends reach one spacing outward.
    record Interval(long start, long end) {
        static Interval of(Frames frames, JHVTime time) {
            int n = frames.size();
            long spacing = 60_000; // of a single frame
            if (n > 1) {
                long[] spacings = new long[n - 1];
                for (int k = 0; k < spacings.length; k++)
                    spacings[k] = frames.timeAt(k + 1).milli - frames.timeAt(k).milli;
                Arrays.sort(spacings);
                spacing = spacings[spacings.length / 2];
            }
            long t = time.milli;
            int i = frames.nearestIndex(time);
            long before = i > 0 ? Math.min((t - frames.timeAt(i - 1).milli) / 2, spacing) : spacing;
            long after = i < n - 1 ? Math.min((frames.timeAt(i + 1).milli - t) / 2, spacing) : spacing;
            return new Interval(t - before, t + after);
        }
    }

    // What a row takes from each frame.
    interface Sampling {
        // Fixed by the layer's first frame; null when the frame gives no bins.
        @Nullable
        Grid grid(ImageGeometry original, MetaData metaData);

        float[] sample(ImageBuffer buffer, ImageGeometry geometry, MetaData metaData, Grid grid);
    }

    private record Column(double pixelSize, Interval interval, float[] values) {}

    final Origin origin;
    private final boolean relative; // shade each bin against its own median over time
    @Nullable
    private Grid grid; // until a frame fixes it
    private final TreeMap<Long, Column> columns = new TreeMap<>();

    private final LatestWorker<Map<Long, float[]>> worker = new LatestWorker<>(pool);
    private Map<Long, float[]> shades; // from 0 to 1 per frame and bin; the last computed, possibly missing the newest columns
    private boolean stale; // columns changed since the last submission

    Columns(Origin _origin, @Nullable Grid _grid, boolean _relative) {
        origin = _origin;
        grid = _grid;
        relative = _relative;
    }

    @Nullable
    Grid grid() {
        return grid;
    }

    boolean isEmpty() {
        return columns.isEmpty();
    }

    // Keeps the sharpest image of each frame, drawn over its interval. True when a column was stored.
    boolean add(ImageData data, Sampling sampling, Interval interval) {
        DecodedImage image = data.image();
        ImageBuffer buffer = image.imageBuffer();
        ImageGeometry geometry = image.geometry();
        if (buffer.format == ImageBuffer.Format.RGBA32 || geometry.wcs.projection.isSurfaceMap())
            return false;
        long time = data.frame().time().milli;
        Column old = columns.get(time);
        if (old != null && old.pixelSize <= geometry.pixelSizeX)
            return false;
        if (grid == null)
            grid = sampling.grid(geometry.original, data.metaData());
        if (grid == null)
            return false;
        columns.put(time, new Column(geometry.pixelSizeX, interval, sampling.sample(buffer, geometry, data.metaData(), grid)));
        stale = true;
        return true;
    }

    // Bilinear between the four nearest pixels, at buffer coordinates with pixel centers on integers;
    // NaN outside the image or when one of the four is zero (masked).
    static float interpolate(ImageBuffer buffer, double x, double y) {
        int w = buffer.width, h = buffer.height;
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        if (x0 < 0 || y0 < 0 || x0 + 1 >= w || y0 + 1 >= h)
            return Float.NaN;
        int i0 = y0 * w + x0, i1 = i0 + w;
        float v00 = value(buffer, i0), v01 = value(buffer, i0 + 1), v10 = value(buffer, i1), v11 = value(buffer, i1 + 1);
        if (v00 == 0 || v01 == 0 || v10 == 0 || v11 == 0)
            return Float.NaN;
        double fx = x - x0, fy = y - y0;
        return (float) ((1 - fy) * ((1 - fx) * v00 + fx * v01) + fy * ((1 - fx) * v10 + fx * v11));
    }

    private static float value(ImageBuffer buffer, int index) {
        return buffer.format == ImageBuffer.Format.Gray8
                ? (((ByteBuffer) buffer.buffer).get(index) & 0xFF) / 255f
                : Float.float16ToFloat(((ShortBuffer) buffer.buffer).get(index));
    }

    // Opaque gray where this layer has data, from the last computed shades; new columns start a computation.
    void draw(int[] pixels, int width, double[] valueOfRow, TimeAxis.Mapper xMapper) {
        if (stale) {
            stale = false;
            submit();
        }
        if (shades == null)
            return;

        int[] binOfRow = new int[valueOfRow.length];
        for (int row = 0; row < valueOfRow.length; row++) {
            int bin = (int) Math.floor((valueOfRow[row] - grid.start) / grid.step);
            binOfRow[row] = bin >= 0 && bin < grid.bins ? bin : -1;
        }

        // The frame nearest the pixel's middle time whose interval overlaps the pixel.
        for (int col = 0; col < width; col++) {
            long t0 = xMapper.toValue(col), t1 = xMapper.toValue(col + 1), t = (t0 + t1) / 2;
            Map.Entry<Long, Column> before = columns.floorEntry(t), after = columns.ceilingEntry(t);
            boolean afterNearer = before == null || (after != null && after.getKey() - t < t - before.getKey());
            Map.Entry<Long, Column> near = afterNearer ? after : before, far = afterNearer ? before : after;
            Map.Entry<Long, Column> entry = overlaps(near, t0, t1) ? near : far;
            if (!overlaps(entry, t0, t1))
                continue;
            float[] shade = shades.get(entry.getKey());
            if (shade == null)
                continue;
            for (int row = 0; row < binOfRow.length; row++) {
                int bin = binOfRow[row];
                if (bin < 0 || Float.isNaN(shade[bin]))
                    continue;
                int gray = Math.clamp((int) (shade[bin] * 256), 0, 255);
                pixels[row * width + col] = 0xFF000000 | gray << 16 | gray << 8 | gray;
            }
        }
    }

    private static boolean overlaps(@Nullable Map.Entry<Long, Column> entry, long t0, long t1) {
        return entry != null && entry.getValue().interval.start < t1 && entry.getValue().interval.end >= t0;
    }

    // The columns so far, shaded on the worker.
    private void submit() {
        int n = columns.size();
        long[] times = new long[n];
        float[][] values = new float[n][];
        int i = 0;
        for (Map.Entry<Long, Column> e : columns.entrySet()) {
            times[i] = e.getKey();
            values[i++] = e.getValue().values();
        }
        int bins = values[0].length;
        worker.submit(() -> computeShades(times, values, bins, relative), (result, fresh) -> {
            shades = result;
            DrawController.drawRequest();
        });
    }

    // Relative: at each bin, the distance of each sample from the median over time, over that median plus the
    // spread (1.4826 times the median absolute distance). Then stretched between the CLIP and 1 - CLIP quantiles.
    private static Map<Long, float[]> computeShades(long[] times, float[][] values, int bins, boolean relative) {
        int n = times.length, valid = 0;
        float[][] shades = new float[n][bins];
        float[] column = new float[n];
        float[] all = new float[n * bins];
        for (int bin = 0; bin < bins; bin++) {
            float median = 0, scale = 1;
            if (relative) {
                int count = 0;
                for (int i = 0; i < n; i++)
                    if (!Float.isNaN(values[i][bin]))
                        column[count++] = values[i][bin];
                scale = 0; // no samples: every value is NaN
                if (count > 0) {
                    median = ArrayUtils.selectKth(column, 0, count - 1, count / 2);
                    for (int k = 0; k < count; k++)
                        column[k] = Math.abs(column[k] - median);
                    float spread = 1.4826f * ArrayUtils.selectKth(column, 0, count - 1, count / 2);
                    scale = 1 / Math.max(median + spread, FLOOR);
                }
            }
            for (int i = 0; i < n; i++) {
                float v = (values[i][bin] - median) * scale;
                shades[i][bin] = v;
                if (!Float.isNaN(v))
                    all[valid++] = v;
            }
        }

        if (valid == 0)
            valid = 1; // all missing: every shade is NaN
        float lo = ArrayUtils.selectKth(all, 0, valid - 1, (int) (CLIP * (valid - 1)));
        float hi = ArrayUtils.selectKth(all, 0, valid - 1, (int) ((1 - CLIP) * (valid - 1)));
        float scale = 1 / Math.max(hi - lo, 1e-6f);

        Map<Long, float[]> map = new HashMap<>(2 * n);
        for (int i = 0; i < n; i++) {
            for (int bin = 0; bin < bins; bin++)
                shades[i][bin] = (shades[i][bin] - lo) * scale;
            map.put(times[i], shades[i]);
        }
        return map;
    }

}
