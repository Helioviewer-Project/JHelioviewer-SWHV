package org.helioviewer.jhv.gui;

import java.awt.Canvas;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.GraphicsConfiguration;
import java.awt.Point;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.HierarchyBoundsAdapter;
import java.awt.event.HierarchyEvent;
import java.awt.geom.AffineTransform;

import javax.accessibility.AccessibleAction;
import javax.accessibility.AccessibleContext;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.opengl.GLRenderer;
import org.helioviewer.jhv.opengl.angle.AngleRenderer;
import org.helioviewer.jhv.opengl.angle.MacAngleBridge;
import org.helioviewer.jhv.opengl.angle.WinAngleBridge;
import org.helioviewer.jhv.opengl.angle.X11AngleBridge;

@SuppressWarnings("serial")
public final class AngleCanvas extends Canvas {
    private MacAngleBridge.Host macHost;
    private AngleRenderer angleRenderer;
    private boolean displayPending;
    private Position pendingViewpoint;
    private boolean hostUpdatePending;
    private boolean hostRenderPending;
    private int fps;
    private int fpsCount;
    private long fpsTime = System.currentTimeMillis();
    private int lastGlWidth = -1;
    private int lastGlHeight = -1;
    private final PlotControls plot;
    private int lastSceneHeight = -1;
    private double nativeHostScale = Double.NaN;
    private boolean attachmentFailed;
    private boolean recovering;

