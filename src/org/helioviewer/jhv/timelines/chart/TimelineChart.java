package org.helioviewer.jhv.timelines.chart;

import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.thread.UiTimer;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.ClickableDrawable;
import org.helioviewer.jhv.timelines.draw.DrawConstants;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.GraphGeometry;
import org.helioviewer.jhv.timelines.draw.Rect;
import org.helioviewer.jhv.timelines.draw.TimeAxis;

public final class TimelineChart implements DrawController.Listener {
    public enum Cursor {DEFAULT, OPEN, CLOSED, RESIZE, HAND}

    private static final int UPDATE_MS = 50;
    private enum Update {NONE, DATA, IMMEDIATE}

    private enum DragMode {MOVIELINE, CHART, NODRAG}

    private final ChartGraphics.Theme theme;
    private final Runnable wake;
    private final UiTimer fallback;
    private final IntervalStrip strip = new IntervalStrip();
    private int mousePressedX, mousePressedY;
    private int dragTargetX, dragTargetY;
    private boolean hasMouse;
    private int mouseX, mouseY;
    private boolean marked;
    private DragMode dragMode = DragMode.NODRAG;
    private boolean active;
    private long revision;
    private Update update = Update.IMMEDIATE;
    private long lastBuild;
    private TimeAxis axis;
    private TimeAxis.Mapper mapper;
    private int pixelWidth, pixelHeight;
    private int visibleHeight, scroll;

    public TimelineChart(ChartGraphics.Theme _theme, Runnable _wake) {
        theme = _theme;
        wake = _wake;
        fallback = new UiTimer(UPDATE_MS, wake);
        fallback.setRepeats(false);
    }

    public ChartGraphics.Theme theme() { return theme; }
    public IntervalStrip strip() { return strip; }
    public int width() { return DrawController.getGeometry().width(); }
    public int height() { return DrawController.getGeometry().height(); }
    public int pixelWidth() { return pixelWidth; }
    public int pixelHeight() { return pixelHeight; }
    public int visibleHeight() { return visibleHeight; }
    public int scroll() { return scroll; }

    public void setViewport(int h, int offset) {
        visibleHeight = h;
        scroll = offset;
    }

    // The host rounds shared boundaries once, including at fractional display scales.
    public void resize(int w, int h, int deviceWidth, int deviceHeight) {
        if (width() == w && height() == h && pixelWidth == deviceWidth && pixelHeight == deviceHeight)
            return;
        axis = null;
        pixelWidth = deviceWidth;
        pixelHeight = deviceHeight;
        setViewport(deviceHeight, 0);
        strip.setWidth(w - DrawConstants.GRAPH_LEFT_SPACE);
        DrawController.setGraphSize(w, h);
        update = Update.IMMEDIATE;
    }

    public void setActive(boolean value) {
        if (active == value)
            return;
        active = value;
        if (active) {
            DrawController.addDrawListener(this);
            ExportMovie.setTimeline(this);
            drawRequest();
        } else {
            ExportMovie.setTimeline(null);
            fallback.stop();
            DrawController.removeDrawListener(this);
            cancel();
        }
    }

    @Override
    public void dataChanged() {
        if (update == Update.NONE)
            update = Update.DATA;
        fallback.start();
    }

    @Override
    public void movieLineChanged() {
        fallback.start();
    }

    @Override
    public void drawRequest() {
        update = Update.IMMEDIATE;
        requestPresentation();
    }

    public void requestPresentation() {
        if (active)
            wake.run();
    }

    // A scene frame always presents the latest line. During a burst of data,
    // reuse the base until the next update is due. Keep the wake if playback stops.
    public long prepareForDisplay(ChartGraphics g, long cachedRevision) {
        if (update == Update.DATA && System.nanoTime() - lastBuild < TimeUnit.MILLISECONDS.toNanos(UPDATE_MS)) {
            fallback.restart();
            return revision;
        }
        fallback.stop();
        if (update == Update.NONE)
            return revision;
        if (prepareBands(g) && axis != null && cachedRevision == revision)
            return revision;
        return prepareBase();
    }

