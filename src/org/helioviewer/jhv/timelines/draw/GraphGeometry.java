package org.helioviewer.jhv.timelines.draw;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.band.Band;

public final class GraphGeometry {

    private static final int MINIMUM_HEIGHT = 50;
    private static final int MINIMUM_STACKED_LAYER_HEIGHT = 64;
    private static final int STACKED_SEPARATOR = 8;

    private final Rectangle size = new Rectangle();
    private Rectangle area = new Rectangle();
    private boolean stacked;
    private int[] rightAxisOffsets;
    private List<LayerLayout> plots = List.of();
    private List<LayerLayout> axes = List.of();
    private List<Band> propagated = List.of();

    // Events span the whole graph. Only layers with a Y axis occupy a stacked row.
    public record LayerLayout(TimelineLayer layer, @Nullable YAxis yAxis, Rectangle area, int axisIndex) {}

    public void setSize(int width, int height) {
        size.setBounds(0, 0, Math.max(1, width), Math.max(1, height));
    }

    void setStacked(boolean _stacked) {
        stacked = _stacked;
    }

    public void layout(List<? extends TimelineLayer> layers) {
        rightAxisOffsets = null;
        area = new Rectangle();
        ArrayList<LayerLayout> visible = new ArrayList<>();
        ArrayList<LayerLayout> rows = new ArrayList<>();
        ArrayList<Band> delayed = new ArrayList<>();
        for (TimelineLayer layer : layers) {
            if (!layer.isEnabled())
                continue;
            YAxis axis = layer.getYAxis();
            Rectangle bounds = stacked && axis != null ? new Rectangle() : area;
            LayerLayout layout = new LayerLayout(layer, axis, bounds, rows.size() - 1);
            visible.add(layout);
            if (axis != null)
                rows.add(layout);
            if (layer instanceof Band band && band.isPropagated())
                delayed.add(band);
        }
        plots = List.copyOf(visible);
        axes = List.copyOf(rows);
        propagated = List.copyOf(delayed);

        int width = rightEdge() - DrawConstants.GRAPH_LEFT_SPACE;
        int height = size.height - margins();
        if (!stacked)
            width -= Math.max(0, axes.size() - 1) * DrawConstants.RIGHT_AXIS_WIDTH;
        area.setBounds(DrawConstants.GRAPH_LEFT_SPACE, DrawConstants.GRAPH_TOP_SPACE,
                Math.max(1, width), Math.max(1, height));
        if (stacked && !axes.isEmpty()) {
            int gaps = STACKED_SEPARATOR * (axes.size() - 1);
            int rowHeight = Math.max(1, (height - gaps) / axes.size());
            area.height = rowHeight * axes.size() + gaps;
            int y = area.y;
            for (LayerLayout row : axes) {
                row.area.setBounds(area.x, y, area.width, rowHeight);
                y += rowHeight + STACKED_SEPARATOR;
            }
        }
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
        int limit = Math.max(DrawConstants.RIGHT_AXIS_WIDTH, (rightEdge() - area.x) / axes.size());
        int width = 0;
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = width;
            String title = axes.get(i + 1).yAxis.getLabel();
            width += Math.clamp(g.stringWidth(title) + 4, DrawConstants.RIGHT_AXIS_WIDTH, limit);
        }
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        rightAxisOffsets = offsets;
        area.width = Math.max(1, rightEdge() - area.x - width);
    }

    public int axisX(int index) {
        if (index < 0 || stacked)
            return area.x;
        if (index >= axes.size() - 1)
            return rightEdge();
        return graphRight() + (rightAxisOffsets == null ? index * DrawConstants.RIGHT_AXIS_WIDTH : rightAxisOffsets[index]);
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

    public Rectangle size() {
        return size;
    }

    public Rectangle area() {
        return area;
    }

    public int graphWidth() {
        return area.width;
    }

    public int rightEdge() {
        return size.width - DrawConstants.GRAPH_RIGHT_SPACE;
    }

    public int graphRight() {
        return area.x + area.width;
    }

    public int graphBottom() {
        return area.y + area.height;
    }

    public boolean inGraph(Point p) {
        return p.x >= area.x && p.x <= graphRight() && p.y > area.y && p.y <= graphBottom();
    }

    public boolean inXAxisOrAboveGraph(Point p) {
        return p.x >= area.x && p.x <= graphRight() && (p.y <= area.y || p.y >= graphBottom());
    }

    // A stacked plot targets the row under the pointer. Overlays target a single
    // axis only in its margin, otherwise the gesture applies to all axes.
    @Nullable
    LayerLayout axisTarget(Point p) {
        if (stacked) {
            if (p.x > graphRight())
                return null;
            for (LayerLayout row : axes) {
                Rectangle r = row.area;
                if (p.y >= r.y && p.y <= r.y + r.height)
                    return row;
            }
            return null;
        }
        if (p.y <= area.y || p.y > graphBottom() || axes.isEmpty())
            return null;
        if (p.x < area.x)
            return axes.getFirst();
        if (p.x > graphRight()) {
            for (int i = axes.size() - 1; i > 0; i--) {
                LayerLayout row = axes.get(i);
                if (p.x >= axisX(row.axisIndex))
                    return row;
            }
        }
        return null;
    }

    @Nullable
    public LayerLayout yAxisHit(Point p) {
        return stacked && p.x >= area.x ? null : axisTarget(p);
    }

}
