package org.helioviewer.jhv.opengl;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.nio.ByteBuffer;
import java.util.HashMap;

import org.helioviewer.jhv.layers.swek.SWEKIconImages;

import org.lwjgl.stb.STBImageResize;

// Pack white premultiplied text masks and event icons into one bounded texture.
// Only individual labels are rasterized on the CPU. Color is supplied at draw time.
final class ChartAtlas {
    private record Label(String text, Font font, double sx, double sy, boolean vertical, boolean outline) {}
    private record Icon(SWEKIconImages.Pixels pixels, int width, int height) {}
    private record Region(int x, int y, int width, int height, int left, int top) {}

    private final GLChart chart;
    private final HashMap<Object, Region> regions = new HashMap<>();
    private final int size = Math.min(2048, GL.maxTextureSize);
    private final int texture;
    private int x;
    private int y;
    private int rowHeight;

    ChartAtlas(GLChart _chart) {
        chart = _chart;
        texture = GLChart.texture();
        GL.glTexImage2D(GL.TEXTURE_2D, 0, GL.RGBA8, size, size, 0, GL.RGBA, GL.UNSIGNED_BYTE, null);
    }

    void delete() {
        GL.glDeleteTexture(texture);
    }

    void label(String text, FontMetrics metrics, double sx, double sy, int px, int py, boolean vertical, boolean outline) {
        Label key = new Label(text, metrics.getFont(), sx, sy, vertical, outline);
        Region region = regions.get(key);
        if (region == null) {
            int pad = (int) Math.ceil(3 * Math.max(sx, sy));
            int w = (int) Math.ceil(metrics.stringWidth(text) * (vertical ? sy : sx)) + 2 * pad;
            int h = (int) Math.ceil(metrics.getHeight() * (vertical ? sx : sy)) + 2 * pad;
            int width = Math.min(size, vertical ? h : w);
            int height = Math.min(size, vertical ? w : h);
            int left = vertical ? pad + (int) Math.round(metrics.getAscent() * sx) : pad;
            int top = vertical ? height - pad : pad + (int) Math.round(metrics.getAscent() * sy);
            BufferedImage mask = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
            Graphics2D g = mask.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setColor(Color.WHITE);
                g.setFont(key.font);
                g.translate(left, top);
                g.scale(sx, sy);
                if (vertical)
                    g.rotate(-Math.PI / 2);
                if (outline) {
                    g.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(key.font.createGlyphVector(g.getFontRenderContext(), text).getOutline());
                } else {
                    g.drawString(text, 0, 0);
                }
            } finally {
                g.dispose();
            }
            ByteBuffer data = chart.scratch(width * height * 4);
            // Premultiplied white has R == G == B == A, so the RGBA upload is byte-order independent.
            data.asIntBuffer().put(((DataBufferInt) mask.getRaster().getDataBuffer()).getData());
            region = add(key, width, height, left, top, data);
        }
        draw(region, px - region.left, py - region.top, region.width, region.height, chart.getColor());
    }

    void icon(SWEKIconImages.Pixels icon, int px, int py, int width, int height) {
        if (width <= 0 || height <= 0)
            return;
        int w = Math.min(width, size), h = Math.min(height, size);
        Icon key = new Icon(icon, w, h);
        Region region = regions.get(key);
        if (region == null) {
            // Box-filter the premultiplied icon once per device size, including on headless hosts.
            int bytes = icon.rgba().length;
            ByteBuffer storage = chart.scratch(bytes + 4 * w * h);
            ByteBuffer input = storage.slice(0, bytes).put(icon.rgba()).flip();
            ByteBuffer output = storage.slice(bytes, 4 * w * h);
            if (STBImageResize.stbir_resize(input, icon.width(), icon.height(), 0, output, w, h, 0,
                    STBImageResize.STBIR_RGBA_PM, STBImageResize.STBIR_TYPE_UINT8,
                    STBImageResize.STBIR_EDGE_CLAMP, STBImageResize.STBIR_FILTER_BOX) == null)
                throw new GLException("Cannot resize timeline icon");
            region = add(key, w, h, 0, 0, output);
        }
        draw(region, px, py, width, height, Color.WHITE);
    }

    private Region add(Object key, int w, int h, int left, int top, ByteBuffer data) {
        if (x + w > size) {
            x = 0;
            y += rowHeight;
            rowHeight = 0;
        }
        if (y + h > size) {
            chart.flush();
            regions.clear();
            x = y = rowHeight = 0;
        }
        GL.glActiveTexture(GL.TEXTURE0);
        GL.glBindTexture(GL.TEXTURE_2D, texture);
        GL.glTexSubImage2D(GL.TEXTURE_2D, 0, x, y, w, h, GL.RGBA, GL.UNSIGNED_BYTE, data);
        Region region = new Region(x, y, w, h, left, top);
        regions.put(key, region);
        x += w;
        rowHeight = Math.max(rowHeight, h);
        return region;
    }

    private void draw(Region r, int px, int py, int width, int height, Color color) {
        chart.image(texture, px, py, px + width, py + height, r.x / (float) size, r.y / (float) size,
                (r.x + r.width) / (float) size, (r.y + r.height) / (float) size, color);
    }
}
