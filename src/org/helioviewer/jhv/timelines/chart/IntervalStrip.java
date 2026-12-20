package org.helioviewer.jhv.timelines.chart;

import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawConstants;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.TimeTicks;

// The available interval with the selected one inside it; dragging or clicking moves the selection.
public final class IntervalStrip {
    public static final int HEIGHT = 20;
    private int width;

    private record Geometry(TimeAxis.Mapper mapper, int selectedLeft, int selectedRight) {
        boolean inside(int x) {
            return x >= 0 && x < mapper.width();
        }

        boolean inSelection(int x) {
            return x >= selectedLeft && x < selectedRight;
        }

        int selectedMiddle() {
            return selectedLeft + (selectedRight - selectedLeft) / 2;
        }

    }

    private boolean dragging;
    private int dragFrom;

    void setWidth(int value) {
        width = value;
    }

    public void click(int x, int button) {
        Geometry geometry = geometry();
        if (!geometry.inside(x))
            return;
        long delta = geometry.mapper.toValue(x) - geometry.mapper.toValue(geometry.selectedMiddle());
        if (button == 1)
            DrawController.moveSelectedInterval(delta);
        else if (button == 3)
            DrawController.moveSelectedInterval(-delta);
    }

    public void press(int x) {
        dragging = geometry().inSelection(x);
        dragFrom = x;
    }

    public void release(int x) {
        dragTo(x);
        cancel();
    }

    public void cancel() {
        dragging = false;
    }

    private Geometry geometry() {
        int plotWidth = Math.max(1, width - DrawConstants.GRAPH_RIGHT_SPACE);
        TimeAxis.Mapper mapper = DrawController.availableAxis.mapper(0, plotWidth);
        int left = mapper.toPixel(DrawController.selectedAxis.start());
        int right = mapper.toPixel(DrawController.selectedAxis.end());
        return new Geometry(mapper, left, Math.max(left + 1, right));
    }

    public void dragTo(int x) {
        if (dragging) {
            Geometry geometry = geometry();
            DrawController.moveSelectedInterval(geometry.mapper.toValue(x) - geometry.mapper.toValue(dragFrom));
            dragFrom = x;
        }
    }

    public TimelineChart.Cursor cursor(int x) {
        if (dragging)
            return TimelineChart.Cursor.CLOSED;
        Geometry geometry = geometry();
        if (geometry.inSelection(x))
            return TimelineChart.Cursor.OPEN;
        return geometry.inside(x) ? TimelineChart.Cursor.HAND : TimelineChart.Cursor.DEFAULT;
    }

    public void draw(ChartGraphics g) {
        g.setFont(ChartGraphics.TextStyle.REGULAR);
        g.setColor(g.theme().panel());
        g.fillRect(0, 0, width, HEIGHT);
        Geometry geometry = geometry();

        // The selected interval in the plot's background color, on the panel's own.
        g.setColor(g.theme().background());
        g.fillRect(geometry.selectedLeft, 0, geometry.selectedRight - geometry.selectedLeft, HEIGHT);
        drawLabels(g, geometry.mapper);
    }

    private static void drawLabels(ChartGraphics g, TimeAxis.Mapper available) {
        TimeTicks.Step step = TimeTicks.step(g, available.start(), available.end(), available.width());

        g.setColor(g.theme().label());
        long previousDay = Long.MIN_VALUE;
        for (long tick = step.first(available.start()); tick <= available.end(); tick = step.next(tick)) {
            if (tick < available.start())
                continue;
            int x = available.toPixel(tick);
            long day = Math.floorDiv(tick, TimeUtils.DAY_IN_MILLIS);
            String text = step.label(tick, day != previousDay);
            if (x + 2 + g.stringWidth(text) <= available.width()) {
                g.drawString(text, x + 2, HEIGHT - 5);
                previousDay = day;
            }
        }
    }

}
