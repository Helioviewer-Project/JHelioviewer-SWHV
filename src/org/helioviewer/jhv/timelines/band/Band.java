package org.helioviewer.jhv.timelines.band;

import java.io.BufferedWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.function.Consumer;
import java.util.function.LongUnaryOperator;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.DisplaySettings;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.astronomy.GOESLevel;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.thread.AppThread;
import org.helioviewer.jhv.thread.LatestWorker;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.time.Interval;
import org.helioviewer.jhv.time.RequestCache;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.ChartGraphics;
import org.helioviewer.jhv.timelines.DrawConstants;
import org.helioviewer.jhv.timelines.DrawController;
import org.helioviewer.jhv.timelines.Rect;
import org.helioviewer.jhv.timelines.TimeAxis;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.YAxis;

import org.json.JSONArray;
import org.json.JSONObject;

public final class Band extends TimelineLayer {

    private record Polyline(int[] xPoints, int[] yPoints, float[] values) {}

    private record Bar(int x1, int y1, int x2, int y2, int levelColor) {}

    private sealed interface GraphData {}

    private record LineGraph(List<Polyline> polylines) implements GraphData {}

    private record BarGraph(List<Bar> bars) implements GraphData {}

    private static final GraphData EMPTY = new LineGraph(List.of());
    private static final Colors.Data bandColors = new Colors.Data(DisplaySettings.getUITheme() == DisplaySettings.UITheme.Dark);
    private static final int GRAPH_THREADS = Math.clamp(Runtime.getRuntime().availableProcessors() - 1, 1, 8);
    private static final ExecutorService graphPool = AppThread.createIdleExecutor("Timeline-Graph", GRAPH_THREADS);

    private static final int MAX_REQUEST_DAYS = 21;
    private static final long REFRESH_INTERVAL = 15 * TimeUtils.MINUTE_IN_MILLIS;
    private static final long MAX_DATA_DELAY = 3 * TimeUtils.DAY_IN_MILLIS;

    private final BandType bandType;
    private final boolean fullResolution;

    private final YAxis yAxis;
    private final LatestWorker<GraphData> graphWorker = new LatestWorker<>(graphPool);

    private RequestCache requestCache;
    private long lastRefresh = System.currentTimeMillis();
    private BandCache bandCache;
    private GraphData graphData = EMPTY;
    private @Nullable Rect plotArea;
    private @Nullable FutureTask<GraphData> remap;
    private int graphColor = bandColors.getNextColor();
    private PropagationModel propagationModel = new PropagationModel.Delay(0);
    private boolean multicolor;

    public Band(BandType _bandType) {
        this(_bandType, false);
    }

    public Band(BandType _bandType, boolean _fullResolution) {
        bandType = _bandType;
        fullResolution = _fullResolution;
        multicolor = bandType.hasLevels();
        yAxis = new YAxis(bandType.getMin(), bandType.getMax(), YAxis.generateScale(bandType.getScale(), bandType.getUnitLabel()));
        requestCache = new RequestCache();
        bandCache = createBandCache();
    }

    private BandCache createBandCache() {
        return fullResolution ? new BandCacheFull() : new BandCacheMinute();
    }

    public boolean isFullResolution() {
        return fullResolution;
    }

    private float[] selectedBounds() {
        TimeAxis axis = DrawController.selectedAxis;
        return bandCache.getBounds(getObservationTime(axis.start()), getObservationTime(axis.end()));
    }

    public void download(Consumer<String> fileReady) {
        String name = bandType.getName().replace(' ', '_').replace('/', '_').replace('\\', '_');
        Path path = Path.of(Directories.DOWNLOADS.getPath(), name + "__" + TimeUtils.formatFilename(System.currentTimeMillis()) + ".json");
        JSONObject data = toJson();
        Task.submitBackground(() -> {
            try (BufferedWriter writer = Files.newBufferedWriter(path)) {
                data.write(writer);
            }
            return path.toString();
        }, fileReady, ex -> Log.error("Failed to write JSON", ex));
    }

    public JSONObject toJson() {
        float[] bounds = selectedBounds();
        double multiplier = 1;
        if (bounds[0] != 0 && Float.isFinite(bounds[0]) && Float.isFinite(bounds[1])) {
            multiplier = bounds[0];
        }

        JSONObject jo = new JSONObject();
        jo.put("multiplier", multiplier);
        jo.put("fullResolution", fullResolution);
        bandCache.serialize(jo, 1 / multiplier);
        bandType.serialize(jo);
        return new JSONObject().put("org.helioviewer.jhv.request.timeline", new JSONArray().put(jo));
    }