    public AngleCanvas(PlotControls _plot) {
        plot = _plot;
        setFocusable(true);
        setFocusTraversalKeysEnabled(false);
        setBackground(Color.BLACK);
        addPropertyChangeListener("graphicsConfiguration", e -> scheduleHostUpdate(true));
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentShown(ComponentEvent e) {
                scheduleHostUpdate(true);
            }

            @Override
            public void componentResized(ComponentEvent e) {
                // Force a redraw after AWT resize so the GL pixel size is recomputed
                // immediately and the aspect ratio does not lag behind the canvas size.
                invalidateGlSize();
                scheduleHostUpdate(true);
            }
        });
        addHierarchyBoundsListener(new HierarchyBoundsAdapter() {
            @Override
            public void ancestorMoved(HierarchyEvent e) {
                scheduleHostUpdate(false);
            }
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        plot.attach(this);
        scheduleHostUpdate(true);
    }

    @Override
    public void removeNotify() {
        try {
            plot.detach();
            detach();
        } finally {
            super.removeNotify();
        }
    }

    @Override
    public void paint(Graphics g) {
        requestPresentation();
    }

    @Override
    public void update(Graphics g) {
        paint(g);
    }

    @Override
    public AccessibleContext getAccessibleContext() {
        if (accessibleContext == null)
            accessibleContext = new AccessibleAWTCanvas() {
                @Override public AccessibleAction getAccessibleAction() { return plot; }
            };
        return accessibleContext;
    }

    public void requestRender(Position viewpoint) {
        pendingViewpoint = viewpoint;
        if (plot.sceneVisible())
            queueRender();
    }

    public void requestPresentation() {
        queueRender();
    }

    private void queueRender() {
        if (displayPending)
            return;

        if (angleRenderer == null) {
            scheduleHostUpdate(true);
            return;
        }

        displayPending = true;
        EventQueue.invokeLater(this::renderNow);
    }

    public int getFramerate() {
        long now = System.currentTimeMillis();
        long delta = now - fpsTime;

        if (delta > 1000) {
            fps = (int) ((1000L * fpsCount + delta / 2) / delta);
            fpsCount = 0;
            fpsTime = now;
        }
        return fps;
    }

    private void renderNow() {
        try {
            if (!isDisplayable() || getWidth() <= 0 || getHeight() <= 0)
                return;
            refreshPixelScale();
            attachIfNeeded();
            if (angleRenderer == null)
                return;
            syncHostScale();
            plot.layout(getWidth(), getHeight());
        } finally {
            // Changes made by layout are included below. A request during drawing needs another frame.
            displayPending = false;
        }
        int glWidth = (int) (getWidth() * Display.pixelScale[0] + .5);
        int glHeight = (int) (getHeight() * Display.pixelScale[1] + .5);
        boolean surfaceResized = glWidth != lastGlWidth || glHeight != lastGlHeight;
        int sceneHeight = (int) Math.round(plot.sceneHeight() * Display.pixelScale[1]);
        boolean resized = surfaceResized || sceneHeight != lastSceneHeight;
        if (resized && sceneHeight > 0)
            GLRenderer.reshape(glWidth, sceneHeight);
        lastGlWidth = glWidth;
        lastGlHeight = glHeight;
        lastSceneHeight = sceneHeight;
        Position viewpoint = pendingViewpoint;
        if (sceneHeight > 0)
            pendingViewpoint = null;
        try {
            angleRenderer.render(surfaceResized, () -> {
                if (sceneHeight > 0) {
                    boolean retain = plot.isVisible();
                    if (!retain || resized || viewpoint != null || !GLRenderer.hasScene()) {
                        GLRenderer.display(viewpoint == null ? GLRenderer.getDisplayedViewpoint() : viewpoint, retain);
                        fpsCount++;
                    }
                    if (retain)
                        GLRenderer.present(0, 0, glHeight - sceneHeight, glWidth, sceneHeight);
                } else {
                    ExportMovie.timelineFrameReady();
                }
                plot.present();
            });
            recovering = false;
        } catch (AngleRenderer.ContextLostException e) {
            try {
                angleRenderer.destroy();
            } catch (RuntimeException destroyError) {
                Log.warn("ANGLE context teardown failed during recovery", destroyError);
            } finally {
                angleRenderer = null;
                invalidateGlSize();
                if (pendingViewpoint == null)
                    pendingViewpoint = viewpoint == null ? GLRenderer.getDisplayedViewpoint() : viewpoint;
            }
            scheduleRecovery(e);
        }
    }

    // Create the platform-native host/window handle and ANGLE renderer on first use.
    private void attachIfNeeded() {
        if (angleRenderer != null || attachmentFailed || !isDisplayable() || getWidth() <= 0 || getHeight() <= 0)
            return;

        long newNativeWindowHandle = 0L;
        try {
            if (Platform.isMacOS()) {
                if (macHost == null) {
                    JRootPane rootPane = SwingUtilities.getRootPane(this);
                    Point location = rootPane == null ? getLocation() :
                            SwingUtilities.convertPoint(this, 0, 0, rootPane.getContentPane());
                    macHost = MacAngleBridge.create(
                            this, location.x, location.y, getWidth(), getHeight());
                    if (macHost == null)
                        return;
                }
                newNativeWindowHandle = macHost.layer();
            } else if (Platform.isWindows()) {
                newNativeWindowHandle = WinAngleBridge.hwnd(this);
            } else if (Platform.isLinux()) {
                newNativeWindowHandle = X11AngleBridge.drawable(this);
            }
            if (newNativeWindowHandle == 0L)
                return;

            angleRenderer = new AngleRenderer(newNativeWindowHandle);
            invalidateGlSize();
        } catch (RuntimeException e) {
            if (recovering || e instanceof AngleRenderer.ContextLostException) {
                scheduleRecovery(e);
                return;
            }
            attachmentFailed = true;
            throw e;
        } catch (Error e) {
            // Keep the macOS host until removeNotify so its JAWT layer is cleared only during Canvas teardown.
            attachmentFailed = true;
            throw e;
        }
    }

    private void scheduleRecovery(RuntimeException failure) {
        // Allow one recreation, including a successful first frame, for each context loss.
        if (recovering) {
            attachmentFailed = true;
            Log.warn("ANGLE context recovery failed; rendering stopped", failure);
            return;
        }
        recovering = true;
        Log.warn("ANGLE context was lost; recreating renderer", failure);
        scheduleHostUpdate(true);
    }

    // Keep native scale and visibility synchronized, then trigger a redraw if needed.
    private void updateHost(boolean renderNeeded) {
        if (getWidth() <= 0 || getHeight() <= 0)
            return;

        boolean pixelScaleChanged = refreshPixelScale();

        if (angleRenderer == null) {
            attachIfNeeded();
            if (angleRenderer == null)
                return;
        }

        syncHostScale();
        if (renderNeeded || pixelScaleChanged || lastGlWidth < 0 || lastGlHeight < 0) {
            if (pendingViewpoint == null)
                pendingViewpoint = GLRenderer.getDisplayedViewpoint();
            queueRender();
        }
    }

    // Coalesce host updates onto the EDT so move/resize bursts become one native update.
    private void scheduleHostUpdate(boolean renderNeeded) {
        hostRenderPending |= renderNeeded;
        if (hostUpdatePending || !isDisplayable())
            return;

        hostUpdatePending = true;
        EventQueue.invokeLater(() -> {
            hostUpdatePending = false;
            boolean render = hostRenderPending;
            hostRenderPending = false;
            updateHost(render);
        });
    }

    // Tear down renderer and native host state, even if part of the shutdown path fails.
    private void detach() {
        try {
            if (angleRenderer != null)
                angleRenderer.destroy();
        } finally {
            angleRenderer = null;
            try {
                if (macHost != null)
                    MacAngleBridge.destroy(macHost.handle());
            } finally {
                macHost = null;
                recovering = false;
                attachmentFailed = false;
                nativeHostScale = Double.NaN;
                displayPending = hostUpdatePending = hostRenderPending = false;
                invalidateGlSize();
            }
        }
    }

    private void invalidateGlSize() {
        lastGlWidth = -1;
        lastGlHeight = -1;
    }

    private void syncHostScale() {
        if (!Platform.isMacOS() || nativeHostScale == Display.pixelScale[0])
            return;

        MacAngleBridge.setScale(macHost.handle(), Display.pixelScale[0]);
        nativeHostScale = Display.pixelScale[0];
    }

    // Keep the shared pixel scale in sync and invalidate the GL size if a monitor switch
    // changed the backing pixel ratio.
    private boolean refreshPixelScale() {
        GraphicsConfiguration graphicsConfiguration = getGraphicsConfiguration();
        double scaleX = 1;
        double scaleY = 1;
        if (graphicsConfiguration != null) {
            AffineTransform transform = graphicsConfiguration.getDefaultTransform();
            scaleX = transform.getScaleX();
            scaleY = transform.getScaleY();
        }
        boolean changed = Display.pixelScale[0] != scaleX || Display.pixelScale[1] != scaleY;
        if (!changed)
            return false;

        if (Platform.isWindows() && isDisplayable())
            WinAngleBridge.syncPosition(this);
        Display.pixelScale[0] = scaleX;
        Display.pixelScale[1] = scaleY;
        invalidateGlSize();
        return true;
    }

}
