package org.helioviewer.jhv.time;

import java.time.OffsetDateTime;
import java.util.Arrays;

// State machine and UTC calendar grid for the 3-level date picker (days -> months -> 12-year span).
public final class CalendarModel {

    public static final int DAYS = 0;
    public static final int MONTHS = 1;
    public static final int YEARS = 2;

    private static final String[] WEEKDAYS = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
    private static final String[] MONTHS_SHORT = {"Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"};
    private static final String[] GRID_HEADER = {"0", "1", "2", "3"};

    private int mode = DAYS;
    private OffsetDateTime dateTime = TimeUtils.utc(System.currentTimeMillis());

    public int mode() {
        return mode;
    }

    public long getTime() {
        return dateTime.toInstant().toEpochMilli();
    }

    public void setTime(long milli) {
        dateTime = TimeUtils.utc(milli);
    }

    public void showToday() {
        mode = DAYS;
        dateTime = TimeUtils.utc(System.currentTimeMillis());
    }

    public void move(boolean forward) {
        int step = forward ? 1 : -1;
        dateTime = switch (mode) {
            case DAYS -> dateTime.plusMonths(step);
            case MONTHS -> dateTime.plusYears(step);
            default -> dateTime.plusYears(step * 10L);
        };
    }

    public void quickMove(boolean forward) {
        int step = forward ? 1 : -1;
        if (mode == DAYS)
            dateTime = dateTime.plusYears(step);
        else if (mode == MONTHS)
            dateTime = dateTime.plusYears(step * 10L);
    }

    public boolean widen() {
        if (mode == YEARS)
            return false;
        mode++;
        return true;
    }

    public String title() {
        int year = dateTime.getYear();
        return switch (mode) {
            case DAYS -> String.format("%04d %s", year, MONTHS_SHORT[dateTime.getMonthValue() - 1]);
            case MONTHS -> String.format("%04d", year);
            default -> (year - 6) + " - " + (year + 5);
        };
    }

    public int columns() {
        return mode == DAYS ? 7 : 4;
    }

    public int rows() {
        return mode == DAYS ? 6 : 3;
    }

    public String[] header() {
        return (mode == DAYS ? WEEKDAYS : GRID_HEADER).clone();
    }

    public String[] cells() {
        if (mode == DAYS) {
            String[] cells = new String[42];
            Arrays.fill(cells, "");
            int first = firstDayColumn();
            int days = dateTime.toLocalDate().lengthOfMonth();
            for (int day = 1; day <= days; day++)
                cells[first + day - 1] = Integer.toString(day);
            return cells;
        }
        if (mode == MONTHS)
            return MONTHS_SHORT.clone();
        String[] cells = new String[12];
        int base = dateTime.getYear() - 6;
        for (int i = 0; i < 12; i++)
            cells[i] = Integer.toString(base + i);
        return cells;
    }

    public int selectedIndex() {
        return switch (mode) {
            case DAYS -> firstDayColumn() + dateTime.getDayOfMonth() - 1;
            case MONTHS -> dateTime.getMonthValue() - 1;
            default -> 6;
        };
    }

    // Selects a flat row-major cell index. Returns true when a day was picked (caller should close and commit).
    public boolean select(int index) {
        if (mode == DAYS) {
            int day = index - firstDayColumn() + 1;
            if (day < 1 || day > dateTime.toLocalDate().lengthOfMonth())
                return false;
            dateTime = dateTime.withDayOfMonth(day);
            return true;
        }
        if (index < 0 || index >= 12)
            return false;
        if (mode == MONTHS) {
            dateTime = dateTime.withMonth(index + 1);
            mode = DAYS;
        } else {
            dateTime = dateTime.withYear(dateTime.getYear() - 6 + index);
            mode = MONTHS;
        }
        return false;
    }

    private int firstDayColumn() {
        return dateTime.withDayOfMonth(1).getDayOfWeek().getValue() % 7;
    }

}