    @Override
    public void serialize(JSONObject jo) {
        bandType.serialize(jo);
        jo.put("fullResolution", fullResolution);
        jo.put("color", new JSONObject().put("r", Colors.red(graphColor)).put("g", Colors.green(graphColor)).put("b", Colors.blue(graphColor)));
        jo.put("multicolor", multicolor);
    }

    public static Band deserialize(JSONObject jo) throws Exception {
        JSONObject jobt = jo.optJSONObject("bandType");
        if (jobt == null)
            throw new Exception("Missing bandType: " + jo);
        Band band = new Band(new BandType(jobt), jo.optBoolean("fullResolution", false));

        JSONObject jcolor = jo.optJSONObject("color");
        if (jcolor != null) {
            int r = Math.clamp(jcolor.optInt("r", 0), 0, 255);
            int g = Math.clamp(jcolor.optInt("g", 0), 0, 255);
            int b = Math.clamp(jcolor.optInt("b", 0), 0, 255);
            band.setDataColor(Colors.rgb(r, g, b));
        }
        band.multicolor = band.hasLevelColors() && jo.optBoolean("multicolor", band.bandType.hasLevels());
        return band;
    }

    public void applyStateFrom(Band restored) {
        enabled = restored.enabled;
        graphColor = restored.graphColor;
        multicolor = restored.multicolor;
    }

    @Override
    public void resetAxis() {
        yAxis.reset(bandType.getMin(), bandType.getMax());
        updateGraph(true);
    }

    @Override
    public void zoomToFitAxis() {
        float[] bounds = selectedBounds();
        if (!Float.isFinite(bounds[0]) || !Float.isFinite(bounds[1]))
            return;
        if (bandType.getBarWidthMillis() > 0 && Double.isFinite(yAxis.scale(0))) {
            bounds[0] = Math.min(0, bounds[0]);
            bounds[1] = Math.max(0, bounds[1]);
        }
        if (bounds[0] == bounds[1]) {
            resetAxis();
        } else {
            yAxis.reset(bounds[0], bounds[1]);
            updateGraph(true);
        }
    }

    public BandType getBandType() {
        return bandType;
    }

    @Override
    public void remove() {
        graphWorker.dispose();
        plotArea = null;
        remap = null;
        graphData = EMPTY;
        BandDownloads.stop(this);
        requestCache = new RequestCache();
        bandCache = createBandCache();
    }

    @Override
    public String getName() {
        return bandType.toString();
    }

    @Override
    public int getDataColor() {
        return graphColor;
    }

    public void setDataColor(int c) {
        graphColor = c;
        DrawController.drawRequest();
        notifyStateChanged();
    }

    public boolean isMulticolor() {
        return multicolor;
    }

    public boolean hasLevelColors() {
        return bandType.hasLevels();
    }

    public boolean hasWarningLevels() {
        return bandType.hasWarningLevels();
    }

    public void setMulticolor(boolean _multicolor) {
        multicolor = hasLevelColors() && _multicolor;
        updateGraph(true);
        notifyStateChanged();
    }

    @Override
    public boolean isDownloading() {
        return BandDownloads.isActive(this);
    }

    @Override
    public boolean hasData() {
        return bandCache.hasData();
    }

    @Override
    public boolean isDeletable() {
        return true;
    }

    @Override
    public void draw(ChartGraphics g, Rect graphArea, TimeAxis timeAxis) {
        draw(g, graphArea, true);
    }

