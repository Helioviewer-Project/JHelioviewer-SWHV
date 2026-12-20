package org.helioviewer.jhv.timelines;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Stroke;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.timelines.draw.ChartGraphics;
import org.helioviewer.jhv.timelines.draw.Rect;

// Offline geometry tests can inspect chart operations independently of the GL implementation.
public final class ReferenceChart implements ChartGraphics {
    private static final Font FONT = new Font("SansSerif", Font.PLAIN, 12);
    public static final Theme THEME = new Theme(Color.GRAY.getRGB(), Color.BLACK.getRGB(), Color.DARK_GRAY.getRGB(), Color.WHITE.getRGB(),
            Color.WHITE.getRGB(), Color.GRAY.getRGB(), Color.WHITE.getRGB());
    private final Graphics2D g;

    public ReferenceChart(Graphics2D graphics) {
        g = graphics;
    }

    @Override public Theme theme() { return THEME; }
    @Override public double scaleX() { return g.getTransform().getScaleX(); }
    @Override public double scaleY() { return g.getTransform().getScaleY(); }
    @Override
    public void setClip(@Nullable Rect r) {
        if (r == null)
            g.setClip(null);
        else
            g.setClip(r.x(), r.y(), r.width(), r.height());
    }
    @Override public void setColor(int argb) { g.setColor(new Color(argb, true)); }
    @Override public void setFont(TextStyle style) { g.setFont(style == TextStyle.BOLD ? FONT.deriveFont(Font.BOLD) : FONT); }
    @Override public int stringWidth(String text) { return g.getFontMetrics().stringWidth(text); }
    @Override public int ascent() { return g.getFontMetrics().getAscent(); }
    @Override public int descent() { return g.getFontMetrics().getDescent(); }
    @Override public int drawString(String text, int x, int y) { g.drawString(text, x, y); return stringWidth(text); }
    @Override public void fillRect(int x, int y, int w, int h) { g.fillRect(x, y, w, h); }
    @Override public void setLineWidth(float width) { g.setStroke(new BasicStroke(width)); }
    @Override public void drawLine(int x0, int y0, int x1, int y1) { g.drawLine(x0, y0, x1, y1); }
    @Override public void drawCircle(int x, int y, int d) { g.drawOval(x - d / 2, y - d / 2, d, d); }
    @Override public void icon(String name, int x, int y, int size) { throw new AssertionError(name); }

    @Override
    public void verticalLabel(String text, int x, int y) {
        AffineTransform transform = g.getTransform();
        g.rotate(-Math.PI / 2, x, y);
        g.drawString(text, x, y);
        g.setTransform(transform);
    }

    @Override
    public void outlinedLabel(String text, int x, int y) {
        g.draw(g.getFont().createGlyphVector(g.getFontRenderContext(), text).getOutline(x, y));
    }

    @Override
    public void trace(int x0, int y0, int x1, int y1) {
        AffineTransform t = g.getTransform();
        Stroke stroke = g.getStroke();
        g.setStroke(new BasicStroke(1));
        g.setTransform(new AffineTransform());
        int[] x = {(int) Math.floor(t.getTranslateX() + t.getScaleX() * x0 + .5),
                (int) Math.floor(t.getTranslateX() + t.getScaleX() * x1 + .5)};
        int[] y = {(int) Math.floor(t.getTranslateY() + t.getScaleY() * y0 + .5),
                (int) Math.floor(t.getTranslateY() + t.getScaleY() * y1 + .5)};
        g.drawPolyline(x, y, 2);
        g.setTransform(t);
        g.setStroke(stroke);
    }

    @Override
    public void radio(byte[] samples, int w, int h, LUT palette, int x0, int y0, int x1, int y1) {
        ByteBuffer rgba = palette.rgba();
        int entries = rgba.remaining() / 4;
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int index = Math.min((int) ((samples[y * w + x] & 0xff) / 255. * entries), entries - 1);
                int offset = index * 4;
                int argb = (rgba.get(offset + 3) & 0xff) << 24 | (rgba.get(offset) & 0xff) << 16
                        | (rgba.get(offset + 1) & 0xff) << 8 | (rgba.get(offset + 2) & 0xff);
                image.setRGB(x, y, argb);
            }
        }
        g.drawImage(image, x0, y0, x1, y1, 0, 0, w, h, null);
    }

    @Override
    public void slice(int x0, int y0, float[][] columns, int[] bins) {
        BufferedImage image = new BufferedImage(columns.length, bins.length, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < columns.length; x++) {
            float[] values = columns[x];
            if (values == null)
                continue;
            for (int y = 0; y < bins.length; y++) {
                if (bins[y] >= 0 && !Float.isNaN(values[bins[y]])) {
                    float shade = Math.clamp(values[bins[y]], 0f, 1f);
                    int gray = Math.round(Float.float16ToFloat(Float.floatToFloat16(shade)) * 255);
                    image.setRGB(x, y, 0xff000000 | gray * 0x010101);
                }
            }
        }
        // Each entry in the source grid is already one device pixel.
        AffineTransform t = g.getTransform();
        int left = (int) Math.round(t.getTranslateX() + t.getScaleX() * x0);
        int top = (int) Math.round(t.getTranslateY() + t.getScaleY() * y0);
        g.setTransform(new AffineTransform());
        g.drawImage(image, left, top, null);
        g.setTransform(t);
    }
}
