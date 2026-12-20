package org.helioviewer.jhv.timelines.draw;

public record Rect(int x, int y, int width, int height) {

    public int right() {
        return x + width;
    }

    public int bottom() {
        return y + height;
    }

    public boolean contains(double px, double py) {
        return px >= x && py >= y && px < x + width && py < y + height;
    }

    public boolean contains(int rx, int ry, int rw, int rh) {
        return width > 0 && height > 0 && rw > 0 && rh > 0
                && rx >= x && ry >= y && rx + rw <= x + width && ry + rh <= y + height;
    }

}
