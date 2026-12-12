package org.helioviewer.jhv.timelines;

import java.awt.Color;
import java.awt.Point;
import java.awt.Rectangle;

import javax.annotation.Nullable;

import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.ClickableDrawable;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.YAxis;

import org.json.JSONObject;

public abstract class TimelineLayer {

    protected boolean enabled = true;
    private Runnable onStateChanged = () -> {};

    void setOnStateChanged(Runnable callback) {
        onStateChanged = callback;
    }

    protected final void notifyStateChanged() {
        onStateChanged.run();
    }

    public abstract void remove();

    public void setEnabled(boolean _enabled) {
        enabled = _enabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public abstract String getName();

    public boolean isListedInTimelines() {
        return true;
    }

    @Nullable
    public abstract Color getDataColor();

    public abstract boolean isDownloading();

    public abstract boolean hasData();

    public abstract boolean isDeletable();

    public void prepare(Rectangle area, TimeAxis axis, @Nullable Point pointer) {}

    public abstract void draw(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis);

    public void drawOverlay(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis, Point pointer) {}

    // Drawn first, under the grid, filling its plot area.
    public boolean fillsArea() {
        return false;
    }

    // Drawn last, over the grid and the other layers, for an area-filling layer.
    public void drawOver(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis) {}

    // A Shift or Alt click in the layer area, Alt to delete; true when taken.
    public boolean markPoint(Point p, Rectangle area, TimeAxis.Mapper xMapper, boolean delete) {
        return false;
    }

    // Shift released or the window left: the line being marked ends.
    public void endMarks() {}

    @Nullable
    public YAxis getYAxis() {
        return null;
    }

    public abstract void fetchData(TimeAxis selectedAxis);

    public void graphGeometryChanged() {}

    public void yaxisChanged() {}

    public void zoomToFitAxis() {}

    public void resetAxis() {}

    public boolean highlightChanged(@Nullable Point p) {
        return false;
    }

    @Nullable
    public String getStringValue(long ts) {
        return null;
    }

    @Nullable
    public ClickableDrawable getDrawableUnderMouse() {
        return null;
    }

    public abstract void serialize(JSONObject jo);

    public boolean isPropagated() {
        return false;
    }

    public long getObservationTime(long ts) {
        return ts;
    }

}
