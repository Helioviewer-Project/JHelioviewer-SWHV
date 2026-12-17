package org.helioviewer.jhv.timelines.draw;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.timelines.TimelineLayer;

public final class GraphGeometry {

    private static final int MINIMUM_HEIGHT = 50;
    private static final int MINIMUM_STACKED_LAYER_HEIGHT = 64;
    private static final int STACKED_SEPARATOR = 8;

    private final Rectangle size = new Rectangle();
    private Rectangle area = new Rectangle();
    private boolean stacked;
    private int[] rightAxisOffsets;
    private final ArrayList<LayerLayout> layerLayouts = new ArrayList<>();
    private final ArrayList<TimelineLayer> propagatedLayers = new ArrayList<>();
    private final List<LayerLayout> exposedLayerLayouts = Collections.unmodifiableList(layerLayouts);
    private final List<TimelineLayer> exposedPropagatedLayers = Collections.unmodifiableList(propagatedLayers);

    public record LayerLayout(TimelineLayer layer, YAxis yAxis, Rectangle area, int axisIndex) {}

    private record AxisLayer(TimelineLayer layer, YAxis yAxis) {}

    public void setSize(int width, int height) {
        size.setBounds(0, 0, Math.max(1, width), Math.max(1, height));
    }

    void setStacked(boolean _stacked) {
        stacked = _stacked;
    }

    public void layout(List<TimelineLayer> layers) {
        rightAxisOffsets = null;
        layerLayouts.clear();
        propagatedLayers.clear();

        ArrayList<AxisLayer> axisLayers = new ArrayList<>();
        for (TimelineLayer layer : layers) {
            if (layer.isEnabled() && layer.isPropagated())
                propagatedLayers.add(layer);
            if (layer.isEnabled()) {
                YAxis yAxis = layer.getYAxis();
                if (yAxis != null)
                    axisLayers.add(new AxisLayer(layer, yAxis));
            }
        }
        int yAxisCount = axisLayers.size();

        int height = size.height - (DrawConstants.GRAPH_TOP_SPACE + DrawConstants.GRAPH_BOTTOM_SPACE
                + DrawConstants.GRAPH_BOTTOM_AXIS_SPACE * (propagatedLayers.size() + 1));

        if (stacked && yAxisCount > 0) {
            int totalSeparatorHeight = STACKED_SEPARATOR * (yAxisCount - 1);
            int availableForStrips = Math.max(yAxisCount, height - totalSeparatorHeight);
            int stripHeight = Math.max(1, availableForStrips / yAxisCount);

            int totalHeight = stripHeight * yAxisCount + totalSeparatorHeight;
            int width = size.width - (DrawConstants.GRAPH_LEFT_SPACE + DrawConstants.GRAPH_RIGHT_SPACE);
            area = new Rectangle(DrawConstants.GRAPH_LEFT_SPACE, DrawConstants.GRAPH_TOP_SPACE,
                    Math.max(1, width), Math.max(1, totalHeight));

            int y = DrawConstants.GRAPH_TOP_SPACE;
            int axisIndex = -1;
            for (AxisLayer axisLayer : axisLayers) {
                Rectangle layerArea = new Rectangle(area.x, y, area.width, stripHeight);
                layerLayouts.add(new LayerLayout(axisLayer.layer, axisLayer.yAxis, layerArea, axisIndex));
                y += stripHeight + STACKED_SEPARATOR;
                axisIndex++;
            }
        } else {
            int rightAxisCount = Math.max(0, yAxisCount - 1);
            int width = size.width - (DrawConstants.GRAPH_LEFT_SPACE + DrawConstants.GRAPH_RIGHT_SPACE + rightAxisCount * DrawConstants.RIGHT_AXIS_WIDTH);
            area = new Rectangle(DrawConstants.GRAPH_LEFT_SPACE, DrawConstants.GRAPH_TOP_SPACE, Math.max(1, width), Math.max(1, height));

            int axisIndex = -1;
            for (AxisLayer axisLayer : axisLayers) {
                layerLayouts.add(new LayerLayout(axisLayer.layer, axisLayer.yAxis, area, axisIndex));
                axisIndex++;
            }
        }
    }

