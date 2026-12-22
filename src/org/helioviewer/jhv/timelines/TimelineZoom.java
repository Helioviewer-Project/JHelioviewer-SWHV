package org.helioviewer.jhv.timelines;

import org.helioviewer.jhv.astronomy.Carrington;
import org.helioviewer.jhv.time.TimeUtils;

// Timeline zoom presets for DrawController.
public enum TimelineZoom {

    Custom("Custom", 0),
    All("Maximum interval", 0),
    Movie("Movie interval", 0),
    Year1("1 year", (long) (365.25 * TimeUtils.DAY_IN_MILLIS)),
    Month6("6 months", (long) (30.6001 * TimeUtils.DAY_IN_MILLIS * 6)),
    Month3("3 months", (long) (30.6001 * TimeUtils.DAY_IN_MILLIS * 3)),
    Carrington1("Carrington rotation", (long) (Carrington.CR_SYNODIC_MEAN * TimeUtils.DAY_IN_MILLIS)),
    Day7("7 days", TimeUtils.DAY_IN_MILLIS * 7),
    Day3("3 days", TimeUtils.DAY_IN_MILLIS * 3),
    Hour12("12 hours", 60 * 60 * 1000L * 12),
    Hour6("6 hours", 60 * 60 * 1000L * 6),
    Hour1("1 hour", 60 * 60 * 1000L);

    private static final TimelineZoom[] VALUES = values();

    private final String label;
    private final long spanMillis;

    TimelineZoom(String _label, long _spanMillis) {
        label = _label;
        spanMillis = _spanMillis;
    }

    public static String[] names() {
        String[] result = new String[VALUES.length];
        for (int i = 0; i < result.length; i++)
            result[i] = VALUES[i].label;
        return result;
    }

    public void apply() {
        if (this == All) {
            TimeAxis availableInterval = DrawController.availableAxis;
            // Into the future only as far as already shown
            long end = Math.clamp(System.currentTimeMillis(), DrawController.selectedAxis.end(), availableInterval.end());
            DrawController.setSelectedInterval(availableInterval.start(), end);
        } else if (spanMillis > 0) {
            long end = Math.min(DrawController.selectedAxis.end(), System.currentTimeMillis());
            DrawController.setSelectedInterval(end - spanMillis, end);
        }
        DrawController.setFollowMovie(this == Movie);
    }

    @Override
    public String toString() {
        return label;
    }

}
