package org.helioviewer.jhv.io;

import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Future;

import org.helioviewer.jhv.astronomy.Carrington;
import org.helioviewer.jhv.time.TimeUtils;

// Request and catalog time interval state: interval bounds, shift steps, Carrington rotations and Proba-3 orbits.
// UI-thread confined.
public final class TimeSelector {

    public interface Listener {
        // Runs on every setTime.
        void timeSelectionChanged(long start, long end);
    }

    public static final String[] MODES = {"Interval", "Carrington rotation", "Proba-3 orbit"};
    public static final String[] SHIFT_UNITS = {"Day", "Week", "Rotation"};
    public static final int INTERVAL = 0, CARRINGTON = 1, ORBIT = 2;

    public record Range(String name, long start, long end) {
        public String tooltip() {
            return TimeUtils.format(start) + " - " + TimeUtils.format(end);
        }

        @Override
        public String toString() {
            return name;
        }
    }

    // The last start only ends the rotation before it.
    private static final List<Range> carringtons = carringtonRanges();

    private static List<Range> carringtonRanges() {
        long[] starts = Carrington.CR_start;
        ArrayList<Range> ranges = new ArrayList<>(starts.length - 1);
        for (int i = 0; i < starts.length - 1; i++)
            ranges.add(new Range(Integer.toString(i + Carrington.CR_MINIMAL), starts[i], starts[i + 1]));
        return List.copyOf(ranges);
    }

    private final Listener listener;
    private final Runnable changed; // asynchronous view changes: the orbits arrived
    private long start;
    private long end;
    private int mode = INTERVAL;
    private List<Range> orbits = List.of();
    private int orbit = -1; // the orbit selection survives mode changes, as its combo model
    private int range = -1; // the selected range of the current mode
    private Future<List<Proba3Orbits.Orbit>> orbitsRequest;

    public TimeSelector(Listener _listener, Runnable _changed) {
        listener = _listener;
        changed = _changed;
        long milli = TimeUtils.START.milli;
        start = milli - 2 * TimeUtils.DAY_IN_MILLIS;
        end = milli;
    }

    public long start() { return start; }
    public long end() { return end; }
    public String startText() { return TimeUtils.formatShort(start); }
    public String endText() { return TimeUtils.formatShort(end); }
    public int mode() { return mode; }
    public int range() { return range; }

    public List<Range> ranges() {
        return mode == ORBIT ? orbits : mode == CARRINGTON ? carringtons : List.of();
    }

    public String[] rangeNames() {
        List<Range> list = ranges();
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++)
            names[i] = list.get(i).name();
        return names;
    }

    // The range list renderer's item tooltips.
    public String[] rangeTips() {
        List<Range> list = ranges();
        String[] tips = new String[list.size()];
        for (int i = 0; i < tips.length; i++)
            tips[i] = list.get(i).tooltip();
        return tips;
    }

    public String rangeStartText() { return range < 0 ? "" : TimeUtils.formatShort(TimeUtils.floorSec(ranges().get(range).start())); }
    public String rangeEndText() { return range < 0 ? "" : TimeUtils.formatShort(TimeUtils.floorSec(ranges().get(range).end())); }

    // TimeField.setTime: out-of-range times keep the field.
    private static long accept(long time, long previous) {
        return time >= TimeUtils.MINIMAL_TIME.milli && time <= TimeUtils.MAXIMAL_TIME.milli ? TimeUtils.floorSec(time) : previous;
    }

    // TimeField.commitTime: an unchanged field notifies nobody.
    public void commit(boolean first, String text) {
        long previous = first ? start : end;
        long time = accept(TimeParser.optParse(text, previous), previous);
        if (time != previous)
            setTime(first ? time : start, first ? end : time);
    }

    // The parts of a TimeUtils.formatShort text, which the wheel steps.
    private static final ChronoUnit[] PARTS = {ChronoUnit.YEARS, ChronoUnit.MONTHS, ChronoUnit.DAYS,
            ChronoUnit.HOURS, ChronoUnit.MINUTES, ChronoUnit.SECONDS};

    public static long step(long time, int part, int steps) {
        return TimeUtils.utc(time).plus(steps, PARTS[part]).toInstant().toEpochMilli();
    }

    public void shift(int direction, int unit) {
        long step = switch (unit) {
            case 1 -> 7 * TimeUtils.DAY_IN_MILLIS;
            case 2 -> Math.round(Carrington.CR_SYNODIC_MEAN * TimeUtils.DAY_IN_MILLIS);
            default -> TimeUtils.DAY_IN_MILLIS;
        };
        setTime(start + direction * step, end + direction * step);
    }

    // Start is authoritative; another interval than the selected range falls back to Interval.
    public void setTime(long first, long last) {
        start = accept(first, start);
        end = accept(Math.max(first, last), end);
        if (mode != INTERVAL && !(range >= 0 && TimeUtils.floorSec(ranges().get(range).start()) == start
                && TimeUtils.floorSec(ranges().get(range).end()) == end))
            mode(INTERVAL);
        listener.timeSelectionChanged(start, end);
    }

    public void mode(int value) {
        if (value < 0 || value >= MODES.length)
            return;
        mode = value;
        if (mode == CARRINGTON) {
            int index = 0;
            while (index + 1 < carringtons.size() && carringtons.get(index + 1).start() <= start)
                index++;
            selectRange(index);
        } else if (mode == ORBIT) {
            selectRange(orbit);
            if (orbits.isEmpty() && (orbitsRequest == null || orbitsRequest.isDone()))
                orbitsRequest = Proba3Orbits.submitLoad(this::setOrbits);
        } else
            range = -1;
    }

    // JComboBox.setSelectedItem fires even when the item is already selected.
    public void selectRange(int index) {
        List<Range> list = ranges();
        if (index < 0 || index >= list.size()) {
            range = -1;
            return;
        }
        range = index;
        if (mode == ORBIT)
            orbit = index;
        Range r = list.get(index);
        setTime(r.start(), r.end());
    }

    // Carrington rotations are listed oldest first, orbits newest first.
    public void stepRange(int later) {
        int count = ranges().size();
        if (count != 0)
            selectRange(Math.clamp(range + (mode == CARRINGTON ? later : -later), 0, count - 1));
    }

    private void setOrbits(List<Proba3Orbits.Orbit> list) {
        ArrayList<Range> ranges = new ArrayList<>(list.size());
        for (Proba3Orbits.Orbit o : list)
            ranges.add(new Range(Integer.toString(o.id()), o.start(), o.end()));
        ranges.sort(Comparator.comparingLong(Range::start).reversed());
        orbits = List.copyOf(ranges);
        orbit = orbits.isEmpty() ? -1 : 0;
        if (mode == ORBIT)
            selectRange(orbit);
        changed.run();
    }

}
