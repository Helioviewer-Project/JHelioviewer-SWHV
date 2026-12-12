package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.timelines.chart.TimelineChart;

public class GLGrab {

    public final int w;
    public final int h;
    private final float pixelsPerPoint;
    private final GLFrameCapture capture;
    private TimelineChart lastChart;
    private long revision;
    private final int sceneHeight;

    public GLGrab(int _w, int _h) {
        this(_w, _h, fixedSizePixelsPerPoint(_w, _h));
    }

    public GLGrab(int _w, int _h, float _pixelsPerPoint) {
        this(_w, _h, _pixelsPerPoint, _h);
    }

    public GLGrab(int _w, int _h, float _pixelsPerPoint, int sceneH) {
        capture = new GLFrameCapture(_w, _h, sceneH, GLFrameCapture.EXPORT_SAMPLES);
        sceneHeight = sceneH;
        w = _w;
        h = _h;
        pixelsPerPoint = _pixelsPerPoint;
    }

    public static float fixedSizePixelsPerPoint(int width, int height) {
        // The 1024×1024 preset uses one output pixel per point.
        return Math.min(width, height) / 1024f;
    }

    public int sceneHeight() {
        return sceneHeight;
    }

    public void dispose() {
        capture.dispose();
    }

    public void renderFrame(ByteBuffer buffer) {
        renderFrame(buffer, null);
    }

    public void renderFrame(ByteBuffer buffer, @Nullable TimelineChart chart) {
        int framebuffer = GL.glGetInteger(GL.FRAMEBUFFER_BINDING);
        try {
            if (sceneHeight > 0)
                renderScene();
            capture.resolveScene();
            int line = -1, lineWidth = 0, color = 0;
            if (chart != null && sceneHeight < h) {
                long current = chart.prepare();
                double sx = w / (double) chart.width();
                if (chart != lastChart || current != revision) {
                    GLTimeline.drawBase(chart, 0, sceneHeight, w, h - sceneHeight,
                            sx, (h - sceneHeight) / (double) chart.height(), 0, 0);
                    lastChart = chart;
                    revision = current;
                }
                int position = chart.linePosition();
                if (position >= 0)
                    line = (int) Math.round(position * sx);
                lineWidth = Math.max(1, (int) Math.round(w / (double) chart.pixelWidth()));
                color = chart.theme().movieLine().getRGB();
            }
            capture.readPixels(buffer, line, lineWidth, color);
        } finally {
            GL.glDisable(GL.SCISSOR_TEST);
            GL.glBindFramebuffer(GL.FRAMEBUFFER, framebuffer);
        }
    }

    private void renderScene() {
        Viewport screen = Display.fullViewport;
        float screenPixelsPerPoint = Display.getRenderPixelsPerPoint();
        try {
            Display.setGLSize(0, 0, w, sceneHeight, pixelsPerPoint);
            Display.reshapeAll();
            MapView exportView = GLRenderer.createMapView(Display.getCamera(), GLRenderer.getDisplayedViewpoint());
            capture.bindForRender();
            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            GLRenderer.renderScene(exportView);
        } finally {
            Display.setGLSize(screen.x, screen.yAWT, screen.width, screen.height, screenPixelsPerPoint);
            Display.reshapeAll();
        }
    }
}