    public void draw(ChartGraphics g, Rect graphArea, boolean drawWarnings) {
        if (!enabled)
            return;

        switch (graphData) {
            case BarGraph bars -> {
                for (Bar bar : bars.bars) {
                    g.setColor(bar.levelColor != 0 ? bar.levelColor : graphColor);
                    g.fillRect(bar.x1, bar.y1, bar.x2 - bar.x1, bar.y2 - bar.y1);
                }
            }
            case LineGraph lines -> drawPolylines(g, lines.polylines);
        }

        if (drawWarnings && hasWarningLevels()) {
            YAxis.Mapper mapper = yAxis.mapper(graphArea);
            for (BandType.WarningLevel warning : bandType.getWarningLevels()) {
                double value = yAxis.scale(warning.value());
                if (!Double.isFinite(value))
                    continue;
                int y = mapper.scaledToPixel(value);
                if (y < graphArea.y() || y > graphArea.bottom())
                    continue;
                g.setColor(warning.color() == 0 ? graphColor : warning.color());
                g.drawLine(graphArea.x(), y, graphArea.right(), y);
                g.drawString(warning.label(), graphArea.x(), y - 2);
            }
        }
    }

    private void drawPolylines(ChartGraphics g, List<Polyline> polylines) {
        for (Polyline line : polylines) {
            if (line.xPoints.length == 1) {
                g.setColor(segmentColor(line, 0));
                g.trace(line.xPoints[0], line.yPoints[0], line.xPoints[0], line.yPoints[0]);
                continue;
            }
            for (int i = 1; i < line.xPoints.length; i++) {
                int color = segmentColor(line, i - 1);
                g.setColor(color);
                int x = line.xPoints[i - 1], y = line.yPoints[i - 1];
                if (line.xPoints[i] != x || Colors.alpha(color) != 255) {
                    g.trace(x, y, line.xPoints[i], line.yPoints[i]);
                    continue;
                }

                // A continuous opaque run of one color in a column covers exactly its vertical extent.
                int low = Math.min(y, line.yPoints[i]), high = Math.max(y, line.yPoints[i]);
                while (i + 1 < line.xPoints.length && line.xPoints[i + 1] == x && color == segmentColor(line, i)) {
                    i++;
                    low = Math.min(low, line.yPoints[i]);
                    high = Math.max(high, line.yPoints[i]);
                }
                g.trace(x, low, x, high);
            }
        }
    }

    private int segmentColor(Polyline line, int start) {
        int level = multicolor && line.values != null ? bandType.getLevelColor(line.values[start]) : 0;
        return level == 0 ? graphColor : level;
    }

    private void updateGraph(boolean axesChanged) {
        if (plotArea == null)
            return;

        TimeAxis timeAxis = DrawController.selectedAxis;
        long start = getObservationTime(timeAxis.start());
        long end = getObservationTime(timeAxis.end());

        long barWidthMillis = bandType.getBarWidthMillis();
        List<List<BandCache.DateValue>> rawData = bandCache.getValues(
                Display.pixelScale[0] * plotArea.width(),
                start - barWidthMillis, end + barWidthMillis);
        if (rawData.isEmpty()) {
            graphWorker.invalidate();
            boolean changed = graphData != EMPTY || remap != null;
            graphData = EMPTY;
            remap = null;
            if (changed)
                DrawController.drawRequest();
            return;
        }
        TimeAxis.Mapper xMapper = timeAxis.mapper(plotArea);
        YAxis.Mapper yMapper = yAxis.mapper(plotArea);
        LongUnaryOperator viewpointTime = propagationModel.viewpointTimeMapper();
        boolean useMulticolor = multicolor;
        FutureTask<GraphData> task = new FutureTask<>(() -> barWidthMillis > 0
                ? buildBars(rawData, xMapper, yMapper, viewpointTime, useMulticolor)
                : buildPolylines(rawData, xMapper, yMapper, viewpointTime, useMulticolor));
        // A download can supersede an axis change before the worker publishes its result.
        if (axesChanged || remap != null || graphData == EMPTY)
            remap = task;
        graphWorker.submit(() -> {
            task.run();
            return task.get();
        }, graphCallback);
    }

