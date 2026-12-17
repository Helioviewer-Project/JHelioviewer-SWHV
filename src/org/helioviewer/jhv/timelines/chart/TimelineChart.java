package org.helioviewer.jhv.timelines.chart;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.thread.UiTimer;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.ClickableDrawable;
import org.helioviewer.jhv.timelines.draw.DrawConstants;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.GraphGeometry;
import org.helioviewer.jhv.timelines.draw.TimeAxis;

public final class TimelineChart implements DrawController.Listener {
    public enum Cursor {DEFAULT, OPEN, CLOSED, RESIZE, HAND}

    private static final int UPDATE_MS = 50;
    private enum Update {NONE, DATA, IMMEDIATE}

    private enum DragMode {MOVIELINE, CHART, NODRAG}

    private final ChartGraphics.Theme theme;
    private final Runnable wake;
    private final UiTimer fallback;
    private final TimelineLabelPainter labelPainter = new TimelineLabelPainter();
    private final List<TimelineLayer> layers = TimelineLayers.get();
    private final IntervalStrip strip = new IntervalStrip();
    private Point mousePressedPosition;
    private Point dragTargetPosition;
    private Point mousePosition;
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
    public int width() { return DrawController.getGeometry().size().width; }
    public int height() { return DrawController.getGeometry().size().height; }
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
        boolean widthChanged = geometry.measureAxes(g);
        if (widthChanged) {
            layers.forEach(TimelineLayer::graphGeometryChanged);
            update = Update.IMMEDIATE;
        }
        if ((axis == null || widthChanged) && mousePosition != null && !geometry.isStacked())
            DrawController.setYAxisHighlight(geometry.yAxisHit(mousePosition));
        // Start every band before deciding whether to keep the last complete plot.
        boolean remapping = false;
        for (TimelineLayer layer : layers) {
            if (layer.isEnabled() && layer instanceof Band band) {
                band.prepareLayout();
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
        mapper = geometry.xMapper(axis);
        Point pointer = inGraph(geometry, mousePosition);
        for (TimelineLayer layer : layers) {
            if (layer.isEnabled()) {
                Rectangle area = layer.getYAxis() == null ? geometry.area() : geometry.getLayerArea(layer);
                if (area != null)
                    layer.prepare(area, axis, pointer);
            }
        }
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
        Point pointer = inGraph(geometry, mousePosition);
        if (pointer != null) {
            g.setClip(geometry.area());
            for (TimelineLayer layer : layers) {
                if (layer.isEnabled())
                    layer.drawOverlay(g, geometry.area(), axis, pointer);
            }
            g.setClip(null);
            labelPainter.drawMouseValues(g, geometry, axis, pointer, layers);
        }
    }

    private void drawChart(ChartGraphics g, GraphGeometry geometry, TimeAxis timeAxis) {
        Rectangle graphArea = geometry.area();
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        // Area-filling layers go under the grid, then foreground data.
        for (TimelineLayer layer : layers) {
            if (layer.fillsArea() && layer.isEnabled()) {
                Rectangle area = geometry.getLayerArea(layer);
                if (area != null) {
                    g.setClip(area);
                    layer.draw(g, area, timeAxis);
                }
            }
        }
        g.setClip(null);
        labelPainter.drawStaticLabels(g, geometry, timeAxis);

        boolean stackedMode = geometry.isStacked();
        boolean warningBandDrawn = false;

        for (TimelineLayer layer : layers) {
            if (!layer.isEnabled() || layer.fillsArea())
                continue;

            Rectangle area = graphArea;
            if (layer.getYAxis() != null) {
                area = geometry.getLayerArea(layer);
                if (area == null)
                    continue;
            }

            g.setClip(area);
            if (layer instanceof Band band) {
                boolean drawWarnings = stackedMode || !warningBandDrawn;
                warningBandDrawn |= band.hasWarningLevels();
                band.draw(g, area, drawWarnings);
            } else {
                layer.draw(g, area, timeAxis);
            }
        }

        for (TimelineLayer layer : layers) {
            if (layer.fillsArea() && layer.isEnabled()) {
                Rectangle area = geometry.getLayerArea(layer);
                if (area != null) {
                    g.setClip(area);
                    layer.drawOver(g, area, timeAxis);
                }
            }
        }
    }

    public void click(Point p, Point screen, int count) {
        if (marked)
            return;
        if (count == 2) {
            DrawController.resetAxis(p);
            return;
        }
        ClickableDrawable element = getDrawableUnderMouse();
        if (element != null)
            element.clicked(screen, DrawController.getGeometry().xMapper(DrawController.selectedAxis).toValue(p.x));
        else
            DrawController.setMovieFrame(p);
    }

    public void cancel() {
        marked = false;
        dragMode = DragMode.NODRAG;
        mousePressedPosition = dragTargetPosition = null;
        strip.cancel();
        DrawController.endMarks();
        exit();
    }

    public void exit() {
        boolean changed = highlightChanged(null);
        mousePosition = null;
        if (DrawController.setYAxisHighlight(null) || changed)
            drawRequest();
        else
            requestPresentation();
    }

    public Cursor press(Point p, boolean primary, boolean shift, boolean alt) {
        marked = primary && (shift || alt) && DrawController.markPoint(p, alt);
        if (marked)
            return Cursor.DEFAULT;
        mousePressedPosition = dragTargetPosition = p;
        dragMode = overMovieLine(p) ? DragMode.MOVIELINE : DragMode.CHART;
        return dragMode == DragMode.CHART ? Cursor.CLOSED : Cursor.RESIZE;
    }

    public Cursor release(Point p) {
        drag(p);
        dragMode = DragMode.NODRAG;
        mousePressedPosition = dragTargetPosition = null;
        return move(p);
    }

    public Cursor drag(Point p) {
        if (dragMode == DragMode.NODRAG)
            return Cursor.DEFAULT;
        if (dragMode == DragMode.CHART) {
            DrawController.pan(dragTargetPosition, mousePressedPosition.x - p.x, p.y - mousePressedPosition.y);
        } else {
            DrawController.setMovieFrame(p);
        }
        mousePressedPosition = p;
        mousePosition = p;
        if (highlightChanged(inGraph(DrawController.getGeometry(), p)))
            drawRequest();
        return dragMode == DragMode.CHART ? Cursor.CLOSED : Cursor.RESIZE;
    }

    private boolean overMovieLine(Point p) {
        int x = mapper == null ? -1 : linePosition();
        return x >= 0 && Math.abs(p.x - x) <= 3;
    }

    public Cursor move(Point p) {
        mousePosition = p;
        GraphGeometry geometry = DrawController.getGeometry();
        Point pointer = inGraph(geometry, p);
        boolean eventChanged = highlightChanged(pointer);
        if ((!geometry.isStacked() && DrawController.setYAxisHighlight(geometry.yAxisHit(p))) || eventChanged)
            drawRequest();
        else
            requestPresentation();
        if (overMovieLine(p))
            return Cursor.RESIZE;
        if (getDrawableUnderMouse() != null)
            return Cursor.HAND;
        return pointer == null ? Cursor.DEFAULT : Cursor.OPEN;
    }

    @Nullable
    private ClickableDrawable getDrawableUnderMouse() {
        for (TimelineLayer layer : layers) {
            if (!layer.isEnabled())
                continue;
            ClickableDrawable drawable = layer.getDrawableUnderMouse();
            if (drawable != null)
                return drawable;
        }
        return null;
    }

    // Layers see the pointer only inside the graph, where they draw
    @Nullable
    private static Point inGraph(GraphGeometry geometry, @Nullable Point p) {
        return p != null && geometry.area().contains(p) ? p : null;
    }

    private boolean highlightChanged(@Nullable Point p) {
        boolean changed = false;
        for (TimelineLayer layer : layers) {
            if (layer.isEnabled())
                changed = layer.highlightChanged(p) || changed;
        }
        return changed;
    }
}
