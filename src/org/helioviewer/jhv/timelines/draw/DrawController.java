package org.helioviewer.jhv.timelines.draw;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;

import javax.annotation.Nullable;

import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.thread.UiTimer;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.Timelines;

import org.json.JSONObject;

public final class DrawController {

    public interface Listener {
        default void drawRequest() {}

        default void drawMovieLineRequest() {}

        default void layoutChanged() {}

        // Lock, stacking or Movie interval changed.
        default void optionsChanged() {}
    }

    public static final TimeAxis selectedAxis = new TimeAxis(0, 0);
    public static final TimeAxis availableAxis = new TimeAxis(0, 0);

    private static final ArrayList<Listener> listeners = new ArrayList<>();

    private static final GraphGeometry geometry = new GraphGeometry();
    private static long currentTime;

    private static boolean locked;
    private static boolean followMovie = true; // Movie interval is the startup zoom
    private static final UiTimer layersUpdater = new UiTimer(1000 / 2, DrawController::syncLockedLayers);

    static {
        layersUpdater.setRepeats(false);
    }

    private static void syncLockedLayers() {
        layersUpdater.stop();
        long start = TimeUtils.ceilSec(selectedAxis.start());
        long end = TimeUtils.floorSec(selectedAxis.end());
        ImageLayers.syncLayersSpan(start, end);
    }

    static {
        long t = System.currentTimeMillis();
        setInterval(t - 2 * TimeUtils.DAY_IN_MILLIS, t);
    }

    public static void saveState(JSONObject jo) {
        JSONObject js = new JSONObject();
        js.put("startTime", TimeUtils.format(selectedAxis.start()));
        js.put("endTime", TimeUtils.format(selectedAxis.end()));
        jo.put("selectedAxis", js);
        jo.put("locked", locked);
        jo.put("stacked", geometry.isStacked());
    }

    public static void loadState(JSONObject jo) {
        JSONObject js = jo.optJSONObject("selectedAxis");
        if (js != null) {
            long t = System.currentTimeMillis();
            long start = TimeUtils.optParse(js.optString("startTime"), t - 2 * TimeUtils.DAY_IN_MILLIS);
            long end = TimeUtils.optParse(js.optString("endTime"), t);
            setSelectedInterval(start, end);
        }
        setLocked(jo.optBoolean("locked", false));
        setStacked(jo.optBoolean("stacked", false));
    }

    public static void addDrawListener(Listener listener) {
        if (!listeners.contains(listener))
            listeners.add(listener);
    }

    public static void removeDrawListener(Listener listener) {
        listeners.remove(listener);
    }

    // An explicit interval ends the Movie interval zoom.
    public static void setSelectedInterval(long start, long end) {
        setFollowMovie(false);
        setInterval(start, end);
    }

    private static void setInterval(long start, long end) {
        if (start != selectedAxis.start() || end != selectedAxis.end()) {
            selectedAxis.set(start, end);
            timeRangeChanged();
        }
    }

    // The Movie interval zoom: the selected interval follows the movie range, except while locked, when it leads.
    public static void setFollowMovie(boolean follow) {
        if (follow)
            showMovie(Player.getStartTime(), Player.getEndTime());
        if (followMovie != follow) {
            followMovie = follow;
            listeners.forEach(Listener::optionsChanged);
        }
    }

    public static boolean isFollowMovie() {
        return followMovie;
    }

    public static void movieRangeChanged(long start, long end) {
        if (followMovie && !locked)
            showMovie(start, end);
    }

    // TimeAxis would replace a shorter span, as of a single image, with the last minute before now.
    private static void showMovie(long start, long end) {
        if (end - start >= TimeUtils.MINUTE_IN_MILLIS)
            setInterval(start, end);
    }

    public static void moveX(double pixelDistance) {
        if (pixelDistance == 0)
            return;

        setFollowMovie(false);
        selectedAxis.move(geometry.graphWidth(), pixelDistance);
        timeRangeChanged();
    }

