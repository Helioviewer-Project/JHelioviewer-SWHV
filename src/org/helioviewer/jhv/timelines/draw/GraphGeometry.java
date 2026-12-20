package org.helioviewer.jhv.timelines.draw;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.band.Band;

public final class GraphGeometry {

    private static final int MINIMUM_HEIGHT = 50;
    private static final int MINIMUM_STACKED_LAYER_HEIGHT = 64;
    private static final int STACKED_SEPARATOR = 8;

    private int width;
    private int height;
    private int rowHeight;
    private Rect area = new Rect(0, 0, 0, 0);
    private boolean stacked;
    private int[] rightAxisOffsets;
    private List<LayerLayout> plots = List.of();
    private List<LayerLayout> axes = List.of();
    private List<Band> propagated = List.of();

    // Events span the whole graph. Only layers with a Y axis occupy a stacked row;
    // axisIndex is 0-based into axes() (-1 for layers without a Y axis).
    public record LayerLayout(TimelineLayer layer, @Nullable YAxis yAxis, int axisIndex) {}

    public void setSize(int _width, int _height) {
        width = Math.max(1, _width);
        height = Math.max(1, _height);
    }

    void setStacked(boolean _stacked) {
        stacked = _stacked;
    }

    public void layout(List<? extends TimelineLayer> layers) {
        rightAxisOffsets = null;
        ArrayList<LayerLayout> all = new ArrayList<>();
        ArrayList<LayerLayout> rows = new ArrayList<>();
        ArrayList<Band> delayed = new ArrayList<>();
        for (TimelineLayer layer : layers) {
            if (!layer.isEnabled())
                continue;
            YAxis axis = layer.getYAxis();
            LayerLayout layout = new LayerLayout(layer, axis, axis != null ? rows.size() : -1);
            all.add(layout);
            if (axis != null)
                rows.add(layout);
            if (layer instanceof Band band && band.isPropagated())
                delayed.add(band);
        }
        plots = List.copyOf(all);
        axes = List.copyOf(rows);
        propagated = List.copyOf(delayed);

        int plotWidth = rightEdge() - DrawConstants.GRAPH_LEFT_SPACE;
        int plotHeight = height - margins();
        if (!stacked)
            plotWidth -= Math.max(0, axes.size() - 1) * DrawConstants.RIGHT_AXIS_WIDTH;
        rowHeight = 0;
        if (stacked && !axes.isEmpty()) {
            int gaps = STACKED_SEPARATOR * (axes.size() - 1);
            rowHeight = Math.max(1, (plotHeight - gaps) / axes.size());
            plotHeight = rowHeight * axes.size() + gaps;
        }
        area = new Rect(DrawConstants.GRAPH_LEFT_SPACE, DrawConstants.GRAPH_TOP_SPACE,
                Math.max(1, plotWidth), Math.max(1, plotHeight));
    }

    private int margins() {
        return DrawConstants.GRAPH_TOP_SPACE + DrawConstants.GRAPH_BOTTOM_SPACE
                + DrawConstants.GRAPH_BOTTOM_AXIS_SPACE * (propagated.size() + 1);
    }

    // Reserve room for highlighted titles before projecting the bands. All overlaid
    // layers share the same area, and pointer hit testing uses the same offsets.
    public void measureAxes(ChartGraphics g) {
        if (stacked || axes.size() < 2 || rightAxisOffsets != null)
            return;
        int[] offsets = new int[axes.size() - 1];
        g.setFont(ChartGraphics.TextStyle.BOLD);
        // An arbitrarily long imported unit must not consume the entire plot.
        int limit = Math.max(DrawConstants.RIGHT_AXIS_WIDTH, (rightEdge() - area.x()) / axes.size());
        int rightWidth = 0;
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = rightWidth;
            String title = axes.get(i + 1).yAxis.getLabel();
            rightWidth += Math.clamp(g.stringWidth(title) + 4, DrawConstants.RIGHT_AXIS_WIDTH, limit);
        }
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        rightAxisOffsets = offsets;
        area = new Rect(area.x(), area.y(), Math.max(1, rightEdge() - area.x() - rightWidth), area.height());
    }

    // 0-based index into axes(): 0 is the left axis, 1..n-1 are right axes, n is rightEdge().
    public int axisX(int index) {
        if (index <= 0 || stacked)
            return area.x();
        if (index >= axes.size())
            return rightEdge();
        return area.right() + (rightAxisOffsets == null ? (index - 1) * DrawConstants.RIGHT_AXIS_WIDTH : rightAxisOffsets[index - 1]);
    }

    public boolean isStacked() {
        return stacked;
    }

    public int minimumHeight() {
        if (!stacked || axes.isEmpty())
            return MINIMUM_HEIGHT;

        return margins() + MINIMUM_STACKED_LAYER_HEIGHT * axes.size() + STACKED_SEPARATOR * (axes.size() - 1);
    }

    public List<LayerLayout> plots() {
        return plots;
    }

    public List<LayerLayout> axes() {
        return axes;
    }

    public List<Band> propagatedBands() {
        return propagated;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public Rect area() {
        return area;
    }

    public Rect area(LayerLayout layout) {
        if (!stacked || layout.yAxis == null)
            return area;
        return new Rect(area.x(), area.y() + layout.axisIndex * (rowHeight + STACKED_SEPARATOR), area.width(), rowHeight);
    }

    public int rightEdge() {
        return width - DrawConstants.GRAPH_RIGHT_SPACE;
    }

    public boolean inXAxisOrAbove(int x, int y) {
        return x >= area.x() && x < area.right() && (y < area.y() || y >= area.bottom());
    }

    // A stacked plot targets the row under the pointer. Overlays target a single
    // axis only in its margin, otherwise the gesture applies to all axes.
    @Nullable
    LayerLayout axisTarget(int x, int y) {
        if (y < area.y() || y >= area.bottom() || axes.isEmpty())
            return null;
        if (stacked) {
            if (x >= area.right())
                return null;
            int step = rowHeight + STACKED_SEPARATOR;
            int rel = y - area.y();
            int i = rel / step;
            return i < axes.size() && rel - i * step < rowHeight ? axes.get(i) : null;
        }
        if (x < area.x())
            return axes.getFirst();
        if (x >= area.right()) {
            for (int i = axes.size() - 1; i > 0; i--) {
                if (x >= axisX(i))
                    return axes.get(i);
            }
        }
        return null;
    }

    @Nullable
    public LayerLayout yAxisHit(int x, int y) {
        return stacked && x >= area.x() ? null : axisTarget(x, y);
    }

}
