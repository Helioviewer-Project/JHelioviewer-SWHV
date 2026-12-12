package org.helioviewer.jhv.opengl;

import java.util.ArrayList;

import org.helioviewer.jhv.timelines.chart.IntervalStrip;
import org.helioviewer.jhv.timelines.chart.TimelineChart;
import org.helioviewer.jhv.timelines.draw.DrawConstants;

// The display cache belongs to the current renderer. Movie frames use only the painter.
public final class GLTimeline {
    private record Tile(int x, int y, int width, int height, int texture, int framebuffer) {
        void delete() {
            GL.glDeleteFramebuffer(framebuffer);
            GL.glDeleteTexture(texture);
        }
    }

    private static final ArrayList<Tile> tiles = new ArrayList<>();
    private static GLChart painter;
    private static TimelineChart owner;
    private static int width, height;
    private static long revision = -1;

    public static GLChart painter() {
        if (painter == null)
            painter = new GLChart();
        return painter;
    }

    private static void allocate(int w, int h) {
        releaseTiles();
        try {
            int limit = GL.maxTextureSize;
            for (int y = 0; y < h; y += limit) {
                for (int x = 0; x < w; x += limit) {
                    int tw = Math.min(w - x, limit), th = Math.min(h - y, limit);
                    int texture = GLChart.texture();
                    int framebuffer = GL.glGenFramebuffer();
                    tiles.add(new Tile(x, y, tw, th, texture, framebuffer));
                    GL.glBindBuffer(GL.PIXEL_UNPACK_BUFFER, 0);
                    GL.glTexImage2D(GL.TEXTURE_2D, 0, GL.RGBA8, tw, th, 0, GL.RGBA, GL.UNSIGNED_BYTE, null);
                    GL.glBindFramebuffer(GL.FRAMEBUFFER, framebuffer);
                    GL.glFramebufferTexture2D(GL.FRAMEBUFFER, GL.COLOR_ATTACHMENT0, GL.TEXTURE_2D, texture, 0);
                    if (GL.glCheckFramebufferStatus(GL.FRAMEBUFFER) != GL.FRAMEBUFFER_COMPLETE)
                        throw new GLException("Incomplete timeline framebuffer " + tw + "x" + th);
                }
            }
            width = w;
            height = h;
        } catch (RuntimeException | Error failure) {
            releaseTiles();
            throw failure;
        }
    }

    public static void releaseTiles() {
        for (Tile tile : tiles)
            tile.delete();
        tiles.clear();
        owner = null;
        width = height = 0;
        revision = -1;
    }

    public static void dispose() {
        releaseTiles();
        if (painter != null) {
            painter.dispose();
            painter = null;
        }
    }

    static void drawBase(TimelineChart chart, int x, int y, int w, int h, double sx, double sy, int dx, int dy) {
        GLChart g = painter();
        g.begin(chart.theme(), x, y, w, h, sx, sy, dx, dy);
        try {
            chart.drawBase(g);
        } finally {
            g.end();
        }
    }

    // Coordinates and scroll are physical pixels. Draw the visible portion and overlays into the host.
    public static void present(TimelineChart chart, int framebuffer, int x, int y, int w, int h, int scroll) {
        if (w <= 0 || h <= 0)
            return;
        scroll = Math.clamp(scroll, 0, Math.max(0, chart.pixelHeight() - h));
        long current = chart.prepare();
        GLChart g = painter();
        double sx = chart.pixelWidth() / (double) chart.width();
        double sy = chart.pixelHeight() / (double) chart.height();
        try {
            if (width != chart.pixelWidth() || height != chart.pixelHeight())
                allocate(chart.pixelWidth(), chart.pixelHeight());
            if (owner != chart || revision != current) {
                revision = -1;
                for (Tile tile : tiles) {
                    GL.glBindFramebuffer(GL.FRAMEBUFFER, tile.framebuffer);
                    drawBase(chart, 0, 0, tile.width, tile.height, sx, sy, -tile.x, -tile.y);
                }
                g.releaseUnusedCrops();
                owner = chart;
                revision = current;
            }
        } finally {
            GL.glBindFramebuffer(GL.FRAMEBUFFER, framebuffer);
        }

        // This is a pixel-for-pixel copy. Clip the blit to the visible rows before drawing the overlays.
        GL.glDisable(GL.SCISSOR_TEST);
        for (Tile tile : tiles) {
            int top = tile.y - scroll;
            int first = Math.max(top, 0);
            int last = Math.min(top + tile.height, h);
            int columns = Math.min(tile.width, w - tile.x);
            if (first >= last || columns <= 0)
                continue;
            GL.glBindFramebuffer(GL.READ_FRAMEBUFFER, tile.framebuffer);
            GL.glBlitFramebuffer(0, tile.height + top - last, columns, tile.height + top - first,
                    x + tile.x, y + h - last, x + tile.x + columns, y + h - first, GL.COLOR_BUFFER_BIT, GL.NEAREST);
        }
        GL.glBindFramebuffer(GL.READ_FRAMEBUFFER, framebuffer);
        g.begin(chart.theme(), x, y, w, h, sx, sy, 0, -scroll);
        try {
            chart.drawOverlay(g);
        } finally {
            g.end();
        }
    }

    public static void presentStrip(TimelineChart chart, int x, int y, int w, int h) {
        if (w <= 0 || h <= 0)
            return;
        GLChart g = painter();
        g.begin(chart.theme(), x, y, w, h, w / (double) Math.max(1, chart.width() - DrawConstants.GRAPH_LEFT_SPACE),
                h / (double) IntervalStrip.HEIGHT, 0, 0);
        try {
            chart.strip().draw(g);
        } finally {
            g.end();
        }
    }

    private GLTimeline() {}
}
