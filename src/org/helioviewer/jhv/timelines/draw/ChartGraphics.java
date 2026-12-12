package org.helioviewer.jhv.timelines.draw;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Rectangle;
import java.awt.image.IndexColorModel;

import javax.annotation.Nullable;

// Logical coordinates, origin at the top left. Traces are always one device pixel wide.
public interface ChartGraphics {
    record Theme(Color panel, Color background, Color ticks, Color label, Color text, Color box,
                 Color movieLine, Font font, Font bold) {}

    Theme theme();
    double scaleX();
    double scaleY();
    void setClip(@Nullable Rectangle area);
    void setColor(Color color);
    Color getColor();
    void setFont(Font font);
    FontMetrics getFontMetrics();
    void drawString(String text, int x, int baseline);
    void verticalLabel(String text, int x, int baseline);
    void outlinedLabel(String text, int x, int baseline);
    void icon(String name, int x, int y, int size);

    void fillRect(int x, int y, int width, int height);
    void setLineWidth(float width);
    void drawLine(int x0, int y0, int x1, int y1);
    void drawCircle(int x, int y, int diameter);
    void trace(int x0, int y0, int x1, int y1);

    void radio(byte[] samples, int width, int height, IndexColorModel palette, int x0, int y0, int x1, int y1);
    void slice(Rectangle area, float[][] columns, int[] bins);
}
