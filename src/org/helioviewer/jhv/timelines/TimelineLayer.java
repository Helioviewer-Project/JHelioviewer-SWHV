package org.helioviewer.jhv.timelines;

import java.awt.Rectangle;

import javax.annotation.Nullable;

import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.ClickableDrawable;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.YAxis;

import org.json.JSONObject;

public abstract class TimelineLayer {

    protected boolean enabled = true;

    protected final void notifyStateChanged() {
        TimelineLayers.updateRow(this);
    }

    public void remove() {}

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

    public int getDataColor() { return 0; }

    public boolean isDownloading() { return false; }

    public abstract boolean hasData();

    public boolean isDeletable() { return false; }

    public void prepare(Rectangle area, TimeAxis axis, boolean hasPointer, int pointerX, int pointerY) {}

    public abstract void draw(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis);

    public void drawOverlay(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis, int pointerX, int pointerY) {}

    // Drawn first, under the grid, filling its plot area.
    public boolean fillsArea() {
        return false;
    }

    // Drawn last, over the grid and the other layers, for an area-filling layer.
    public void drawOver(ChartGraphics g, Rectangle graphArea, TimeAxis timeAxis) {}

    // A Shift or Alt click in the layer area, Alt to delete; true when taken.
    public boolean markPoint(int x, int y, Rectangle area, TimeAxis.Mapper xMapper, boolean delete) {
        return false;
    }

    // Shift released or the window left: the line being marked ends.
    public void endMarks() {}

    @Nullable
    public YAxis getYAxis() {
        return null;
    }

    public void fetchData(TimeAxis selectedAxis) {}

    public void graphGeometryChanged() {}

    public void yaxisChanged() {}

    public void zoomToFitAxis() { resetAxis(); }

    public void resetAxis() {}

    public boolean highlightChanged(int x, int y) {
        return false;
    }

    public boolean clearHighlight() {
        return false;
    }

    @Nullable
    public ClickableDrawable getDrawableUnderMouse() {
        return null;
    }

    public abstract void serialize(JSONObject jo);

}
