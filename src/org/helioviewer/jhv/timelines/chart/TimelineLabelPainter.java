package org.helioviewer.jhv.timelines.chart;

import java.awt.Color;
import java.awt.FontMetrics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Rectangle2D;
import java.util.List;

import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawConstants;
import org.helioviewer.jhv.timelines.draw.GraphGeometry;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.TimeTicks;
import org.helioviewer.jhv.timelines.draw.YAxis;

final class TimelineLabelPainter {

    // Layers without a colour of their own use the label colour.
    private static Color dataColor(ChartGraphics g, TimelineLayer layer) {
        Color color = layer.getDataColor();
        return color == null ? g.theme().label() : color;
    }

    void drawStaticLabels(ChartGraphics g, GraphGeometry geometry, TimeAxis xAxis) {
        g.setLineWidth(0.5f);
        g.setFont(g.theme().font());
        if (geometry.isStacked()) {
            drawStackedLabels(g, geometry, xAxis);
        } else {
            drawTimeLabels(g, geometry, xAxis);
            drawYAxisLabels(g, geometry);
        }
        g.setLineWidth(1);
    }

    void drawMouseValues(ChartGraphics g, GraphGeometry geometry, TimeAxis xAxis, Point mousePosition, List<TimelineLayer> layers) {
        g.setFont(g.theme().font());
        Rectangle graphArea = geometry.area();
        long ts = geometry.xMapper(xAxis).toValue(mousePosition.x);
        int x = graphArea.width / 2;
        int y = DrawConstants.GRAPH_TOP_SPACE / 2;

        g.setColor(g.theme().label());
        FontMetrics fontMetrics = g.getFontMetrics();
        int currWidth = drawString(g, fontMetrics, "(" + TimeUtils.format(TimeUtils.sqlTimeFormatter, ts), x, y);

        for (TimelineLayer tl : layers) {
            if (!tl.isEnabled()) {
                continue;
            }

            String value = tl.getStringValue(ts);
            if (value != null) {
                g.setColor(g.theme().label());
                currWidth += drawString(g, fontMetrics, ", ", x + currWidth, y);

                g.setColor(dataColor(g, tl));
                currWidth += drawString(g, fontMetrics, value, x + currWidth, y);
            }
        }

        // The axis value under the mouse in a row that fills its area, to the resolution of one pixel.
        for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts()) {
            Rectangle area = layout.area();
            if (layout.layer().isEnabled() && layout.layer().fillsArea() && area.contains(mousePosition)) {
                YAxis.Mapper yMapper = layout.yAxis().mapper(area.y, area.height);
                double perPixel = Math.abs(yMapper.pixelToScaled(area.y + 1) - yMapper.pixelToScaled(area.y));
                int digits = Math.clamp((int) Math.ceil(-Math.log10(perPixel)), 0, 4);
                g.setColor(g.theme().label());
                currWidth += drawString(g, fontMetrics, ", ", x + currWidth, y);
                g.setColor(dataColor(g, layout.layer()));
                currWidth += drawString(g, fontMetrics, String.format("%." + digits + "f ", yMapper.pixelToScaled(mousePosition.y)) + layout.yAxis().getLabel(), x + currWidth, y);
            }
        }