    // Recording consumes the worker results before their UI callbacks can wake the display.
    public long prepare(ChartGraphics g) {
        if (prepareBands(g))
            drawRequest();
        return update == Update.NONE ? revision : prepareBase();
    }

    private boolean prepareBands(ChartGraphics g) {
        GraphGeometry geometry = DrawController.getGeometry();
        geometry.measureAxes(g);
        // Start every band before deciding whether to keep the last complete plot.
        boolean remapping = false;
        for (GraphGeometry.LayerLayout plot : geometry.axes()) {
            if (plot.layer() instanceof Band band) {
                band.prepareLayout(geometry.area(plot));
                remapping |= band.isRemapping();
            }
        }
        return remapping;
    }

    private long prepareBase() {
        lastBuild = System.nanoTime();
        GraphGeometry geometry = DrawController.getGeometry();
        TimeAxis selected = DrawController.selectedAxis;
        axis = new TimeAxis(selected.start(), selected.end());
        mapper = axis.mapper(geometry.area());
        boolean inGraph = inGraph(geometry);
        for (GraphGeometry.LayerLayout plot : geometry.plots())
            plot.layer().prepare(geometry.area(plot), axis, inGraph, mouseX, mouseY);
        // Event highlights changed during preparation are already part of this frame.
        update = Update.NONE;
        return ++revision;
    }

    public int linePosition() {
        return DrawController.getMovieLinePosition(mapper);
    }

    public void drawBase(ChartGraphics g) {
        g.setColor(theme.background());
        g.fillRect(0, 0, width(), height());
        drawChart(g, DrawController.getGeometry(), axis);
    }

    public void drawOverlay(ChartGraphics g) {
        int position = linePosition();
        if (position >= 0) {
            g.setColor(theme.movieLine());
            g.drawLine(position, 0, position, height());
        }
        GraphGeometry geometry = DrawController.getGeometry();
        if (inGraph(geometry)) {
            g.setClip(geometry.area());
            for (GraphGeometry.LayerLayout plot : geometry.plots())
                plot.layer().drawOverlay(g, geometry.area(), axis, mouseX, mouseY);
            g.setClip(null);
            TimelineLabelPainter.drawMouseValues(g, geometry, mapper, mouseX, mouseY);
        }
    }

    private void drawChart(ChartGraphics g, GraphGeometry geometry, TimeAxis timeAxis) {
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        // Draw images under the grid and their annotations above the traces.
        for (GraphGeometry.LayerLayout plot : geometry.plots()) {
            if (plot.layer().fillsArea()) {
                Rect area = geometry.area(plot);
                g.setClip(area);
                plot.layer().draw(g, area, timeAxis);
            }
        }
        g.setClip(null);
        TimelineLabelPainter.drawStaticLabels(g, geometry, timeAxis, highlightedAxis(geometry, hasMouse, mouseX, mouseY));

        boolean warnings = true;
        for (GraphGeometry.LayerLayout plot : geometry.plots()) {
            TimelineLayer layer = plot.layer();
            if (layer.fillsArea())
                continue;
            Rect area = geometry.area(plot);
            g.setClip(area);
            if (layer instanceof Band band) {
                band.draw(g, area, warnings);
                if (!geometry.isStacked() && band.hasWarningLevels())
                    warnings = false;
            } else {
                layer.draw(g, area, timeAxis);
            }
        }
        for (GraphGeometry.LayerLayout plot : geometry.plots()) {
            if (plot.layer().fillsArea()) {
                Rect area = geometry.area(plot);
                g.setClip(area);
                plot.layer().drawOver(g, area, timeAxis);
            }
        }
    }

