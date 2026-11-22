package org.helioviewer.jhv.timelines.chart;

import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Transparency;
import java.awt.event.ComponentEvent;
import java.awt.event.ComponentListener;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.util.List;

import javax.annotation.Nullable;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.event.MouseInputListener;

import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.draw.ClickableDrawable;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.GraphGeometry;
import org.helioviewer.jhv.timelines.draw.TimeAxis;

@SuppressWarnings("serial")
final class ChartDrawGraphPane extends JComponent implements MouseInputListener, MouseWheelListener, ComponentListener, DrawController.Listener {

    private enum DragMode {
        MOVIELINE, CHART, NODRAG
    }

    // Releasing Shift ends a line of marks, and so does leaving the app, which loses the release.
    private static final KeyEventDispatcher shiftRelease = e -> {
        if (e.getID() == KeyEvent.KEY_RELEASED && e.getKeyCode() == KeyEvent.VK_SHIFT)
            DrawController.endMarks();
        return false;
    };
    private static final PropertyChangeListener focusLoss = e -> {
        if (e.getNewValue() == null)
            DrawController.endMarks();
    };

    private Point mousePressedPosition;
    private boolean marked; // the last press was taken as a mark
    private Point dragTargetPosition;

    private BufferedImage screenImage;
    private final ExportMovie.TimelineFrameSource recordingSource = this::recordingFrame;

    private final TimelineLabelPainter labelPainter = new TimelineLabelPainter();
    private final List<TimelineLayer> layers = TimelineLayers.get();
    @Nullable
    private Point mousePosition;

    private boolean redrawGraphArea;

    private DragMode dragMode = DragMode.NODRAG;

