package org.helioviewer.jhv.gui;

import java.awt.Cursor;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.beans.PropertyChangeListener;

import javax.accessibility.AccessibleAction;
import javax.swing.Timer;

import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.opengl.GLChart;
import org.helioviewer.jhv.opengl.GLTimeline;
import org.helioviewer.jhv.timelines.chart.IntervalStrip;
import org.helioviewer.jhv.timelines.chart.TimelineChart;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.DrawConstants;
import org.helioviewer.jhv.timelines.draw.DrawController;

// Swing's logical layout and input routing for the lower portion of the shared canvas.
public final class PlotControls implements AccessibleAction {
    private enum Part {SCENE, DIVIDER, GRAPH, SCROLL, COLLAPSE, MAXIMIZE, STRIP, PANEL}

    private static final String EXPANDED = "display.timelines.expanded";
    private static final int DIVIDER = 5;
    private static final int SCROLLBAR = 12;
    private static final int BUTTON = DrawConstants.GRAPH_LEFT_SPACE / 2;

    private final TimelineChart chart = new TimelineChart(UIGlobals.timelineTheme, this::wake);
    private final KeyEventDispatcher shiftRelease = event -> {
        if (event.getID() == KeyEvent.KEY_RELEASED && event.getKeyCode() == KeyEvent.VK_SHIFT)
            DrawController.endMarks();
        return false;
    };
    private final PropertyChangeListener focusLoss = event -> {
        if (event.getNewValue() == null)
            cancel();
    };
    private final Timer tooltip = new Timer(500, e -> wake());
    private AngleCanvas canvas;
    private boolean visible;
    private boolean expanded = !"false".equals(Settings.getProperty(EXPANDED));
    private boolean maximized;
    private int divider = -1;
    private int width, height, scene, graphTop, graphWidth, graphHeight, stripTop;
    private int scroll, maximumScroll, thumb, thumbHeight;
    private Part hover = Part.SCENE;
    private Part capture;
    private Part focus;
    private int grabOffset;

    public PlotControls() {
        tooltip.setRepeats(false);
    }

    public void attach(AngleCanvas host) {
        canvas = host;
        KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        manager.addPropertyChangeListener("focusedWindow", focusLoss);
        manager.addKeyEventDispatcher(shiftRelease);
    }

    public void detach() {
        KeyboardFocusManager manager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        manager.removePropertyChangeListener("focusedWindow", focusLoss);
        manager.removeKeyEventDispatcher(shiftRelease);
        canvas = null;
        cancel();
        chart.setActive(false);
    }

    private void wake() {
        if (canvas != null)
            canvas.requestPresentation();
    }

    public void setVisible(boolean value) {
        if (visible == value)
            return;
        cancel();
        visible = value;
        update();
    }

    public boolean isVisible() { return visible; }
    public boolean sceneVisible() { return !visible || !maximized; }
    public int sceneHeight() { return scene; }

    public void moveDivider(int location) {
        divider = location;
        update();
    }

    private void update() {
        layout(width, height);
        wake();
    }

    public void layout(int w, int h) {
        boolean normal = visible && expanded && !maximized;
        if (normal && divider >= 0 && height > 0)
            divider += (int) Math.round((h - height) * .75);
        width = w;
        height = h;
        stripTop = visible ? Math.max(0, height - IntervalStrip.HEIGHT) : height;
        if (normal && h > 0)
            divider = Math.clamp(divider < 0 ? (int) (stripTop * .75) : divider, 1, Math.max(1, stripTop - DIVIDER - 20));
        scene = normal ? Math.min(stripTop, Math.max(0, divider)) : sceneVisible() ? stripTop : 0;
        graphTop = normal ? Math.min(stripTop, scene + DIVIDER) : scene;
        graphHeight = stripTop - graphTop;
        int content = Math.max(graphHeight, DrawController.getGeometry().minimumHeight());
        maximumScroll = Math.max(0, content - graphHeight);
        graphWidth = Math.max(1, width - (maximumScroll > 0 ? SCROLLBAR : 0));
        scroll = Math.clamp(scroll, 0, maximumScroll);
        thumbHeight = Math.min(graphHeight, Math.max(16, graphHeight * graphHeight / content));
        thumb = graphTop + (maximumScroll == 0 ? 0 : (graphHeight - thumbHeight) * scroll / maximumScroll);
        boolean active = canvas != null && visible && expanded && graphHeight > 0 && w > 0;
        if (active) {
            int visibleHeight = py(stripTop) - py(graphTop);
            chart.resize(graphWidth, content, px(graphWidth), visibleHeight + py(maximumScroll));
            chart.setViewport(visibleHeight, py(scroll));
        }
        chart.setActive(active);
        ExportMovie.setMainCanvasVisible(sceneVisible());
    }

