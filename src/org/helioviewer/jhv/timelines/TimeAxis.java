package org.helioviewer.jhv.timelines;

import org.helioviewer.jhv.time.TimeUtils;

public final class TimeAxis {

    private long start;
    private long end;

    public TimeAxis(long _start, long _end) {
        set(_start, _end);
    }

    public long start() {
        return start;
    }

    public long end() {
        return end;
    }

    public Mapper mapper(Rect area) {
        return mapper(area.x(), area.width());
    }

    public Mapper mapper(int x0, int width) {
        return new Mapper(start, end, x0, width);
    }

    void move(int w, double pixelDistance) {
        long diff = (long) ((end - start) / (double) w * pixelDistance);
        move(diff);
    }

    // Stops at the bounds, keeping the length of the interval
    void move(long diff) {
        long shift = Math.clamp(diff, TimeUtils.MINIMAL_TIME.milli - start, TimeUtils.MAXIMAL_TIME.milli - end);
        start += shift;
        end += shift;
    }

    // Stops at one minute, and at the present unless the interval already reaches past it
    void zoom(int x0, int w, int x, double factor) {
        long now = System.currentTimeMillis();
        long limit = end > now ? TimeUtils.MAXIMAL_TIME.milli : now;
        long length = end - start;
        double change = Math.max(length / (double) w * factor, TimeUtils.MINUTE_IN_MILLIS - length);
        double ratio = (x - x0) / (double) w;
        start -= (long) (change * ratio);
        end = Math.min(end + (long) (change * (1. - ratio)), limit);
        adaptBounds();
    }

    void set(long _start, long _end) {
        start = _start;
        end = _end;
        adaptBounds();
    }

    private void adaptBounds() {
        start = Math.clamp(start, TimeUtils.MINIMAL_TIME.milli, TimeUtils.MAXIMAL_TIME.milli - TimeUtils.MINUTE_IN_MILLIS);
        end = Math.clamp(end, start + TimeUtils.MINUTE_IN_MILLIS, TimeUtils.MAXIMAL_TIME.milli);
    }

    public record Mapper(long start, long end, int x0, int width) {
        public int toPixel(long value) {
            return (int) Math.floor((double) width / (end - start) * (value - start) + x0);
        }

        public long toValue(int pixel) {
            return (long) (start + (end - start) / (double) width * (pixel - x0));
        }
    }

}