    private BarGraph buildBars(List<List<BandCache.DateValue>> rawData, TimeAxis.Mapper xMapper,
                               YAxis.Mapper yMapper, LongUnaryOperator viewpointTime,
                               boolean useMulticolor) throws InterruptedException {
        long barWidthMillis = bandType.getBarWidthMillis();
        int bottomEdge = yMapper.y0() + yMapper.height();
        int baselineY = Math.clamp(yMapper.dataToPixel(0), yMapper.y0(), bottomEdge);
        List<Bar> bars = new ArrayList<>();
        for (List<BandCache.DateValue> list : rawData) {
            if (Thread.currentThread().isInterrupted())
                throw new InterruptedException();

            for (BandCache.DateValue dv : list) {
                long time = viewpointTime.applyAsLong(dv.milli);
                int right = xMapper.toPixel(time);
                int mappedLeft = xMapper.toPixel(time - barWidthMillis);
                int left = barLeftPixel(mappedLeft, right);
                double scaled = yMapper.scale().scale(dv.value);
                int valueY = Math.clamp(yMapper.scaledToPixel(scaled), yMapper.y0(), bottomEdge);
                int top = Math.min(valueY, baselineY);
                int bottom = Math.max(valueY, baselineY);
                // Keep the minimum-height bar inside the plot even when zero rounds to an edge.
                if (top == bottom && dv.value != 0 && yMapper.scaledStart() <= scaled && scaled <= yMapper.scaledEnd()) {
                    top = Math.clamp(baselineY - (dv.value > 0 ? 1 : 0), yMapper.y0(), bottomEdge - 1);
                    bottom = top + 1;
                }
                int levelColor = useMulticolor ? bandType.getLevelColor(dv.value) : 0;
                bars.add(new Bar(left, top, right, bottom, levelColor));
            }
        }
        return new BarGraph(bars);
    }

    private static LineGraph buildPolylines(List<List<BandCache.DateValue>> rawData, TimeAxis.Mapper xMapper,
                                            YAxis.Mapper yMapper, LongUnaryOperator viewpointTime,
                                            boolean useMulticolor) throws InterruptedException {
        List<Polyline> polylines = new ArrayList<>();
        for (List<BandCache.DateValue> list : rawData) {
            if (Thread.currentThread().isInterrupted())
                throw new InterruptedException();

            int size = list.size();
            int[] dates = new int[size];
            int[] yPixels = new int[size];
            float[] values = useMulticolor ? new float[size] : null;
            for (int i = 0; i < size; i++) {
                BandCache.DateValue dv = list.get(i);
                long time = viewpointTime.applyAsLong(dv.milli);
                dates[i] = xMapper.toPixel(time);
                // Zoom-to-fit places the minimum exactly on the exclusive bottom edge.
                double scaled = yMapper.scale().scale(dv.value);
                yPixels[i] = scaled == yMapper.scaledStart() ? yMapper.y0() + yMapper.height() - 1 : yMapper.scaledToPixel(scaled);
                // A point or vertical run on the exclusive right edge needs the last visible column.
                if (time == xMapper.end() && (size == 1 || i > 0 && list.get(i - 1).milli == dv.milli)) {
                    dates[i] = xMapper.x0() + xMapper.width() - 1;
                    if (i > 0)
                        dates[i - 1] = dates[i];
                }
                if (values != null)
                    values[i] = dv.value;
            }
            polylines.add(new Polyline(dates, yPixels, values));
        }
        return new LineGraph(polylines);
    }

    public boolean isRemapping() {
        return remap != null;
    }

    private final LatestWorker.Callback<GraphData> graphCallback = new LatestWorker.Callback<>() {
        @Override
        public void onSuccess(GraphData result, boolean fresh) {
            if (!fresh)
                return;
            graphData = result;
            if (remap != null) {
                remap = null;
                DrawController.drawRequest();
            } else {
                DrawController.dataChanged();
            }
        }

        @Override
        public void onFailure(Throwable t, boolean fresh) {
            LatestWorker.Callback.super.onFailure(t, fresh);
            if (fresh && isRemapping()) {
                remap = null;
                graphData = EMPTY;
                DrawController.drawRequest();
            }
        }
    };

    public String getStringValue(long ts) {
        long time = getObservationTime(ts);
        float val = bandCache.getValue(time);
        // The minute cache holds a bar only at the minute it ends.
        if (!fullResolution) {
            for (long ahead = TimeUtils.MINUTE_IN_MILLIS; val == YAxis.BLANK && ahead < bandType.getBarWidthMillis(); ahead += TimeUtils.MINUTE_IN_MILLIS)
                val = bandCache.getValue(time + ahead);
        }
        if (val == YAxis.BLANK) {
            return "--";
        }
        if (bandType.isXRSB())
            return GOESLevel.getStringValue(val);
        return DrawConstants.valueFormatter.format(yAxis.scale(val));
    }

    static int barLeftPixel(int mappedLeft, int right) {
        int width = Math.max(1, right - mappedLeft);
        int gap = width / 40;
        return right - width + gap;
    }

