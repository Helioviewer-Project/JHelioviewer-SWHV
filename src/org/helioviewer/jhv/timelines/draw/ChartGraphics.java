package org.helioviewer.jhv.timelines.draw;

import java.awt.Color;
import java.awt.Rectangle;

import javax.annotation.Nullable;

import org.helioviewer.jhv.image.lut.LUT;

// Logical coordinates, origin at the top left. Traces are always one device pixel wide.
public interface ChartGraphics {
    enum TextStyle { REGULAR, BOLD, ICONS }

    record Theme(Color panel, Color background, Color ticks, Color label, Color text, Color box, Color movieLine) {}

    Theme theme();
    double scaleX();
    double scaleY();
    void setClip(@Nullable Rectangle area);
    void setColor(Color color);
    Color getColor();
    void setFont(TextStyle style);
    int stringWidth(String text);
    int ascent();
    int descent();
    default int lineHeight() { return ascent() + descent(); }
    // Returns the logical advance for the next run of colored text.
    int drawString(String text, int x, int baseline);
    void verticalLabel(String text, int x, int baseline);
    void outlinedLabel(String text, int x, int baseline);
    void icon(String name, int x, int y, int size);

    void fillRect(int x, int y, int width, int height);
    void setLineWidth(float width);
    void drawLine(int x0, int y0, int x1, int y1);
    void drawCircle(int x, int y, int diameter);
    void trace(int x0, int y0, int x1, int y1);

    void radio(byte[] samples, int width, int height, LUT palette, int x0, int y0, int x1, int y1);
    void slice(Rectangle area, float[][] columns, int[] bins);
}
