package org.helioviewer.jhv.opengl;

import java.nio.ByteBuffer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.thread.ParallelRange;
import org.helioviewer.jhv.timelines.TimelineChart;

public final class GLGrab {

    final int w;
    final int h;
    private final float pixelsPerPoint;
    private final GLRenderTarget output;
    private final @Nullable GLRenderTarget multisample;
    private final int packBuffer;
    private @Nullable TimelineChart lastChart;
    private long revision;
    private int lastScroll, lastVisibleHeight;
    private final int sceneHeight;

    public GLGrab(int _w, int _h) {
        this(_w, _h, fixedSizePixelsPerPoint(_w, _h));
    }

    public GLGrab(int _w, int _h, float _pixelsPerPoint) {
        this(_w, _h, _pixelsPerPoint, _h);
    }

    public GLGrab(int _w, int _h, float _pixelsPerPoint, int sceneH) {
        this(_w, _h, _pixelsPerPoint, sceneH, 4);
    }

    GLGrab(int frameWidth, int frameHeight, float _pixelsPerPoint, int sceneH, int requestedSamples) {
        pixelsPerPoint = _pixelsPerPoint;
        if (sceneH < 0 || sceneH > frameHeight || (long) frameWidth * frameHeight > Integer.MAX_VALUE / 4)
            throw new IllegalArgumentException("Invalid capture size " + frameWidth + "x" + frameHeight);
        w = frameWidth;
        h = frameHeight;
        sceneHeight = sceneH;
        int samples = sceneH == 0 ? 0 : Math.clamp(requestedSamples, 0, GL.glGetInteger(GL.MAX_SAMPLES));

        // With MSAA, resolve only the scene rows. The graph stays in the output across frames.
        output = new GLRenderTarget(w, h, 0, samples == 0 && sceneH > 0);
        try {
            multisample = samples == 0 ? null : new GLRenderTarget(w, sceneH, samples, true);
        } catch (RuntimeException | Error failure) {
            output.dispose();
            throw failure;
        }
        packBuffer = GL.glGenBuffer();
        try {
            GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, packBuffer);
            GL.glBufferData(GL.PIXEL_PACK_BUFFER, w * h * 4, GL.STREAM_READ);
        } catch (RuntimeException | Error failure) {
            dispose();
            throw failure;
        } finally {
            GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, 0);
        }
    }

    public static float fixedSizePixelsPerPoint(int width, int height) {
        // The 1024×1024 preset uses one output pixel per point.
        return Math.min(width, height) / 1024f;
    }

    public int sceneHeight() {
        return sceneHeight;
    }

    public void dispose() {
        GL.glDeleteBuffer(packBuffer);
        if (multisample != null)
            multisample.dispose();
        output.dispose();
    }

    public void renderFrame(ByteBuffer buffer) {
        renderFrame(buffer, null);
    }

    public void renderFrame(ByteBuffer buffer, @Nullable TimelineChart chart) {
        int framebuffer = GL.glGetInteger(GL.FRAMEBUFFER_BINDING);
        try {
            if (sceneHeight > 0)
                renderScene();
            resolveScene();
            int line = -1, lineWidth = 0, color = 0;
            if (chart != null && sceneHeight < h) {
                GLChart g = GLTimeline.painter();
                long current = chart.prepare(g);
                double sx = w / (double) chart.width();
                if (chart != lastChart || current != revision || lastScroll != chart.scroll() || lastVisibleHeight != chart.visibleHeight()) {
                    double scale = (h - sceneHeight) / (double) chart.visibleHeight();
                    GLTimeline.drawBase(chart, 0, sceneHeight, w, h - sceneHeight,
                            sx, scale * chart.pixelHeight() / chart.height(), 0, -(int) Math.round(scale * chart.scroll()));
                    g.releaseUnusedCrops();
                    lastScroll = chart.scroll();
                    lastVisibleHeight = chart.visibleHeight();
                    lastChart = chart;
                    revision = current;
                }
                int position = chart.linePosition();
                if (position >= 0)
                    line = (int) Math.round(position * sx);
                lineWidth = Math.max(1, (int) Math.round(sx));
                color = chart.theme().movieLine();
            }
            readPixels(buffer, line, lineWidth, color);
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
            bindForRender();
            GL.glClear(GL.COLOR_BUFFER_BIT | GL.DEPTH_BUFFER_BIT);
            GLRenderer.renderScene(exportView);
        } finally {
            Display.setGLSize(screen.x, screen.yAWT, screen.width, screen.height, screenPixelsPerPoint);
            Display.reshapeAll();
        }
    }

    void bindForRender() {
        if (multisample != null) {
            multisample.bind();
        } else {
            output.bind();
            if (sceneHeight < h) {
                GL.glEnable(GL.SCISSOR_TEST);
                GL.glScissor(0, 0, w, sceneHeight);
            }
        }
    }

    void resolveScene() {
        GL.glDisable(GL.SCISSOR_TEST);
        if (multisample != null)
            multisample.blit(output.framebuffer, 0, 0, w, sceneHeight);
        else
            output.bind();
    }

    void readPixels(ByteBuffer buffer, int line, int lineWidth, int rgb) {
        int outputSize = w * h * 3;
        if (buffer.capacity() < outputSize)
            throw new IllegalArgumentException("Buffer capacity " + buffer.capacity() + " is less than " + outputSize);

        GL.glBindFramebuffer(GL.READ_FRAMEBUFFER, output.framebuffer);
        GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, packBuffer);
        try {
            GL.glReadPixels(0, 0, w, h, GL.RGBA, GL.UNSIGNED_BYTE, 0L);
            ByteBuffer rgba = GL.glMapBufferRange(GL.PIXEL_PACK_BUFFER, 0, w * h * 4, GL.MAP_READ_BIT);
            if (rgba == null)
                throw new GLException("Cannot map captured pixels");
            boolean intact;
            try {
                convertRows(rgba, buffer, line, lineWidth, rgb);
            } finally {
                intact = GL.glUnmapBuffer(GL.PIXEL_PACK_BUFFER);
            }
            if (!intact)
                throw new GLException("Corrupted capture buffer");
        } finally {
            GL.glBindBuffer(GL.PIXEL_PACK_BUFFER, 0);
        }
        buffer.limit(outputSize);
    }

    private void convertRows(ByteBuffer rgba, ByteBuffer buffer, int line, int lineWidth, int rgb) {
        buffer.clear();
        int rowBytes4 = w * 4;
        int rowBytes3 = w * 3;
        int left = line - lineWidth / 2;
        int lineLeft = Math.max(0, left);
        int lineRight = line < 0 ? 0 : Math.min(w, left + lineWidth);
        byte lineR = (byte) (rgb >> 16);
        byte lineG = (byte) (rgb >> 8);
        byte lineB = (byte) rgb;

        ParallelRange.run(h, (from, to) -> {
            byte[] rgbaRow = new byte[rowBytes4];
            byte[] rgbRow = new byte[rowBytes3];
            for (int y = from; y < to; y++) {
                rgba.get(y * rowBytes4, rgbaRow);

                int src = 0;
                int dst = 0;
                for (int x = 0; x < w; x++) {
                    rgbRow[dst++] = rgbaRow[src++];
                    rgbRow[dst++] = rgbaRow[src++];
                    rgbRow[dst++] = rgbaRow[src++];
                    src++;
                }

                if (y >= sceneHeight) {
                    for (int x = lineLeft; x < lineRight; x++) {
                        rgbRow[3 * x] = lineR;
                        rgbRow[3 * x + 1] = lineG;
                        rgbRow[3 * x + 2] = lineB;
                    }
                }
                // Write each region upright in encoder order during the RGB conversion.
                int row = y < sceneHeight ? sceneHeight - 1 - y : sceneHeight + h - 1 - y;
                buffer.put(row * rowBytes3, rgbRow);
            }
        });
    }
}