    public void click(int x, int y, int screenX, int screenY, int count) {
        if (marked)
            return;
        if (count == 2) {
            DrawController.resetAxis(x, y);
            return;
        }
        ClickableDrawable element = getDrawableUnderMouse();
        if (element != null)
            element.clicked(screenX, screenY, DrawController.selectedAxis.mapper(DrawController.getGeometry().area()).toValue(x));
        else if (DrawController.getGeometry().area().contains(x, y))
            DrawController.setMovieFrame(x);
    }

    public void cancel() {
        marked = false;
        dragMode = DragMode.NODRAG;
        strip.cancel();
        DrawController.endMarks();
        exit();
    }

    public void exit() {
        if (updatePointer(false, 0, 0))
            drawRequest();
        else
            requestPresentation();
    }

    public Cursor press(int x, int y, boolean primary, boolean shift, boolean alt) {
        marked = primary && (shift || alt) && DrawController.markPoint(x, y, alt);
        if (marked)
            return Cursor.DEFAULT;
        mousePressedX = dragTargetX = x;
        mousePressedY = dragTargetY = y;
        dragMode = overMovieLine(x) ? DragMode.MOVIELINE : DragMode.CHART;
        return dragMode == DragMode.CHART ? Cursor.CLOSED : Cursor.RESIZE;
    }

    public Cursor release(int x, int y) {
        drag(x, y);
        dragMode = DragMode.NODRAG;
        return move(x, y);
    }

    public Cursor drag(int x, int y) {
        if (dragMode == DragMode.NODRAG)
            return Cursor.DEFAULT;
        if (dragMode == DragMode.CHART) {
            DrawController.pan(dragTargetX, dragTargetY, mousePressedX - x, y - mousePressedY);
        } else if (x != mousePressedX) {
            DrawController.setMovieFrame(x);
        }
        mousePressedX = x;
        mousePressedY = y;
        if (updatePointer(true, x, y))
            drawRequest();
        return dragMode == DragMode.CHART ? Cursor.CLOSED : Cursor.RESIZE;
    }

    private boolean overMovieLine(int x) {
        int line = mapper == null ? -1 : linePosition();
        return line >= 0 && Math.abs(x - line) <= 3;
    }

    public Cursor move(int x, int y) {
        if (updatePointer(true, x, y))
            drawRequest();
        else
            requestPresentation();
        if (overMovieLine(x))
            return Cursor.RESIZE;
        if (getDrawableUnderMouse() != null)
            return Cursor.HAND;
        return DrawController.getGeometry().area().contains(x, y) ? Cursor.OPEN : Cursor.DEFAULT;
    }

    @Nullable
    private ClickableDrawable getDrawableUnderMouse() {
        for (GraphGeometry.LayerLayout plot : DrawController.getGeometry().plots()) {
            ClickableDrawable drawable = plot.layer().getDrawableUnderMouse();
            if (drawable != null)
                return drawable;
        }
        return null;
    }

    // Layers see the pointer only inside the graph, where they draw
    private boolean inGraph(GraphGeometry geometry) {
        return hasMouse && geometry.area().contains(mouseX, mouseY);
    }

    @Nullable
    private static GraphGeometry.LayerLayout highlightedAxis(GraphGeometry geometry, boolean hasPointer, int x, int y) {
        return !hasPointer || geometry.isStacked() ? null : geometry.yAxisHit(x, y);
    }

    private boolean updatePointer(boolean present, int x, int y) {
        GraphGeometry geometry = DrawController.getGeometry();
        boolean changed = highlightedAxis(geometry, hasMouse, mouseX, mouseY) != highlightedAxis(geometry, present, x, y);
        hasMouse = present;
        mouseX = x;
        mouseY = y;
        boolean inGraph = inGraph(geometry);
        for (GraphGeometry.LayerLayout plot : geometry.plots())
            changed |= inGraph ? plot.layer().highlightChanged(x, y) : plot.layer().clearHighlight();
        return changed;
    }
}
