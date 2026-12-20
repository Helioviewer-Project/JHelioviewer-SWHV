package org.helioviewer.jhv.timelines.chart;

import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawConstants;
import org.helioviewer.jhv.timelines.draw.GraphGeometry;
import org.helioviewer.jhv.timelines.draw.Rect;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.TimeTicks;
import org.helioviewer.jhv.timelines.draw.YAxis;

final class TimelineLabelPainter {

    private TimelineLabelPainter() {}

    // Layers without a colour of their own use the label colour.
    private static int dataColor(ChartGraphics g, TimelineLayer layer) {
        int color = layer.getDataColor();
        return color == 0 ? g.theme().label() : color;
    }

    static void drawStaticLabels(ChartGraphics g, GraphGeometry geometry, TimeAxis xAxis, @Nullable GraphGeometry.LayerLayout highlighted) {
        g.setLineWidth(0.5f);
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        drawHorizontalLabels(g, geometry, xAxis, 0, null);
        int row = 1;
        for (Band band : geometry.propagatedBands())
            drawHorizontalLabels(g, geometry, xAxis, row++, band);
        for (GraphGeometry.LayerLayout layout : geometry.axes())
            drawVerticalLabels(g, geometry, layout, layout == highlighted);
        if (geometry.isStacked())
            drawSeparators(g, geometry);
        g.setLineWidth(1);
    }

    static void drawMouseValues(ChartGraphics g, GraphGeometry geometry, TimeAxis.Mapper mapper, int mouseX, int mouseY) {
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        Rect graphArea = geometry.area();
        long ts = mapper.toValue(mouseX);
        g.setClip(new Rect(graphArea.x(), 0, Math.max(0, graphArea.width() - 2), DrawConstants.GRAPH_TOP_SPACE));
        int x = graphArea.x();
        if (!geometry.isStacked() && !geometry.axes().isEmpty()) {
            int title = g.stringWidth(geometry.axes().getFirst().yAxis().getLabel());
            x = Math.max(0, x - title / 2) + title + 6;
        }
        int y = g.lineHeight();

        g.setColor(g.theme().label());
        x += g.drawString("(" + TimeUtils.format(TimeUtils.sqlTimeFormatter, ts), x, y);

        for (GraphGeometry.LayerLayout layout : geometry.axes()) {
            if (layout.layer() instanceof Band band) {
                g.setColor(g.theme().label());
                x += g.drawString(", ", x, y);
                g.setColor(band.getDataColor());
                x += g.drawString(band.getStringValue(ts), x, y);
            }
        }

        // The axis value under the mouse in a row that fills its area, to the resolution of one pixel.
        for (GraphGeometry.LayerLayout layout : geometry.axes()) {
            Rect area = geometry.area(layout);
            if (layout.layer().fillsArea() && area.contains(mouseX, mouseY)) {
                YAxis.Mapper yMapper = layout.yAxis().mapper(area);
                double perPixel = Math.abs(yMapper.pixelToScaled(area.y() + 1) - yMapper.pixelToScaled(area.y()));
                int digits = Math.clamp((int) Math.ceil(-Math.log10(perPixel)), 0, 4);
                g.setColor(g.theme().label());
                x += g.drawString(", ", x, y);
                g.setColor(dataColor(g, layout.layer()));
                x += g.drawString(String.format("%." + digits + "f ", yMapper.pixelToScaled(mouseY + .5)) + layout.yAxis().getLabel(), x, y);
            }
        }

        g.setColor(g.theme().label());
        g.drawString(")", x, y);
        g.setClip(null);
    }

    private static void drawSeparators(ChartGraphics g, GraphGeometry geometry) {
        List<GraphGeometry.LayerLayout> layerLayouts = geometry.axes();
        Rect graphArea = geometry.area();
        g.setColor(g.theme().ticks());
        for (int i = 1; i < layerLayouts.size(); i++) {
            Rect prev = geometry.area(layerLayouts.get(i - 1));
            Rect next = geometry.area(layerLayouts.get(i));
            int sepY = (prev.bottom() + next.y()) / 2;
            g.drawLine(graphArea.x(), sepY, graphArea.right(), sepY);
        }
    }

    private static void drawRotatedLabel(ChartGraphics g, String label, int axisX, Rect stripArea) {
        double textWidth = g.stringWidth(label);
        double textHeight = g.lineHeight();

        double cx = axisX / 4.0;
        double cy = stripArea.y() + stripArea.height() / 2.0;

        g.verticalLabel(label, (int) (cx + textHeight / 3), (int) (cy + textWidth / 2));
    }