    private static int px(int x) { return (int) Math.round(x * Display.pixelScale[0]); }
    private static int py(int y) { return (int) Math.round(y * Display.pixelScale[1]); }

    public void present() {
        if (!visible) {
            GLTimeline.dispose();
            return;
        }
        if (!expanded)
            GLTimeline.releaseTiles();
        int bottom = py(height) - py(stripTop);
        if (graphHeight > 0) {
            GLTimeline.present(chart, 0, 0, bottom, chart.pixelWidth(), chart.visibleHeight(), chart.scroll());
            int left = px(DrawConstants.GRAPH_LEFT_SPACE);
            GLTimeline.presentStrip(chart, left, 0, px(graphWidth) - left, bottom);
        }
        GLChart g = GLTimeline.painter();
        g.begin(chart.theme(), 0, 0, px(width), py(height), Display.pixelScale[0], Display.pixelScale[1], 0, 0);
        try {
            g.setColor(chart.theme().panel());
            g.fillRect(0, stripTop, graphHeight > 0 ? DrawConstants.GRAPH_LEFT_SPACE : width, IntervalStrip.HEIGHT);
            g.fillRect(graphWidth, graphTop, width - graphWidth, height - graphTop);
            g.setColor(hover == Part.DIVIDER || focus == Part.DIVIDER ? chart.theme().label() : chart.theme().ticks());
            g.fillRect(0, scene, width, graphTop - scene);
            if (graphWidth < width && graphHeight > 0) {
                g.setColor(hover == Part.SCROLL || focus == Part.SCROLL ? chart.theme().label() : chart.theme().ticks());
                g.fillRect(graphWidth + 2, thumb, SCROLLBAR - 4, thumbHeight);
            }
            g.setFont(ChartGraphics.TextStyle.ICONS);
            button(g, Part.COLLAPSE, 0, expanded ? Buttons.chevronDownGlyph : Buttons.chevronRightGlyph);
            if (expanded)
                button(g, Part.MAXIMIZE, BUTTON, maximized ? Buttons.chevronDownGlyph : Buttons.chevronUpGlyph);
            if ((hover == Part.COLLAPSE || hover == Part.MAXIMIZE) && !tooltip.isRunning()) {
                String description = getAccessibleActionDescription(hover == Part.COLLAPSE ? 0 : 1);
                g.setFont(ChartGraphics.TextStyle.REGULAR);
                g.setColor(chart.theme().box());
                g.fillRect(4, stripTop - g.lineHeight() - 6, g.stringWidth(description) + 10, g.lineHeight() + 6);
                g.setColor(chart.theme().text());
                g.drawString(description, 9, stripTop - g.descent() - 3);
            }
        } finally {
            g.end();
        }
    }

    private void button(GLChart g, Part part, int x, String glyph) {
        boolean active = hover == part || focus == part;
        if (active) {
            g.setColor(chart.theme().ticks());
            g.fillRect(x, stripTop, BUTTON, IntervalStrip.HEIGHT);
        }
        g.setColor(active ? chart.theme().text() : chart.theme().label());
        g.drawString(glyph, x + (BUTTON - g.stringWidth(glyph)) / 2, stripTop + 15);
    }