    public static void moveSelectedInterval(long distance) {
        if (distance == 0)
            return;

        setFollowMovie(false);
        selectedAxis.move(distance);
        timeRangeChanged();
    }

    private static void zoomX(int x, double factor) {
        if (factor == 0)
            return;

        setFollowMovie(false);
        Rectangle graphArea = geometry.area();
        selectedAxis.zoom(graphArea.x, graphArea.width, x, factor);
        timeRangeChanged();
    }

    public static void resetAxis(Point p) {
        if (geometry.isStacked()) {
            GraphGeometry.LayerLayout layout = geometry.getLayerLayout(p);
            if (layout != null)
                layout.layer().resetAxis();
            drawRequest();
            return;
        }

        GraphGeometry.YAxisHit hit = geometry.yAxisHit(p);
        if (hit.outsideAxes()) {
            for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts())
                layout.layer().zoomToFitAxis();
        } else {
            for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts()) {
                if (hit.targets(layout.axisIndex()))
                    layout.layer().resetAxis();
            }
        }
        drawRequest();
    }

    public static void moveY(Point p, double distanceY) {
        if (distanceY == 0)
            return;

        if (geometry.isStacked()) {
            GraphGeometry.LayerLayout layout = geometry.getLayerLayout(p);
            if (layout != null)
                moveYAxis(layout, distanceY, layout.area().height);
        } else {
            GraphGeometry.YAxisHit hit = geometry.yAxisHit(p);
            for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts()) {
                if (hit.outsideAxes() || hit.targets(layout.axisIndex()))
                    moveYAxis(layout, distanceY, geometry.graphHeight());
            }
        }
        drawRequest();
    }

    private static void zoomY(Point p, double scrollDistance) {
        if (scrollDistance == 0)
            return;

        if (geometry.isStacked()) {
            GraphGeometry.LayerLayout layout = geometry.getLayerLayout(p);
            if (layout != null) {
                Rectangle stripArea = layout.area();
                layout.yAxis().zoomSelectedRange(scrollDistance,
                        stripArea.y + stripArea.height - p.y, stripArea.height);
                layout.layer().yaxisChanged();
            }
        } else {
            GraphGeometry.YAxisHit hit = geometry.yAxisHit(p);
            for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts()) {
                if (hit.outsideAxes() || hit.targets(layout.axisIndex()))
                    zoomYAxis(layout, p, scrollDistance);
            }
        }
        drawRequest();
    }

    private static void moveYAxis(GraphGeometry.LayerLayout layout, double distanceY, int graphHeight) {
        layout.yAxis().shiftDownPixels(distanceY, graphHeight);
        layout.layer().yaxisChanged();
    }

    private static void zoomYAxis(GraphGeometry.LayerLayout layout, Point p, double scrollDistance) {
        layout.yAxis().zoomSelectedRange(scrollDistance, geometry.axisZoomY(p), geometry.graphHeight());
        layout.layer().yaxisChanged();
    }

    public static void zoomXY(Point p, double scrollDistance, boolean shift, boolean alt, boolean ctrl) {
        boolean inGraphArea = geometry.inGraph(p);
        boolean inXAxisOrAboveGraph = geometry.inXAxisOrAboveGraph(p);

        if (inGraphArea || inXAxisOrAboveGraph) {
            double zoomTimeFactor = 10;
            if ((!alt && !shift) || inXAxisOrAboveGraph) {
                zoomX(p.x, zoomTimeFactor * scrollDistance);
            } else if (shift) {
                moveX(zoomTimeFactor * scrollDistance);
            }
        }
        boolean onYAxis = !geometry.yAxisHit(p).outsideAxes();
        if ((inGraphArea && alt) || (inGraphArea && ctrl) || onYAxis) {
            zoomY(p, scrollDistance);
        }
    }

    public static void restartLockedSync() {
        if (locked && Timelines.isShown())
            layersUpdater.restart();
    }

    public static void stopLockedSync() {
        layersUpdater.stop();
    }

    private static void timeRangeChanged() {
        restartLockedSync();

        long diff = selectedAxis.end() - selectedAxis.start();
        long availableStart = selectedAxis.start() - diff;
        long availableEnd = selectedAxis.end() + diff;
        availableAxis.set(TimeUtils.floorDay(availableStart), TimeUtils.floorDay(availableEnd) + TimeUtils.DAY_IN_MILLIS);

        TimelineLayers.fetchData(selectedAxis);
        drawRequest();
    }

    public static void setGraphSize(int width, int height) {
        geometry.setSize(width, height);
        layoutChanged();
    }

    public static GraphGeometry getGeometry() {
        return geometry;
    }

    public static boolean isLocked() {
        return locked;
    }

    public static void setLocked(boolean _locked) {
        if (locked == _locked)
            return;
        locked = _locked;
        if (locked) // force sync
            timeRangeChanged();
        listeners.forEach(Listener::optionsChanged);
    }

    public static void setStacked(boolean _stacked) {
        if (geometry.isStacked() == _stacked)
            return;
        geometry.setStacked(_stacked);
        layoutChanged();
        listeners.forEach(Listener::optionsChanged);
    }

    public static void timeChanged(long milli) {
        currentTime = milli;
        drawMovieLine = true;
    }

    // A scene frame can present the new line before the next timer tick.
    public static void movieLinePresented() {
        drawMovieLine = false;
    }

    public static int getMovieLinePosition(TimeAxis.Mapper mapper) {
        int movieLinePosition = mapper.toPixel(currentTime);
        if (movieLinePosition < mapper.x0() || movieLinePosition > mapper.x0() + mapper.width()) {
            return -1;
        }
        return movieLinePosition;
    }

    public static boolean markPoint(Point point, boolean delete) {
        TimeAxis.Mapper xMapper = geometry.xMapper(selectedAxis);
        for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts()) {
            if (layout.area().contains(point) && layout.layer().markPoint(point, layout.area(), xMapper, delete))
                return true;
        }
        return false;
    }

    public static void endMarks() {
        TimelineLayers.get().forEach(TimelineLayer::endMarks);
    }

    public static void setMovieFrame(Point point) {
        if (!geometry.inGraph(point))
            return;
        Player.setTime(new JHVTime(geometry.xMapper(selectedAxis).toValue(point.x)));
    }

    public static boolean setYAxisHighlight(@Nullable GraphGeometry.YAxisHit hit) {
        boolean changed = false;
        for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts()) {
            boolean highlighted = hit != null && hit.targets(layout.axisIndex());
            YAxis yAxis = layout.yAxis();
            changed = changed || yAxis.isHighlighted() != highlighted;
            yAxis.setHighlighted(highlighted);
        }
        return changed;
    }

    public static void layoutChanged() {
        geometry.layout(TimelineLayers.get());
        listeners.forEach(Listener::layoutChanged);
        TimelineLayers.get().forEach(TimelineLayer::graphGeometryChanged);
        drawRequest();
    }

    public static void drawRequest() {
        toDraw = true;
    }

    private static boolean toDraw;
    private static boolean drawMovieLine;
    // Coalesces draw requests while the graph pane is showing.
    private static final UiTimer drawTimer = new UiTimer(50, DrawController::flushDrawRequests);

    public static void flushGraphRequests() {
        if (toDraw) {
            toDraw = false;
            listeners.forEach(Listener::drawRequest);
        }
    }

    private static void flushDrawRequests() {
        flushGraphRequests();
        if (drawMovieLine) {
            drawMovieLine = false;
            listeners.forEach(Listener::drawMovieLineRequest);
        }
    }

    public static void start() {
        drawTimer.start();
    }

    public static void stop() {
        drawTimer.stop();
    }

    private DrawController() {}

}
