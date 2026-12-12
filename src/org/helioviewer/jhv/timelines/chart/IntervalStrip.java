package org.helioviewer.jhv.timelines.chart;

import java.awt.FontMetrics;
import java.awt.Point;

import javax.annotation.Nullable;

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

    private record Geometry(TimeAxis interval, int width, double ratioX, int selectedLeft, int selectedRight) {

        int pixel(long date) {
            return (int) ((date - interval.start()) * ratioX);
        }

        long timeAt(int x) {
            return (long) (interval.start() + x / ratioX);
        }

        boolean inside(Point p) {
            return p.x >= 0 && p.x <= width;
        }

        boolean inSelection(Point p) {
            return p.x >= selectedLeft && p.x <= selectedRight;
        }

        int selectedMiddle() {
            return selectedLeft + (selectedRight - selectedLeft) / 2;
        }

    }

    @Nullable
    private Point dragFrom;

    void setWidth(int value) {
        width = value;
    }

    public void click(Point p, int button) {
        Geometry geometry = geometry();
        long delta = geometry.timeAt(p.x) - geometry.timeAt(geometry.selectedMiddle());
        if (button == 1 && geometry.inside(p))
            DrawController.moveSelectedInterval(delta);
        else if (button == 3)
            DrawController.moveSelectedInterval(-delta);
    }

    public void press(Point p) {
        dragFrom = geometry().inSelection(p) ? p : null;
    }

    public void release(Point p) {
        dragTo(p);
        cancel();
    }

    public void cancel() {
        dragFrom = null;
    }

    private Geometry geometry() {
        TimeAxis available = DrawController.availableAxis;
        TimeAxis selected = DrawController.selectedAxis;
        int width = Math.max(1, this.width - DrawConstants.GRAPH_RIGHT_SPACE);
        double ratioX = width / (double) Math.max(1, available.end() - available.start());
        return new Geometry(available, width, ratioX,
                (int) ((selected.start() - available.start()) * ratioX), (int) ((selected.end() - available.start()) * ratioX));
    }

    public void dragTo(Point p) {
        if (dragFrom != null) {
            Geometry geometry = geometry();
            DrawController.moveSelectedInterval(geometry.timeAt(p.x) - geometry.timeAt(dragFrom.x));
            dragFrom = p;
        }
    }

    public TimelineChart.Cursor cursor(Point p) {
        if (dragFrom != null)
            return TimelineChart.Cursor.CLOSED;
        Geometry geometry = geometry();
        if (geometry.inSelection(p))
            return TimelineChart.Cursor.OPEN;
        return geometry.inside(p) ? TimelineChart.Cursor.HAND : TimelineChart.Cursor.DEFAULT;
    }

    public void draw(ChartGraphics g) {
        g.setFont(g.theme().font());
        g.setColor(g.theme().panel());
        g.fillRect(0, 0, width, HEIGHT);
        Geometry geometry = geometry();

        // The selected interval in the plot's background color, on the panel's own.
        g.setColor(g.theme().background());
        g.fillRect(geometry.selectedLeft, 0, geometry.selectedRight - geometry.selectedLeft, HEIGHT);
        drawLabels(g, geometry);
    }

    private void drawLabels(ChartGraphics g, Geometry geometry) {
        TimeAxis available = geometry.interval;
        FontMetrics fontMetrics = g.getFontMetrics();
        TimeTicks.Step step = TimeTicks.step(fontMetrics, available.start(), available.end(), geometry.width);

        g.setColor(g.theme().label());
        long previousDay = Long.MIN_VALUE;
        for (long tick = step.first(available.start()); tick <= available.end(); tick = step.next(tick)) {
            if (tick < available.start())
                continue;
            int x = geometry.pixel(tick);
            long day = Math.floorDiv(tick, TimeUtils.DAY_IN_MILLIS);
            String text = step.label(tick, day != previousDay);
            if (x + 2 + fontMetrics.stringWidth(text) <= geometry.width) {
                g.drawString(text, x + 2, HEIGHT - 5);
                previousDay = day;
            }
        }
    }

}
