package org.helioviewer.jhv.io;

// Edits and tracks the sampling unit and value of ImageRequestSettings. UI-thread confined.
public final class SamplingModel {

    public enum Unit {
        Sec("sec", 1), Min("min", 60), Hours("hours", 3600), Days("days", 86400), Frames("frames", 0), All("all", 0);

        private final String label;
        private final int seconds;

        Unit(String _label, int _seconds) {
            label = _label;
            seconds = _seconds;
        }

        public int maximum() {
            return this == Frames ? FRAME_COUNT_MAX : CADENCE_MAX;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public static final int CADENCE_MAX = 10000;
    public static final int FRAME_COUNT_MAX = 1000;

    private static final Unit[] UNITS = Unit.values();

    private final ImageRequestSettings settings;
    private Unit unit = Unit.Sec;
    private int value = 1;

    public SamplingModel(ImageRequestSettings _settings) {
        settings = _settings;
        apply(settings.sampling());
    }

    public Unit unit() { return unit; }
    public int unitIndex() { return unit.ordinal(); }
    public int value() { return value; }
    public int maximum() { return unit.maximum(); }

    public ImageRequestSettings.Sampling current() {
        return switch (unit) {
            case Frames -> new ImageRequestSettings.FrameCount(value);
            case All -> new ImageRequestSettings.All();
            default -> new ImageRequestSettings.TimeStep(value * unit.seconds);
        };
    }

    // Updates unit and value from the settings, keeping the chosen unit when it already shows the sampling.
    public boolean apply(ImageRequestSettings.Sampling sampling) {
        if (sampling.equals(current()))
            return false;
        switch (sampling) {
            case ImageRequestSettings.TimeStep step -> applyCadence(step.seconds());
            case ImageRequestSettings.All ignored -> unit = Unit.All;
            case ImageRequestSettings.FrameCount count -> {
                unit = Unit.Frames;
                value = Math.clamp(count.frames(), 1, unit.maximum());
            }
        }
        return true;
    }

    private void applyCadence(int cadence) {
        for (Unit candidate : new Unit[]{Unit.Days, Unit.Hours, Unit.Min}) {
            if (cadence % candidate.seconds == 0) {
                unit = candidate;
                value = Math.clamp(cadence / candidate.seconds, 1, unit.maximum());
                return;
            }
        }
        unit = Unit.Sec;
        value = Math.clamp(cadence, 1, unit.maximum());
    }

    // Lowers the value before pushing, so every setting stays in range.
    public boolean chooseUnit(int index) {
        if (index < 0 || index >= UNITS.length)
            return false;
        return chooseUnit(UNITS[index]);
    }

    public boolean chooseUnit(Unit next) {
        unit = next;
        value = Math.min(value, unit.maximum());
        settings.setSampling(current());
        return true;
    }

    public boolean setValue(int next) {
        if (next < 1 || next > unit.maximum())
            return false;
        value = next;
        settings.setSampling(current());
        return true;
    }

    public boolean step(int delta) {
        return setValue(value + delta);
    }

}
