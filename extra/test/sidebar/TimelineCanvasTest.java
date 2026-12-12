package org.helioviewer.jhv.opengl;

import java.awt.Cursor;
import java.awt.event.FocusEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;

import javax.accessibility.AccessibleAction;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.gui.AwtInputAdapter;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.timelines.chart.PlotControls;
import org.helioviewer.jhv.timelines.draw.DrawController;

public final class TimelineCanvasTest {
    private static JFrame frame;
    private static AngleCanvas canvas;
    private static PlotControls plot;
    private static MapView original;

    public static void main(String[] args) throws Exception {
        Platform.init();
        Directories.createPersistentDirs();
        Log.init();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        try {
            SwingUtilities.invokeAndWait(TimelineCanvasTest::open);
            step(() -> plot.moveDivider(280));
            step(TimelineCanvasTest::cancelHover);
            step(TimelineCanvasTest::zoom);
            step(() -> {
                check(GLRenderer.getMapView() == original, "Chart interaction rerendered the scene");
                plot.moveDivider(190);
            });
            step(() -> {
                check(plot.sceneHeight() == 190, "Divider did not move");
                checkViewport();
                action("Maximize plot", 1);
            });
            step(() -> {
                check(!plot.sceneVisible() && canvas.isShowing() && GLRenderer.sceneFramebuffer() != 0,
                        "Maximize detached the shared surface");
                action("Restore plot", 1);
            });
            step(() -> {
                checkViewport();
                action("Hide plot", 0);
            });
            step(() -> {
                check(plot.sceneHeight() > 190 && plot.sceneHeight() < canvas.getHeight(), "Collapsed plot needs only the strip");
                checkViewport();
                action("Show plot", 0);
            });
            step(() -> {
                check(plot.sceneHeight() == 190, "Lost divider on expand");
                plot.setVisible(false);
            });
            step(() -> {
                check(plot.sceneHeight() == canvas.getHeight(), "Hidden timeline reserved space");
                checkViewport();
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (frame != null)
                    frame.dispose();
            });
        }
        check(GLRenderer.sceneFramebuffer() == 0, "Scene not released at detach");
        System.out.println("PASS: shared Swing canvas, plot wheel input, retained scene, divider, maximize, collapse and hide");
    }

    private static void open() {
        UIGlobals.setLaf();
        plot = new PlotControls();
        canvas = new AngleCanvas(plot);
        AwtInputAdapter input = new AwtInputAdapter(plot);
        canvas.addMouseListener(input);
        canvas.addMouseMotionListener(input);
        canvas.addMouseWheelListener(input);
        plot.setVisible(true);
        frame = new JFrame("Timeline canvas test");
        frame.add(canvas);
        frame.setSize(640, 480);
        frame.setVisible(true);
    }

    private static void cancelHover() {
        check(route(MouseEvent.MOUSE_MOVED, 200, plot.sceneHeight() + 1), "Missed divider");
        check(canvas.getCursor().getType() == Cursor.N_RESIZE_CURSOR, "Missing divider cursor");
        new AwtInputAdapter(plot).focusLost(new FocusEvent(canvas, FocusEvent.FOCUS_LOST));
        check(!route(MouseEvent.MOUSE_MOVED, 200, 30), "Scene move went to plot");
        check(canvas.getCursor().getType() == Cursor.DEFAULT_CURSOR, "Divider cursor survived focus loss");
    }

    private static void zoom() {
        check(GLRenderer.sceneFramebuffer() != 0, "Missing retained scene");
        checkViewport();
        original = GLRenderer.getMapView();
        DrawController.setSelectedInterval(1700000000000L, 1700086400000L);
        long start = DrawController.selectedAxis.start();
        canvas.dispatchEvent(new MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, 1, 0,
                320, plot.sceneHeight() + 40, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -1));
        check(DrawController.selectedAxis.start() != start, "Wheel did not zoom the chart");
        int y = plot.sceneHeight() + 40;
        start = DrawController.selectedAxis.start();
        canvas.dispatchEvent(new MouseWheelEvent(canvas, MouseEvent.MOUSE_WHEEL, 1, 0,
                320, y, 320, y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 0, -.1));
        check(DrawController.selectedAxis.start() != start, "Fractional wheel motion was lost");
        start = DrawController.selectedAxis.start();
        check(route(MouseEvent.MOUSE_PRESSED, 200, y), "Graph did not take the press");
        check(route(MouseEvent.MOUSE_DRAGGED, 220, 30), "Graph drag escaped to scene");
        check(route(MouseEvent.MOUSE_RELEASED, 220, 30), "Graph release escaped to scene");
        check(DrawController.selectedAxis.start() != start, "Graph drag did not shift time");
        check(!route(MouseEvent.MOUSE_PRESSED, 200, 30), "Scene press went to graph");
        check(!route(MouseEvent.MOUSE_DRAGGED, 220, y), "Scene drag went to graph");
        check(!route(MouseEvent.MOUSE_RELEASED, 220, y), "Scene release went to graph");
    }

    private static boolean route(int id, int x, int y) {
        return plot.route(new MouseEvent(canvas, id, 1, 0, x, y, 1, false, MouseEvent.BUTTON1));
    }

    private static void checkViewport() {
        check(Display.fullViewport.height == Math.round(plot.sceneHeight() * Display.pixelScale[1]),
                "Scene viewport does not match the visible region");
    }

    private static void action(String name, int index) {
        AccessibleAction actions = canvas.getAccessibleContext().getAccessibleAction();
        check(name.equals(actions.getAccessibleActionDescription(index)) && actions.doAccessibleAction(index), name);
    }

    private static void step(Runnable check) throws Exception {
        // Drain the host update and its queued presentation on the EDT.
        SwingUtilities.invokeAndWait(() -> {});
        SwingUtilities.invokeAndWait(check);
    }

    private static void check(boolean value, String message) {
        if (!value)
            throw new AssertionError(message);
    }
}