    // Reserve room for highlighted titles before projecting the bands. All overlaid
    // layers share the same area, and pointer hit testing uses the same offsets.
    public boolean measureAxes(ChartGraphics g) {
        if (stacked || layerLayouts.size() < 2 || rightAxisOffsets != null)
            return false;
        int[] offsets = new int[layerLayouts.size() - 1];
        g.setFont(ChartGraphics.TextStyle.BOLD);
        // An arbitrarily long imported unit must not consume the entire plot.
        int limit = Math.max(DrawConstants.RIGHT_AXIS_WIDTH, (rightEdge() - area.x) / layerLayouts.size());
        int width = 0;
        for (int i = 0; i < offsets.length; i++) {
            offsets[i] = width;
            String title = layerLayouts.get(i + 1).yAxis.getLabel();
            width += Math.clamp(g.stringWidth(title) + 4, DrawConstants.RIGHT_AXIS_WIDTH, limit);
        }
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        rightAxisOffsets = offsets;
        int available = Math.max(1, rightEdge() - area.x - width);
        if (area.width == available)
            return false;
        area.width = available;
        return true;
    }

    public int axisX(int index) {
        if (index < 0 || stacked)
            return area.x;
        if (index >= layerLayouts.size() - 1)
            return rightEdge();
        return graphRight() + (rightAxisOffsets == null ? index * DrawConstants.RIGHT_AXIS_WIDTH : rightAxisOffsets[index]);
    }

    public boolean isStacked() {
        return stacked;
    }

    public int minimumHeight() {
        if (!stacked || layerLayouts.isEmpty())
            return MINIMUM_HEIGHT;

        return DrawConstants.GRAPH_TOP_SPACE + DrawConstants.GRAPH_BOTTOM_SPACE
                + DrawConstants.GRAPH_BOTTOM_AXIS_SPACE * (propagatedLayers.size() + 1)
                + MINIMUM_STACKED_LAYER_HEIGHT * layerLayouts.size()
                + STACKED_SEPARATOR * (layerLayouts.size() - 1);
    }

    public List<LayerLayout> getLayerLayouts() {
        return exposedLayerLayouts;
    }

    public List<TimelineLayer> getPropagatedLayers() {
        return exposedPropagatedLayers;
    }

    @Nullable
    public Rectangle getLayerArea(TimelineLayer layer) {
        for (LayerLayout layout : layerLayouts) {
            if (layout.layer == layer)
                return layout.area;
        }
        return null;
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

    public int graphHeight() {
        return area.height;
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

    public TimeAxis.Mapper xMapper(TimeAxis axis) {
        return axis.mapper(area.x, area.width);
    }

    public YAxis.Mapper yMapper(YAxis axis) {
        return axis.mapper(area.y, area.height);
    }

    public YAxis.Mapper yMapper(YAxis axis, Rectangle subArea) {
        return axis.mapper(subArea.y, subArea.height);
    }

    @Nullable
    public LayerLayout getLayerLayout(Point p) {
        if (!stacked)
            return null;
        for (LayerLayout layout : layerLayouts) {
            Rectangle r = layout.area;
            if (p.x <= r.x + r.width && p.y >= r.y && p.y <= r.y + r.height)
                return layout;
        }
        return null;
    }

    public YAxisHit yAxisHit(Point p) {
        if (stacked) {
            return yAxisHitStacked(p);
        }
        boolean inYRange = p.y > area.y && p.y <= graphBottom();
        if (inYRange && p.x < area.x)
            return new YAxisHit(true, -1);
        if (inYRange && p.x > graphRight()) {
            for (int i = layerLayouts.size() - 2; i >= 0; i--) {
                if (p.x >= axisX(i))
                    return new YAxisHit(true, i);
            }
        }
        return new YAxisHit(false, -1);
    }

    private YAxisHit yAxisHitStacked(Point p) {
        for (LayerLayout layout : layerLayouts) {
            Rectangle r = layout.area;
            if (p.y >= r.y && p.y <= r.y + r.height) {
                boolean leftAxis = p.x < r.x;
                return new YAxisHit(leftAxis, layout.axisIndex);
            }
        }
        return new YAxisHit(false, -1);
    }

    public record YAxisHit(boolean onAxis, int axisIndex) {
        public boolean outsideAxes() {
            return !onAxis;
        }

        public boolean targets(int axisIndex) {
            return onAxis && this.axisIndex == axisIndex;
        }
    }

}
