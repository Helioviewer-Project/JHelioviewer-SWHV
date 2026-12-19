package org.helioviewer.jhv.time;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.TimeZone;

public final class CalendarModelTest {

    public static void main(String[] args) {
        TimeZone original = TimeZone.getDefault();
        // Verify UTC semantics even when the JVM default timezone is non-UTC.
        TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
        try {
            testDayGridAndEmptyCells();
            testMonthEndAndLeapYearClamping();
            testDrillDownAndQuickMove();
            testShowToday();
        } finally {
            TimeZone.setDefault(original);
        }
        System.out.println("PASS: UTC calendar grid, month-end and leap-year clamping, drill-down, quickMove and showToday");
    }

    private static void testDayGridAndEmptyCells() {
        CalendarModel model = new CalendarModel();
        // 2024-03-01 is a Friday (col 5); March 2024 spans 6 calendar rows (day 31 at row 5, col 0 -> index 35).
        long start = Instant.parse("2024-03-15T12:34:56.789Z").toEpochMilli();
        model.setTime(start);
        check(model.mode() == CalendarModel.DAYS, "initial mode is DAYS");
        check(model.columns() == 7 && model.rows() == 6, "DAYS grid is 6x7");
        check("2024 Mar".equals(model.title()), "title: " + model.title());
        check(List.of(model.header()).equals(List.of("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")), "weekday headers");
        String[] cells = model.cells();
        check(cells.length == 42, "42 day cells");
        check("".equals(cells[0]) && "".equals(cells[4]), "leading empty cells before Friday");
        check("1".equals(cells[5]), "Mar 1 at col 5");
        check("31".equals(cells[35]), "Mar 31 at row 5, col 0");
        check("".equals(cells[36]) && "".equals(cells[41]), "trailing empty cells");
        check(model.selectedIndex() == 5 + 15 - 1, "selected index for Mar 15");

        // Empty cells and out-of-range indices are rejected without changing time.
        check(!model.select(0) && !model.select(36) && !model.select(-1) && !model.select(42), "empty/invalid cells rejected");
        check(model.getTime() == start, "rejected clicks preserve time");

        // Picking Mar 31 preserves sub-day time-of-day (12:34:56.789Z).
        check(model.select(35), "day click returns true");
        check(model.getTime() == Instant.parse("2024-03-31T12:34:56.789Z").toEpochMilli(), "sub-day UTC time preserved");

        // 2024-09-01 is a Sunday (col 0).
        model.setTime(Instant.parse("2024-09-01T00:00:00Z").toEpochMilli());
        String[] sep = model.cells();
        check("1".equals(sep[0]) && "30".equals(sep[29]) && "".equals(sep[30]), "Sunday-first month layout");
        check(model.selectedIndex() == 0, "Sep 1 selected at 0");
    }

    private static void testMonthEndAndLeapYearClamping() {
        CalendarModel model = new CalendarModel();
        model.setTime(Instant.parse("2024-01-31T23:59:59Z").toEpochMilli());
        model.move(true);
        check(model.getTime() == Instant.parse("2024-02-29T23:59:59Z").toEpochMilli(), "Jan 31 + 1 month clamps to leap Feb 29");
        model.quickMove(true);
        check(model.getTime() == Instant.parse("2025-02-28T23:59:59Z").toEpochMilli(), "Feb 29 + 1 year clamps to Feb 28");
        model.move(false);
        check(model.getTime() == Instant.parse("2025-01-28T23:59:59Z").toEpochMilli(), "Feb 28 - 1 month -> Jan 28");

        // Selecting Feb from Jan 31 in MONTHS mode clamps to Feb 28 in a non-leap year.
        model.setTime(Instant.parse("2025-01-31T08:15:00Z").toEpochMilli());
        check(model.widen() && model.mode() == CalendarModel.MONTHS, "widen to MONTHS");
        check(!model.select(1), "month click drills down to DAYS");
        check(model.mode() == CalendarModel.DAYS, "drilled back to DAYS");
        check(model.getTime() == Instant.parse("2025-02-28T08:15:00Z").toEpochMilli(), "MONTHS pick clamps Jan 31 to Feb 28");
    }

    private static void testDrillDownAndQuickMove() {
        CalendarModel model = new CalendarModel();
        model.setTime(Instant.parse("2024-02-29T06:00:00Z").toEpochMilli());
        check(model.widen() && model.mode() == CalendarModel.MONTHS, "DAYS -> MONTHS");
        check("2024".equals(model.title()), "MONTHS title");
        check(model.columns() == 4 && model.rows() == 3 && model.selectedIndex() == 1, "MONTHS 3x4 grid with Feb selected");
        check(Arrays.asList(model.cells()).equals(List.of("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")), "month names");

        // Quick-move in MONTHS jumps 10 years.
        model.quickMove(true);
        check("2034".equals(model.title()), "MONTHS quickMove +10 years");
        model.quickMove(false);
        check("2024".equals(model.title()), "MONTHS quickMove -10 years");

        check(model.widen() && model.mode() == CalendarModel.YEARS, "MONTHS -> YEARS");
        check(!model.widen(), "YEARS does not widen further");
        check("2018 - 2029".equals(model.title()), "YEARS title: " + model.title());
        check(model.selectedIndex() == 6 && "2024".equals(model.cells()[6]), "YEARS centers current year at index 6");

        // quickMove is a no-op in YEARS; move jumps 10 years.
        long before = model.getTime();
        model.quickMove(true);
        check(model.getTime() == before, "YEARS quickMove is no-op");
        model.move(true);
        check("2028 - 2039".equals(model.title()), "YEARS move +10");
        model.move(false);
        check("2018 - 2029".equals(model.title()), "YEARS move -10");

        // Picking 2025 (index 7) drills to MONTHS and clamps Feb 29 -> Feb 28.
        model.setTime(Instant.parse("2024-02-29T06:00:00Z").toEpochMilli());
        check(!model.select(7), "YEARS pick drills to MONTHS");
        check(model.mode() == CalendarModel.MONTHS, "now in MONTHS");
        check(model.getTime() == Instant.parse("2025-02-28T06:00:00Z").toEpochMilli(), "YEARS pick clamps Feb 29 to Feb 28");
    }

    private static void testShowToday() {
        CalendarModel model = new CalendarModel();
        model.widen();
        model.widen();
        check(model.mode() == CalendarModel.YEARS, "in YEARS");
        long before = System.currentTimeMillis();
        model.showToday();
        long after = System.currentTimeMillis();
        check(model.mode() == CalendarModel.DAYS, "showToday resets to DAYS");
        check(model.getTime() >= before && model.getTime() <= after, "showToday sets current UTC instant");
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