    ChartDrawGraphPane() {
        setPreferredSize(new Dimension(-1, 50));
        setOpaque(true);
        setDoubleBuffered(false);

        addMouseListener(this);
        addMouseMotionListener(this);
        addMouseWheelListener(this);
        addComponentListener(this);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0)
                showingChanged(isShowing());
        });
        DrawController.setGraphSize(getWidth(), getHeight());
    }

    @Override
    public void addNotify() {
        super.addNotify();
        DrawController.addDrawListener(this);
        layoutChanged();
    }

    @Override
    public void removeNotify() {
        DrawController.removeDrawListener(this);
        super.removeNotify();
    }

    // draw and provide movie frames only while on screen
    private void showingChanged(boolean showing) {
        KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        if (showing) {
            drawRequest();
            ExportMovie.setTimelineFrameSource(recordingSource);
            DrawController.start();
            focusManager.addKeyEventDispatcher(shiftRelease);
            focusManager.addPropertyChangeListener("focusedWindow", focusLoss);
        } else {
            ExportMovie.setTimelineFrameSource(null);
            DrawController.stop();
            focusManager.removeKeyEventDispatcher(shiftRelease);
            focusManager.removePropertyChangeListener("focusedWindow", focusLoss);
        }
    }

    @Override
    protected void paintComponent(Graphics g1) {
        super.paintComponent(g1);
        GraphGeometry geometry = DrawController.getGeometry();
        Graphics2D g = (Graphics2D) g1;

        if (redrawGraphArea) {
            redrawGraphArea = false;
            redrawGraph(g, geometry);
        }

        if (screenImage != null) {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawImage(screenImage, 0, 0, getWidth(), getHeight(), null);
            drawMovieLine(g);
            labelPainter.drawMouseValues(g, geometry, DrawController.selectedAxis, mousePosition, layers);
        }
    }

    // Movie line in image pixels: the image is the graph drawn at the device scale.
    @Nullable
    private ExportMovie.TimelineFrame recordingFrame() {
        if (screenImage == null)
            return null;
        int movieLinePosition = DrawController.getMovieLinePosition();
        if (movieLinePosition >= 0)
            movieLinePosition = (int) (movieLinePosition * screenImage.getWidth() / (double) DrawController.getGeometry().size().width + .5);
        return new ExportMovie.TimelineFrame(screenImage, movieLinePosition);
    }

    private void redrawGraph(Graphics2D target, GraphGeometry geometry) {
        Rectangle graphSize = geometry.size();
        AffineTransform targetTransform = target.getTransform();
        double sx = targetTransform.getScaleX(), sy = targetTransform.getScaleY();
        int width = (int) (sx * graphSize.getWidth() + .5);
        int height = (int) (sy * graphSize.getHeight() + .5);

        if (screenImage == null || width != screenImage.getWidth() || height != screenImage.getHeight()) {
            screenImage = target.getDeviceConfiguration().createCompatibleImage(width, height, Transparency.OPAQUE);
        }

        Graphics2D fullG = screenImage.createGraphics();
        drawBackground(fullG, screenImage.getWidth(), screenImage.getHeight());

        fullG.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        fullG.setTransform(AffineTransform.getScaleInstance(sx, sy));

        drawChart(fullG, geometry, DrawController.selectedAxis);
        fullG.dispose();
    }

    private void drawChart(Graphics2D g, GraphGeometry geometry, TimeAxis timeAxis) {
        Rectangle graphArea = geometry.area();
        Point pointer = inGraph(geometry, mousePosition);
        g.setFont(TimelineLabelPainter.font);
        // Area-filling layers go under the grid, then foreground data.
        for (TimelineLayer layer : layers) {
            if (layer.fillsArea() && layer.isEnabled()) {
                Rectangle area = geometry.getLayerArea(layer);
                if (area != null) {
                    g.setClip(area);
                    layer.draw(g, area, timeAxis, pointer);
                }
            }
        }
        g.setClip(null);
        labelPainter.drawStaticLabels(g, geometry, timeAxis);

        boolean stackedMode = geometry.isStacked();
        boolean warningBandDrawn = false;

        for (TimelineLayer layer : layers) {
            if (!layer.isEnabled() || layer.fillsArea())
                continue;

            Rectangle area = graphArea;
            if (layer.getYAxis() != null) {
                area = geometry.getLayerArea(layer);
                if (area == null)
                    continue;
            }

            g.setClip(area);
            if (layer instanceof Band band) {
                boolean drawWarnings = stackedMode || !warningBandDrawn;
                warningBandDrawn |= band.hasWarningLevels();
                band.draw(g, area, drawWarnings);
            } else {
                layer.draw(g, area, timeAxis, pointer);
            }
        }

        for (TimelineLayer layer : layers) {
            if (layer.fillsArea() && layer.isEnabled()) {
                Rectangle area = geometry.getLayerArea(layer);
                if (area != null) {
                    g.setClip(area);
                    layer.drawOver(g, area, timeAxis);
                }
            }
        }
    }

    private static void drawBackground(Graphics2D g, int width, int height) {
        g.setColor(UIGlobals.TL_SELECTED_INTERVAL_BACKGROUND_COLOR);
        g.fillRect(0, 0, width, height);
    }

    private static void drawMovieLine(Graphics2D g) {
        int movieLinePosition = DrawController.getMovieLinePosition();
        if (movieLinePosition < 0) {
            return;
        }
        g.setColor(UIGlobals.TL_MOVIE_FRAME_COLOR);
        g.drawLine(movieLinePosition, 0, movieLinePosition, DrawController.getGeometry().size().height);
    }

    @Override
    public void mouseClicked(MouseEvent e) {
        if (marked)
            return;
        Point p = e.getPoint();
        if (e.getClickCount() == 2) {
            DrawController.resetAxis(p);
            return;
        }

        ClickableDrawable element = getDrawableUnderMouse();
        if (element != null) {
            element.clicked(e.getLocationOnScreen(), DrawController.getGeometry().xMapper(DrawController.selectedAxis).toValue(p.x));
        } else {
            DrawController.setMovieFrame(p);
        }
    }

    @Override
    public void mouseEntered(MouseEvent e) {}

    @Override
    public void mouseExited(MouseEvent e) {
        highlightChanged(null);
        mousePosition = null;
        if (!DrawController.getGeometry().isStacked() && DrawController.setYAxisHighlight(null)) {
            drawRequest();
            return;
        }
        repaint();
    }

    @Override
    public void mousePressed(MouseEvent e) {
        Point p = e.getPoint();
        marked = (e.isShiftDown() || e.isAltDown()) && SwingUtilities.isLeftMouseButton(e) && DrawController.markPoint(p, e.isAltDown());
        if (marked)
            return;
        mousePressedPosition = p;
        dragTargetPosition = p;
        if (overMovieLine(p)) {
            // setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
            dragMode = DragMode.MOVIELINE;
        } else {
            setCursor(UIGlobals.closedHandCursor);
            dragMode = DragMode.CHART;
        }
    }

    @Override
    public void mouseReleased(MouseEvent e) {
        Point p = e.getPoint();

        switch (dragMode) {
            case CHART -> {
                setCursor(UIGlobals.openHandCursor);
                if (mousePressedPosition != null)
                    moveChart(p);
            }
            case MOVIELINE -> DrawController.setMovieFrame(p);
            case NODRAG -> {}
        }
        dragMode = DragMode.NODRAG;
        mousePressedPosition = null;
        dragTargetPosition = null;
    }

    @Override
    public void mouseDragged(MouseEvent e) {
        Point p = e.getPoint();
        if (mousePressedPosition != null) {
            switch (dragMode) {
                case CHART -> {
                    setCursor(UIGlobals.closedHandCursor);
                    moveChart(p);
                }
                case MOVIELINE -> DrawController.setMovieFrame(p);
                case NODRAG -> {}
            }
        }
        mousePressedPosition = p;
        mousePosition = p;
        if (highlightChanged(inGraph(DrawController.getGeometry(), p)))
            drawRequest();
    }

    private void moveChart(Point p) {
        DrawController.moveX(mousePressedPosition.x - p.x);
        DrawController.moveY(dragTargetPosition, p.y - mousePressedPosition.y);
    }

    private static boolean overMovieLine(Point p) {
        int movieLinePosition = DrawController.getMovieLinePosition();
        return movieLinePosition >= 0 && movieLinePosition - 3 <= p.x && p.x <= movieLinePosition + 3;
    }

    @Override
    public void mouseMoved(MouseEvent e) {
        Point p = e.getPoint();
        mousePosition = p;
        GraphGeometry geometry = DrawController.getGeometry();
        Point pointer = inGraph(geometry, p);
        boolean eventHighlightChanged = highlightChanged(pointer);

        if (overMovieLine(p)) {
            setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
        } else if (getDrawableUnderMouse() != null) {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        } else if (pointer != null) {
            setCursor(UIGlobals.openHandCursor);
        } else {
            setCursor(Cursor.getDefaultCursor());
        }

        boolean axisHighlightChanged = !geometry.isStacked()
                && DrawController.setYAxisHighlight(geometry.yAxisHit(p));
        if (axisHighlightChanged || eventHighlightChanged)
            drawRequest();
        else
            repaint();
    }

    @Override
    public void mouseWheelMoved(MouseWheelEvent e) {
        if (e.getScrollType() == MouseWheelEvent.WHEEL_UNIT_SCROLL) {
            int scrollDistance = e.getWheelRotation() * e.getScrollAmount();
            DrawController.zoomXY(e.getPoint(), scrollDistance, e.isShiftDown(), e.isAltDown(), e.isControlDown());
        }
    }

    @Nullable
    private ClickableDrawable getDrawableUnderMouse() {
        for (TimelineLayer layer : layers) {
            if (!layer.isEnabled())
                continue;
            ClickableDrawable drawable = layer.getDrawableUnderMouse();
            if (drawable != null)
                return drawable;
        }
        return null;
    }

    // Layers see the pointer only inside the graph, where they draw
    @Nullable
    private static Point inGraph(GraphGeometry geometry, @Nullable Point p) {
        return p != null && geometry.area().contains(p) ? p : null;
    }

    private boolean highlightChanged(@Nullable Point p) {
        boolean changed = false;
        for (TimelineLayer layer : layers) {
            if (layer.isEnabled())
                changed = layer.highlightChanged(p) || changed;
        }
        return changed;
    }

    @Override
    public void componentHidden(ComponentEvent e) {}

    @Override
    public void componentMoved(ComponentEvent e) {}

    @Override
    public void componentResized(ComponentEvent e) {
        DrawController.setGraphSize(getWidth(), getHeight());
        if (mousePosition != null && !DrawController.getGeometry().isStacked())
            DrawController.setYAxisHighlight(DrawController.getGeometry().yAxisHit(mousePosition));
    }

    @Override
    public void componentShown(ComponentEvent e) {}

    @Override
    public void drawRequest() {
        redrawGraphArea = true;
        repaint();
    }

    @Override
    public void drawMovieLineRequest() {
        repaint();
    }

    @Override
    public void layoutChanged() {
        Dimension preferredSize = getPreferredSize();
        int minimumHeight = DrawController.getGeometry().minimumHeight();
        if (preferredSize.height != minimumHeight) {
            setPreferredSize(new Dimension(preferredSize.width, minimumHeight));
            revalidate();
        }
    }

}