        g.setColor(g.theme().label());
        drawString(g, fontMetrics, ")", x + currWidth, y);
    }

    private void drawTimeLabels(ChartGraphics g, GraphGeometry geometry, TimeAxis xAxis) {
        drawHorizontalLabels(g, geometry, xAxis, 0, null);
        List<TimelineLayer> propagatedLayers = geometry.getPropagatedLayers();
        for (int row = 0; row < propagatedLayers.size(); row++)
            drawHorizontalLabels(g, geometry, xAxis, row + 1, propagatedLayers.get(row));
    }

    private void drawYAxisLabels(ChartGraphics g, GraphGeometry geometry) {
        for (GraphGeometry.LayerLayout layout : geometry.getLayerLayouts())
            drawVerticalLabels(g, geometry, layout);
    }

    private void drawStackedLabels(ChartGraphics g, GraphGeometry geometry, TimeAxis xAxis) {
        List<GraphGeometry.LayerLayout> layerLayouts = geometry.getLayerLayouts();

        drawTimeLabels(g, geometry, xAxis);

        for (GraphGeometry.LayerLayout layout : layerLayouts)
            drawStackedVerticalLabels(g, geometry, layout);

        g.setColor(g.theme().ticks());
        for (int i = 1; i < layerLayouts.size(); i++) {
            Rectangle prev = layerLayouts.get(i - 1).area();
            Rectangle next = layerLayouts.get(i).area();
            int sepY = (prev.y + prev.height + next.y) / 2;
            g.drawLine(geometry.area().x, sepY, geometry.graphRight(), sepY);
        }
    }

    private void drawStackedVerticalLabels(ChartGraphics g, GraphGeometry geometry, GraphGeometry.LayerLayout layout) {
        Rectangle stripArea = layout.area();
        int axisX = stripArea.x;

        g.setColor(dataColor(g, layout.layer()));
        YAxis yAxis = layout.yAxis();
        YAxis.Mapper yMapper = geometry.yMapper(yAxis, stripArea);
        YAxis.Ticks ticks = yAxis.ticks(yMapper);

        int count = 0;
        for (double tick = ticks.first(); tick <= ticks.last() && count < 20; tick += ticks.step(), count++) {
            if (ticks.start() <= tick && tick <= ticks.end()) {
                drawStackedHorizontalTickline(g, stripArea, yMapper, tick, axisX);
            }
        }

        g.drawLine(axisX, stripArea.y, axisX, stripArea.y + stripArea.height);
        drawRotatedLabel(g, yAxis.getLabel(), axisX, stripArea);
    }

    private static void drawStackedHorizontalTickline(ChartGraphics g, Rectangle stripArea, YAxis.Mapper yMapper, double tick, int axisX) {
        String tickText = DrawConstants.valueFormatter.format(tick);
        int y = yMapper.scaledToPixel(tick);
        Rectangle2D bounds = textBounds(g, tickText);

        if (stripArea.y < y && y < stripArea.y + stripArea.height) {
            Color lineColor = g.getColor();
            g.setColor(g.theme().ticks());
            g.drawLine(axisX + 1, y, stripArea.x + stripArea.width, y);
            g.setColor(lineColor);
        }

        int xText = axisX - 6 - (int) bounds.getWidth();
        g.drawString(tickText, xText, y + (int) (bounds.getHeight() / 2));
    }

    private static Rectangle2D textBounds(ChartGraphics g, String text) {
        FontMetrics metrics = g.getFontMetrics();
        return metrics.getFont().getStringBounds(text, metrics.getFontRenderContext());
    }

    private static int drawString(ChartGraphics g, FontMetrics fontMetrics, String text, int x, int y) {
        // Reuse digits in changing timestamps and values. Leave units and other text to the font shaper.
        int offset = 0;
        for (int i = 0; i < text.length();) {
            int start = i++;
            if (!Character.isDigit(text.charAt(start))) {
                while (i < text.length() && !Character.isDigit(text.charAt(i)))
                    i++;
            }
            String part = text.substring(start, i);
            g.drawString(part, x + offset, y);
            offset += fontMetrics.stringWidth(part);
        }
        return offset;
    }

    private static void drawRotatedLabel(ChartGraphics g, String label, int axisX, Rectangle stripArea) {
        Rectangle2D bounds = textBounds(g, label);
        double textWidth = bounds.getWidth();
        double textHeight = bounds.getHeight();

        double cx = axisX / 4.0;
        double cy = stripArea.y + stripArea.height / 2.0;

        g.verticalLabel(label, (int) (cx + textHeight / 3), (int) (cy + textWidth / 2));
    }

    private static void drawHorizontalLabels(ChartGraphics g, GraphGeometry geometry, TimeAxis xAxis, int row, TimelineLayer tl) {
        Rectangle graphArea = geometry.area();
        long start = tl == null ? xAxis.start() : tl.getObservationTime(xAxis.start());
        long end = tl == null ? xAxis.end() : tl.getObservationTime(xAxis.end());
        if (graphArea.width <= 0 || end <= start)
            return;

        TimeAxis.Mapper xMapper = new TimeAxis.Mapper(start, end, graphArea.x, graphArea.width);
        FontMetrics fontMetrics = g.getFontMetrics();
        TimeTicks.Step step = TimeTicks.step(fontMetrics, start, end, graphArea.width);
        Color textColor = tl == null ? g.theme().label() : dataColor(g, tl);
        int y = geometry.graphBottom() + 2 + fontMetrics.getHeight() + row * DrawConstants.GRAPH_BOTTOM_AXIS_SPACE;

        long previousDay = Long.MIN_VALUE;
        int previousRight = Integer.MIN_VALUE;
        for (long tick = step.first(start); tick <= end; tick = step.next(tick)) {
            if (tick < start)
                continue;
            int x = xMapper.toPixel(tick);
            if (tl == null) {
                g.setColor(g.theme().ticks());
                g.drawLine(x, graphArea.y, x, geometry.graphBottom() + 3);
            }

            long day = Math.floorDiv(tick, TimeUtils.DAY_IN_MILLIS);
            String text = step.label(tick, day != previousDay);
            int textWidth = fontMetrics.stringWidth(text);
            //noinspection MathClampMigration
            int xText = Math.max(0, Math.min(x - textWidth / 2, geometry.rightEdge() - textWidth));
            if (xText >= previousRight + TimeTicks.LABEL_GAP) {
                g.setColor(textColor);
                g.drawString(text, xText, y);
                previousRight = xText + textWidth;
                previousDay = day;
            }
        }
    }

    private void drawVerticalLabels(ChartGraphics g, GraphGeometry geometry, GraphGeometry.LayerLayout layout) {
        Rectangle graphArea = geometry.area();
        int leftSide = layout.axisIndex();
        int axisX = graphArea.x;
        if (leftSide != -1) {
            axisX += graphArea.width + leftSide * DrawConstants.RIGHT_AXIS_WIDTH;
        }

        g.setColor(dataColor(g, layout.layer()));
        YAxis yAxis = layout.yAxis();
        boolean highlight = yAxis.isHighlighted();
        YAxis.Mapper yMapper = geometry.yMapper(yAxis);
        YAxis.Ticks ticks = yAxis.ticks(yMapper);

        drawHorizontalTickline(g, graphArea, yMapper, ticks.start(), axisX, leftSide, false, highlight);
        int count = 0;
        for (double tick = ticks.first(); tick <= ticks.last() && count < 20; tick += ticks.step(), count++) {
            if (ticks.start() <= tick && tick <= ticks.end()) {
                drawHorizontalTickline(g, graphArea, yMapper, tick, axisX, leftSide, true, highlight);
            }
        }
        drawHorizontalTickline(g, graphArea, yMapper, ticks.end(), axisX, leftSide, false, highlight);

        drawVerticalTitle(g, graphArea, axisX, yAxis.getLabel(), highlight);
    }

    private void drawVerticalTitle(ChartGraphics g, Rectangle graphArea, int axisX, String verticalLabel, boolean highlight) {
        if (highlight) {
            g.setLineWidth(2);
            g.setFont(g.theme().bold());
        }

        Rectangle2D verticalLabelBounds = textBounds(g, verticalLabel);
        int vWidth = (int) verticalLabelBounds.getWidth();
        int vHeight = (int) verticalLabelBounds.getHeight();

        g.drawLine(axisX, graphArea.y, axisX, graphArea.y + graphArea.height + 3);
        g.drawString(verticalLabel, axisX - vWidth / 2, vHeight);

        if (highlight) {
            g.setLineWidth(0.5f);
            g.setFont(g.theme().font());
        }
    }

    private static void drawHorizontalTickline(ChartGraphics g, Rectangle graphArea, YAxis.Mapper yMapper, double tick, int axisX, int leftSide, boolean needTxt, boolean highlight) {
        String tickText = DrawConstants.valueFormatter.format(tick);
        int y = yMapper.scaledToPixel(tick);
        if (needTxt && highlight)
            g.setFont(g.theme().bold());

        Rectangle2D bounds = textBounds(g, tickText);
        if (leftSide == -1) {
            Color lineColor = g.getColor();
            g.setColor(g.theme().ticks());
            g.drawLine(axisX - 3, y, graphArea.x + graphArea.width, y);
            g.setColor(lineColor);
        }
        if (needTxt) {
            int xText = leftSide == -1 ? axisX - 6 - (int) bounds.getWidth() : axisX;
            g.drawString(tickText, xText, y + (int) (bounds.getHeight() / 2));
            if (highlight)
                g.setFont(g.theme().font());
        }
    }

}
