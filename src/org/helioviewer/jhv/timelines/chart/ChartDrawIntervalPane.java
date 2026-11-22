package org.helioviewer.jhv.timelines.chart;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseEvent;

import javax.annotation.Nullable;
import javax.swing.JComponent;
import javax.swing.event.MouseInputAdapter;

import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.draw.DrawConstants;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.TimeAxis;
import org.helioviewer.jhv.timelines.draw.TimeTicks;

// The available interval with the selected one inside it; dragging or clicking moves the selection.
@SuppressWarnings("serial")
class ChartDrawIntervalPane extends JComponent implements DrawController.Listener {

    static final int STRIP_HEIGHT = 20;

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

    ChartDrawIntervalPane() {
        setPreferredSize(new Dimension(-1, STRIP_HEIGHT));
        MouseInputAdapter mouse = new MouseInputAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Geometry geometry = geometry();
                Point p = e.getPoint();
                if (e.getButton() == MouseEvent.BUTTON1 && geometry.inside(p))
                    DrawController.moveSelectedInterval(geometry.timeAt(p.x) - geometry.timeAt(geometry.selectedMiddle()));
                else if (e.getButton() == MouseEvent.BUTTON3)
                    DrawController.moveSelectedInterval(geometry.timeAt(geometry.selectedMiddle()) - geometry.timeAt(p.x));
            }

            @Override
            public void mousePressed(MouseEvent e) {
                dragFrom = geometry().inSelection(e.getPoint()) ? e.getPoint() : null;
                if (dragFrom != null)
                    setCursor(UIGlobals.closedHandCursor);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                dragTo(e.getPoint());
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragTo(e.getPoint());
                dragFrom = null;
                updateCursor(e.getPoint());
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                updateCursor(e.getPoint());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        DrawController.addDrawListener(this);
    }

    @Override
    public void removeNotify() {
        DrawController.removeDrawListener(this);
        super.removeNotify();
    }

    @Override
    public void drawRequest() {
        repaint();
    }

    private Geometry geometry() {
        TimeAxis available = DrawController.availableAxis;
        TimeAxis selected = DrawController.selectedAxis;
        int width = Math.max(1, getWidth() - DrawConstants.GRAPH_RIGHT_SPACE);
        double ratioX = width / (double) Math.max(1, available.end() - available.start());
        return new Geometry(available, width, ratioX,
                (int) ((selected.start() - available.start()) * ratioX), (int) ((selected.end() - available.start()) * ratioX));
    }

    private void dragTo(Point p) {
        if (dragFrom != null) {
            Geometry geometry = geometry();
            DrawController.moveSelectedInterval(geometry.timeAt(p.x) - geometry.timeAt(dragFrom.x));
            dragFrom = p;
        }
    }

    private void updateCursor(Point p) {
        Geometry geometry = geometry();
        if (dragFrom != null)
            setCursor(UIGlobals.closedHandCursor);
        else if (geometry.inSelection(p))
            setCursor(UIGlobals.openHandCursor);
        else if (geometry.inside(p))
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        else
            setCursor(Cursor.getDefaultCursor());
    }

    @Override
    protected void paintComponent(Graphics g1) {
        Graphics2D g = (Graphics2D) g1;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setFont(TimelineLabelPainter.font);
        Geometry geometry = geometry();

        // The selected interval in the plot's background color, on the panel's own.
        g.setColor(UIGlobals.TL_SELECTED_INTERVAL_BACKGROUND_COLOR);
        g.fillRect(geometry.selectedLeft, 0, geometry.selectedRight - geometry.selectedLeft, getHeight());
        drawLabels(g, geometry);
    }

    private void drawLabels(Graphics2D g, Geometry geometry) {
        TimeAxis available = geometry.interval;
        FontMetrics fontMetrics = g.getFontMetrics();
        TimeTicks.Step step = TimeTicks.step(fontMetrics, available.start(), available.end(), geometry.width);

        g.setColor(UIGlobals.TL_LABEL_TEXT_COLOR);
        long previousDay = Long.MIN_VALUE;
        for (long tick = step.first(available.start()); tick <= available.end(); tick = step.next(tick)) {
            if (tick < available.start())
                continue;
            int x = geometry.pixel(tick);
            long day = Math.floorDiv(tick, TimeUtils.DAY_IN_MILLIS);
            String text = step.label(tick, day != previousDay);
            if (x + 2 + fontMetrics.stringWidth(text) <= geometry.width) {
                g.drawString(text, x + 2, getHeight() - 5);
                previousDay = day;
            }
        }
    }

}