    @Override
    public YAxis getYAxis() {
        return yAxis;
    }

    private void updateData(TimeAxis axis) {
        if (!Timelines.isShown() || !BandDownloads.hasCatalog(this))
            return;

        expireRecentRequests(System.currentTimeMillis());
        List<Interval> intervals = reserveDownloadIntervals(getObservationTime(axis.start()), getObservationTime(axis.end()));
        if (!intervals.isEmpty())
            BandDownloads.start(this, intervals);
    }

    // Data requested since the last refresh may have been incomplete, and forecasts can change.
    // Wait for running downloads, which could otherwise finish late and overwrite newer data.
    void expireRecentRequests(long now) {
        if (now - lastRefresh < REFRESH_INTERVAL || isDownloading())
            return;
        requestCache.removeRequestedInterval(TimeUtils.floorDay(lastRefresh - MAX_DATA_DELAY), Long.MAX_VALUE);
        lastRefresh = now;
    }

    List<Interval> reserveDownloadIntervals(long start, long end) {
        if (start == end)
            return List.of();

        // Round outward to UTC days so small range changes reuse downloaded or in-flight data.
        long day = TimeUtils.DAY_IN_MILLIS;
        long requestStart = Math.floorDiv(start, day) * day;
        long requestEnd = (Math.floorDiv(end - 1, day) + 1) * day;
        List<Interval> intervals = new ArrayList<>();
        for (Interval missing : requestCache.adaptRequestCache(requestStart, requestEnd))
            intervals.addAll(Interval.splitInterval(missing, MAX_REQUEST_DAYS));
        return intervals;
    }

    void requestFailed(Interval interval) {
        requestCache.removeRequestedInterval(interval.start(), interval.end());
        notifyStateChanged();
    }

    void downloadSucceeded(@Nullable BandData data) {
        if (data != null) {
            // Only the period of the reply, as imported data can extend beyond it.
            long start = Long.MAX_VALUE, end = Long.MIN_VALUE;
            for (long date : data.dates()) {
                start = Math.min(start, date);
                end = Math.max(end, date);
            }
            bandCache.clear(yAxis, start, end);
            addToCache(data.values(), data.dates());
        }
        notifyStateChanged();
    }

    void downloadStateChanged() {
        notifyStateChanged();
    }

    @Override
    public void fetchData(TimeAxis timeAxis) {
        updateData(timeAxis);
        updateGraph(true);
    }

    @Override
    public void graphGeometryChanged() {
        graphWorker.invalidate();
        remap = null;
        plotArea = null;
        graphData = EMPTY;
    }

    // Data arriving before the first frame stays in the cache until the axes have been measured.
    public void prepareLayout(Rect area) {
        if (!area.equals(plotArea)) {
            plotArea = area;
            updateGraph(true);
        }
    }

    // A fresh base cannot use pixels from the previous axes. Wait for the computation only,
    // never its UI callback, which cannot run until this frame has finished.
    @Override
    public void prepare(Rect area, TimeAxis axis, boolean hasPointer, int pointerX, int pointerY) {
        if (remap == null)
            return;
        try {
            remap.run();
            graphData = remap.get();
            graphWorker.invalidate();
            remap = null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
    }

    @Override
    public void yaxisChanged() {
        updateGraph(true);
    }

    boolean addToCache(float[] values, long[] dates) {
        boolean hadData = bandCache.hasData();
        bandCache.addToCache(yAxis, values, dates);
        updateGraph(false);
        return !hadData && bandCache.hasData();
    }

    @Override
    public String toString() {
        return bandType.getName();
    }

    public boolean isPropagated() {
        return propagationModel.isPropagated();
    }

    public long getObservationTime(long ts) {
        return propagationModel.getObservationTime(ts);
    }

    public double getPropagationDelay() {
        return propagationModel instanceof PropagationModel.Delay delay ? delay.days() : 0;
    }

    public void setPropagationDelay(double days) {
        if (propagationModel instanceof PropagationModel.Delay delay && delay.days() == days)
            return;
        setPropagationModel(new PropagationModel.Delay(days));
    }

    private void setPropagationModel(PropagationModel _propagationModel) {
        propagationModel = _propagationModel;
        updateData(DrawController.selectedAxis);
        DrawController.layoutChanged();
    }

}