    private Part hit(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height)
            return Part.PANEL;
        if (y < scene)
            return Part.SCENE;
        if (y < graphTop)
            return Part.DIVIDER;
        if (y < stripTop)
            return x < graphWidth ? Part.GRAPH : Part.SCROLL;
        if (x < BUTTON)
            return Part.COLLAPSE;
        if (!expanded || x >= graphWidth)
            return Part.PANEL;
        return x < 2 * BUTTON ? Part.MAXIMIZE : Part.STRIP;
    }

    private void hover(Part part) {
        if (hover == part)
            return;
        if (hover == Part.GRAPH)
            chart.exit();
        hover = part;
        tooltip.stop();
        if (part == Part.COLLAPSE || part == Part.MAXIMIZE)
            tooltip.restart();
        canvas.setCursor(switch (part) {
            case DIVIDER -> Cursor.getPredefinedCursor(Cursor.N_RESIZE_CURSOR);
            case COLLAPSE, MAXIMIZE -> Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
            default -> Cursor.getDefaultCursor();
        });
        wake();
    }

    public void cancel() {
        capture = focus = null;
        if (canvas != null && hover != Part.SCENE)
            canvas.setCursor(Cursor.getDefaultCursor());
        hover = Part.SCENE;
        tooltip.stop();
        if (visible)
            chart.cancel();
    }

    // Return true for a timeline event. The host forwards all other input to the scene.
    public boolean route(MouseEvent e, Runnable leaveScene) {
        if (!visible || canvas == null)
            return false;
        int x = e.getX(), y = e.getY(), id = e.getID();
        if (id == MouseEvent.MOUSE_EXITED) {
            if (capture != null)
                return capture != Part.SCENE;
            if (hover == Part.SCENE)
                return false;
            hover(Part.PANEL);
            return true;
        }
        Part under = hit(x, y);
        if (capture == null) {
            if (under != Part.SCENE)
                leaveScene.run();
            hover(under);
        }
        if (id == MouseEvent.MOUSE_PRESSED) {
            capture = under;
            focus = null;
            if (under != Part.SCENE)
                canvas.requestFocusInWindow();
        }
        Part target = capture != null ? capture : under;
        if (id == MouseEvent.MOUSE_RELEASED)
            capture = null;
        if (target == Part.SCENE) {
            if (id == MouseEvent.MOUSE_RELEASED && under != Part.SCENE) {
                leaveScene.run();
                hover(under);
            }
            return false;
        }
        switch (target) {
            case GRAPH -> graphEvent(e, x, y - graphTop + scroll);
            case STRIP -> {
                int sx = x - DrawConstants.GRAPH_LEFT_SPACE;
                IntervalStrip strip = chart.strip();
                switch (id) {
                    case MouseEvent.MOUSE_CLICKED -> strip.click(sx, e.getButton());
                    case MouseEvent.MOUSE_PRESSED -> strip.press(sx);
                    case MouseEvent.MOUSE_DRAGGED -> strip.dragTo(sx);
                    case MouseEvent.MOUSE_RELEASED -> strip.release(sx);
                }
                cursor(strip.cursor(sx));
            }
            case DIVIDER -> {
                if (id == MouseEvent.MOUSE_PRESSED)
                    grabOffset = y - scene;
                if (id == MouseEvent.MOUSE_DRAGGED)
                    moveDivider(y - grabOffset);
            }
            case SCROLL -> {
                if (e instanceof MouseWheelEvent wheel)
                    scrollBy(wheel.getUnitsToScroll() * 12);
                else if (id == MouseEvent.MOUSE_PRESSED) {
                    grabOffset = y >= thumb && y < thumb + thumbHeight ? y - thumb : thumbHeight / 2;
                    dragThumb(y);
                } else if (id == MouseEvent.MOUSE_DRAGGED)
                    dragThumb(y);
            }
            case COLLAPSE, MAXIMIZE -> {
                if (id == MouseEvent.MOUSE_RELEASED && under == target)
                    doAccessibleAction(target == Part.COLLAPSE ? 0 : 1);
            }
        }
        if (id == MouseEvent.MOUSE_RELEASED)
            hover(hit(x, y));
        return true;
    }

    private void scrollBy(int distance) {
        scroll += distance;
        update();
    }

    private void dragThumb(int y) {
        scroll = (y - graphTop - grabOffset) * maximumScroll / Math.max(1, graphHeight - thumbHeight);
        update();
    }

    private void graphEvent(MouseEvent e, int x, int y) {
        switch (e.getID()) {
            case MouseEvent.MOUSE_CLICKED -> chart.click(x, y, e.getXOnScreen(), e.getYOnScreen(), e.getClickCount());
            case MouseEvent.MOUSE_PRESSED -> cursor(chart.press(x, y, e.getButton() == 1, e.isShiftDown(), e.isAltDown()));
            case MouseEvent.MOUSE_DRAGGED -> cursor(chart.drag(x, y));
            case MouseEvent.MOUSE_RELEASED -> cursor(chart.release(x, y));
            case MouseEvent.MOUSE_MOVED -> cursor(chart.move(x, y));
            case MouseEvent.MOUSE_WHEEL -> {
                MouseWheelEvent wheel = (MouseWheelEvent) e;
                if (wheel.getScrollType() == MouseWheelEvent.WHEEL_UNIT_SCROLL) {
                    double distance = wheel.getPreciseWheelRotation() * wheel.getScrollAmount();
                    DrawController.zoomXY(x, y, distance, e.isShiftDown(), e.isAltDown(), e.isControlDown());
                }
            }
        }
    }

    private void cursor(TimelineChart.Cursor value) {
        canvas.setCursor(switch (value) {
            case CLOSED -> UIGlobals.closedHandCursor;
            case OPEN -> UIGlobals.openHandCursor;
            case RESIZE -> Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR);
            case HAND -> Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
            default -> Cursor.getDefaultCursor();
        });
    }

    public boolean key(KeyEvent e) {
        if (!visible || e.getID() != KeyEvent.KEY_PRESSED)
            return false;
        if (e.getKeyCode() == KeyEvent.VK_TAB) {
            Part[] order = {null, Part.DIVIDER, Part.SCROLL, Part.COLLAPSE, Part.MAXIMIZE};
            int i = 0;
            while (order[i] != focus)
                i++;
            do {
                i = Math.floorMod(i + (e.isShiftDown() ? -1 : 1), order.length);
                focus = order[i];
            } while (focus == Part.DIVIDER && graphTop == scene || focus == Part.SCROLL && (!expanded || maximumScroll == 0)
                    || focus == Part.MAXIMIZE && !expanded);
            wake();
            return true;
        }
        if (focus == null)
            return false;
        int delta = switch (e.getKeyCode()) {
            case KeyEvent.VK_UP -> -10;
            case KeyEvent.VK_DOWN -> 10;
            default -> 0;
        };
        if (focus == Part.DIVIDER && delta != 0)
            moveDivider(scene + delta);
        else if (focus == Part.SCROLL && delta != 0)
            scrollBy(delta);
        else if ((focus == Part.COLLAPSE || focus == Part.MAXIMIZE) && (e.getKeyCode() == KeyEvent.VK_ENTER || e.getKeyCode() == KeyEvent.VK_SPACE))
            doAccessibleAction(focus == Part.COLLAPSE ? 0 : 1);
        else
            return false;
        return true;
    }

    @Override public int getAccessibleActionCount() { return !visible ? 0 : expanded ? 2 : 1; }

    @Override
    public String getAccessibleActionDescription(int i) {
        if (i < 0 || i >= getAccessibleActionCount())
            return null;
        if (i == 0)
            return expanded ? "Hide plot" : "Show plot";
        return maximized ? "Restore plot" : "Maximize plot";
    }

    @Override
    public boolean doAccessibleAction(int i) {
        if (i < 0 || i >= getAccessibleActionCount())
            return false;
        if (i == 0) {
            expanded = !expanded;
            maximized = false;
            Settings.setProperty(EXPANDED, Boolean.toString(expanded));
        } else {
            maximized = !maximized;
        }
        // Keyboard and accessibility actions have no mouse release to refresh the hover.
        if (hover != Part.SCENE && hover != Part.COLLAPSE && (hover != Part.MAXIMIZE || !expanded))
            hover(Part.PANEL);
        update();
        return true;
    }
}
