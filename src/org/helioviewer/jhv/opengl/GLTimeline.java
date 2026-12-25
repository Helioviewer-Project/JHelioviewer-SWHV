package org.helioviewer.jhv.opengl;

import java.util.ArrayList;

import org.helioviewer.jhv.timelines.DrawConstants;
import org.helioviewer.jhv.timelines.IntervalStrip;
import org.helioviewer.jhv.timelines.TimelineChart;

// The display cache belongs to the current renderer. Movie frames use only the painter.
public final class GLTimeline {
    private record Tile(int x, int y, GLRenderTarget target) {}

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
        clearTiles();
        try {
            int limit = GL.maxRenderbufferSize;
            for (int y = 0; y < h; y += limit) {
                for (int x = 0; x < w; x += limit) {
                    int tw = Math.min(w - x, limit), th = Math.min(h - y, limit);
                    tiles.add(new Tile(x, y, new GLRenderTarget(tw, th, 0, false)));
                }
            }
            width = w;
            height = h;
        } catch (RuntimeException | Error failure) {
            clearTiles();
            throw failure;
        }
    }

    private static void clearTiles() {
        try {
            for (Tile tile : tiles)
                tile.target.dispose();
        } finally {
            tiles.clear();
            owner = null;
            width = height = 0;
            revision = -1;
        }
    }

    public static void releaseTiles() {
        clearTiles();
        if (painter != null)
            painter.releaseCrops();
    }

    public static void dispose() {
        GLChart current = painter;
        painter = null;
        try {
            clearTiles();
        } finally {
            if (current != null)
                current.dispose();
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
        GLChart g = painter();
        long current = chart.prepareForDisplay(g, owner == chart ? revision : -1);
        double sx = chart.pixelWidth() / (double) chart.width();
        double sy = chart.pixelHeight() / (double) chart.height();
        try {
            if (width != chart.pixelWidth() || height != chart.pixelHeight())
                allocate(chart.pixelWidth(), chart.pixelHeight());
            if (owner != chart || revision != current) {
                revision = -1;
                for (Tile tile : tiles) {
                    tile.target.bind();
                    drawBase(chart, 0, 0, tile.target.width, tile.target.height, sx, sy, -tile.x, -tile.y);
                }
                g.releaseUnusedCrops();
                owner = chart;
                revision = current;
            }
        } finally {
            GL.glBindFramebuffer(GL.FRAMEBUFFER, framebuffer);
        }

        g.begin(chart.theme(), x, y, w, h, sx, sy, 0, -scroll);
        try {
            // The chart scissor clips partial tiles at the viewport edges.
            for (Tile tile : tiles) {
                GLRenderTarget target = tile.target;
                int top = tile.y - scroll;
                if (top < h && top + target.height > 0 && tile.x < w)
                    target.blit(framebuffer, x + tile.x, y + h - top - target.height, target.width, target.height);
            }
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