    private static void drawHorizontalLabels(ChartGraphics g, GraphGeometry geometry, TimeAxis xAxis, int row, @Nullable Band band) {
        Rect graphArea = geometry.area();
        long start = band == null ? xAxis.start() : band.getObservationTime(xAxis.start());
        long end = band == null ? xAxis.end() : band.getObservationTime(xAxis.end());
        if (graphArea.width() <= 0 || end <= start)
            return;

        TimeAxis.Mapper xMapper = new TimeAxis.Mapper(start, end, graphArea.x(), graphArea.width());
        TimeTicks.Step step = TimeTicks.step(g, start, end, graphArea.width());
        int textColor = band == null ? g.theme().label() : band.getDataColor();
        int y = graphArea.bottom() + 2 + g.lineHeight() + row * DrawConstants.GRAPH_BOTTOM_AXIS_SPACE;

        long previousDay = Long.MIN_VALUE;
        int previousRight = Integer.MIN_VALUE;
        for (long tick = step.first(start); tick <= end; tick = step.next(tick)) {
            if (tick < start)
                continue;
            int x = xMapper.toPixel(tick);
            if (band == null) {
                g.setColor(g.theme().ticks());
                g.drawLine(x, graphArea.y(), x, graphArea.bottom() + 3);
            }

            long day = Math.floorDiv(tick, TimeUtils.DAY_IN_MILLIS);
            String text = step.label(tick, day != previousDay);
            int textWidth = g.stringWidth(text);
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

    private static void drawVerticalLabels(ChartGraphics g, GraphGeometry geometry, GraphGeometry.LayerLayout layout, boolean highlight) {
        Rect area = geometry.area(layout);
        int axisX = geometry.axisX(layout.axisIndex());
        boolean stacked = geometry.isStacked();
        boolean left = stacked || layout.axisIndex() == 0;
        int color = dataColor(g, layout.layer());
        YAxis axis = layout.yAxis();
        YAxis.Mapper mapper = axis.mapper(area);
        YAxis.Ticks ticks = mapper.ticks();

        if (highlight)
            g.setFont(ChartGraphics.TextStyle.BOLD);
        int baseline = (g.ascent() - g.descent()) / 2;
        if (left && !stacked) {
            g.setColor(g.theme().ticks());
            g.drawLine(axisX - 3, area.y(), area.right(), area.y());
            g.drawLine(axisX - 3, area.bottom(), area.right(), area.bottom());
        }
        int count = 0;
        for (double tick = ticks.first(); tick <= ticks.last() && count < 20; tick += ticks.step(), count++) {
            if (tick < ticks.start() || tick > ticks.end())
                continue;
            int y = mapper.scaledToPixel(tick);
            if (left && (!stacked || area.y() < y && y < area.bottom())) {
                g.setColor(g.theme().ticks());
                g.drawLine(stacked ? axisX + 1 : axisX - 3, y, area.right(), y);
            }
            String text = DrawConstants.valueFormatter.format(tick);
            g.setColor(color);
            g.drawString(text, left ? axisX - 6 - g.stringWidth(text) : axisX, y + baseline);
        }
        g.setColor(color);
        if (stacked) {
            g.drawLine(axisX, area.y(), axisX, area.bottom());
            drawRotatedLabel(g, axis.getLabel(), axisX, area);
        } else {
            drawVerticalTitle(g, area, axisX, geometry.axisX(layout.axisIndex() + 1), axis.getLabel(), highlight);
        }
    }

    private static void drawVerticalTitle(ChartGraphics g, Rect graphArea, int axisX, int right, String verticalLabel, boolean highlight) {
        if (highlight)
            g.setLineWidth(2);

        int width = g.stringWidth(verticalLabel);
        int x = axisX == graphArea.x() ? Math.max(0, axisX - width / 2) : axisX;
        g.drawLine(axisX, graphArea.y(), axisX, graphArea.bottom() + 3);
        boolean clip = x + width > right - 2;
        if (clip)
            g.setClip(new Rect(x, 0, Math.max(0, right - x - 2), graphArea.y()));
        g.drawString(verticalLabel, x, g.lineHeight());
        if (clip)
            g.setClip(null);

        if (highlight) {
            g.setLineWidth(0.5f);
            g.setFont(ChartGraphics.TextStyle.REGULAR);
        }
    }
}
