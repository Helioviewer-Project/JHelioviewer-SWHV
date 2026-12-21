package org.helioviewer.jhv.io;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.helioviewer.jhv.app.AppInit;

public final class TimeParserTest {

    private static final long ALT = -123456789L;
    // Monday 2026-12-21 02:30:00.400 UTC:
    // - In America/Los_Angeles (-08:00), local date is Sunday 2026-12-20.
    // - In UTC, date is Monday 2026-12-21.
    private static final Instant MON_EARLY = Instant.parse("2026-12-21T02:30:00.400Z");
    // Monday 2026-12-21 22:30:00.600 UTC:
    // - In Asia/Tokyo (+09:00), local date is Tuesday 2026-12-22.
    // - Rounding .600s goes up to :01.
    private static final Instant MON_LATE = Instant.parse("2026-12-21T22:30:00.600Z");

    public static void main(String[] args) throws Exception {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            testUtcAcrossNegativeOffset();
            testAnchorsAndTimeOfDay();
            testRelativeOffsets();
            testCompactOffsets();
            testCalendarAndWeekdays();
            testRounding();
            testRejections();
            testEndToEndWithSpice();

            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"));
            testUtcAcrossPositiveOffset();

            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            testConcurrency();
        } finally {
            TimeZone.setDefault(original);
        }
        System.out.println("PASS: UTC relative time parsing, SPICE integration, rejections and concurrency");
    }

    private static void testUtcAcrossNegativeOffset() {
        checkRel("now", MON_EARLY, "2026-12-21T02:30:00Z");
        checkRel("today", MON_EARLY, "2026-12-21T02:30:00Z");
        checkRel("yesterday", MON_EARLY, "2026-12-20T02:30:00Z");
        checkRel("tomorrow", MON_EARLY, "2026-12-22T02:30:00Z");
        checkRel("today at midnight", MON_EARLY, "2026-12-21T00:00:00Z");
        checkRel("yesterday at 12:00", MON_EARLY, "2026-12-20T12:00:00Z");
        checkRel("noon", MON_EARLY, "2026-12-21T12:00:00Z");
        checkRel("last monday", MON_EARLY, "2026-12-14T02:30:00Z");
        checkRel("last sunday", MON_EARLY, "2026-12-20T02:30:00Z");
        checkRel("this monday", MON_EARLY, "2026-12-21T02:30:00Z");
    }

    private static void testUtcAcrossPositiveOffset() {
        checkRel("today at midnight", MON_LATE, "2026-12-21T00:00:00Z");
        checkRel("yesterday at 12:00", MON_LATE, "2026-12-20T12:00:00Z");
        checkRel("tomorrow at 06:00", MON_LATE, "2026-12-22T06:00:00Z");
        checkRel("tonight", MON_LATE, "2026-12-21T20:00:00Z");
        checkRel("last monday", MON_LATE, "2026-12-14T22:30:01Z");
        checkRel("next tuesday", MON_LATE, "2026-12-22T22:30:01Z");
    }

    private static void testAnchorsAndTimeOfDay() {
        checkRel("tonight", MON_EARLY, "2026-12-21T20:00:00Z");
        checkRel("tonight at 9pm", MON_EARLY, "2026-12-21T21:00:00Z");
        checkRel("day before yesterday", MON_EARLY, "2026-12-19T02:30:00Z");
        checkRel("the day before yesterday at 08:15", MON_EARLY, "2026-12-19T08:15:00Z");
        checkRel("day after tomorrow", MON_EARLY, "2026-12-23T02:30:00Z");
        checkRel("the day after tomorrow at noon", MON_EARLY, "2026-12-23T12:00:00Z");

        checkRel("yesterday 14:30:45", MON_EARLY, "2026-12-20T14:30:45Z");
        checkRel("yesterday 6pm", MON_EARLY, "2026-12-20T18:00:00Z");
        checkRel("yesterday at 6:30 am", MON_EARLY, "2026-12-20T06:30:00Z");
        checkRel("yesterday at 12am", MON_EARLY, "2026-12-20T00:00:00Z");
        checkRel("yesterday at 12pm", MON_EARLY, "2026-12-20T12:00:00Z");
        checkRel("yesterday at 12:15am", MON_EARLY, "2026-12-20T00:15:00Z");
        checkRel("yesterday at 12:15pm", MON_EARLY, "2026-12-20T12:15:00Z");
        checkRel("yesterday at noon", MON_EARLY, "2026-12-20T12:00:00Z");

        // Standalone and leading time-of-day
        checkRel("midnight", MON_EARLY, "2026-12-21T00:00:00Z");
        checkRel("14:30", MON_EARLY, "2026-12-21T14:30:00Z");
        checkRel("8:05:09", MON_EARLY, "2026-12-21T08:05:09Z");
        checkRel("6pm", MON_EARLY, "2026-12-21T18:00:00Z");
        checkRel("12:30am", MON_EARLY, "2026-12-21T00:30:00Z");
        checkRel("12:30pm", MON_EARLY, "2026-12-21T12:30:00Z");
        checkRel("noon yesterday", MON_EARLY, "2026-12-20T12:00:00Z");
        checkRel("12:00 on last monday", MON_EARLY, "2026-12-14T12:00:00Z");
        checkRel("6pm tomorrow", MON_EARLY, "2026-12-22T18:00:00Z");

        // Case-insensitivity, commas, and UTC/GMT/Z suffixes
        checkRel("YESTERDAY, AT 12:00 UTC", MON_EARLY, "2026-12-20T12:00:00Z");
        checkRel("today 14:30 GMT", MON_EARLY, "2026-12-21T14:30:00Z");
        checkRel("yesterday 12:00z", MON_EARLY, "2026-12-20T12:00:00Z");
        checkRel("14:30Z", MON_EARLY, "2026-12-21T14:30:00Z");
        checkRel("now utc", MON_EARLY, "2026-12-21T02:30:00Z");
    }

    private static void testRelativeOffsets() {
        // Word numbers & articles
        checkRel("one year ago", MON_EARLY, "2025-12-21T02:30:00Z");
        checkRel("two weeks ago", MON_EARLY, "2026-12-07T02:30:00Z");
        checkRel("sixty minutes ago", MON_EARLY, "2026-12-21T01:30:00Z");
        checkRel("twenty four hours ago", MON_EARLY, "2026-12-20T02:30:00Z");
        checkRel("twenty-four hours ago", MON_EARLY, "2026-12-20T02:30:00Z");
        checkRel("ninety-nine minutes ago", MON_EARLY, "2026-12-21T00:51:00Z");
        checkRel("one hundred and twenty minutes ago", MON_EARLY, "2026-12-21T00:30:00Z");
        checkRel("a hundred minutes ago", MON_EARLY, "2026-12-21T00:50:00Z");
        checkRel("a hundred and a half minutes ago", MON_EARLY, "2026-12-21T00:49:30Z");
        checkRel("zero hours ago", MON_EARLY, "2026-12-21T02:30:00Z");
        checkRel("a day ago", MON_EARLY, "2026-12-20T02:30:00Z");
        checkRel("an hour ago", MON_EARLY, "2026-12-21T01:30:00Z");
        checkRel("a minute ago", MON_EARLY, "2026-12-21T02:29:00Z");
        checkRel("a second ago", MON_EARLY, "2026-12-21T02:29:59Z");
        checkRel("a couple of hours ago", MON_EARLY, "2026-12-21T00:30:00Z");
        checkRel("a couple days ago", MON_EARLY, "2026-12-19T02:30:00Z");

        // Fractions & decimals
        checkRel("half an hour ago", MON_EARLY, "2026-12-21T02:00:00Z");
        checkRel("a half hour ago", MON_EARLY, "2026-12-21T02:00:00Z");
        checkRel("a half of an hour ago", MON_EARLY, "2026-12-21T02:00:00Z");
        checkRel("half a day ago", MON_EARLY, "2026-12-20T14:30:00Z");
        checkRel("quarter of an hour ago", MON_EARLY, "2026-12-21T02:15:00Z");
        checkRel("a quarter hour ago", MON_EARLY, "2026-12-21T02:15:00Z");
        checkRel("one and a half hours ago", MON_EARLY, "2026-12-21T01:00:00Z");
        checkRel("an hour and a half ago", MON_EARLY, "2026-12-21T01:00:00Z");
        checkRel("a day and a half ago", MON_EARLY, "2026-12-19T14:30:00Z");
        checkRel("two hours and a half ago", MON_EARLY, "2026-12-21T00:00:00Z");
        checkRel("1 year and a half ago", MON_EARLY, "2025-06-21T02:30:00Z");
        checkRel("1 day and a half hour ago", MON_EARLY, "2026-12-20T02:00:00Z");
        checkRel("2 and a half days ago", MON_EARLY, "2026-12-18T14:30:00Z");
        checkRel("1.5 hours ago", MON_EARLY, "2026-12-21T01:00:00Z");
        checkRel("0.5 years ago", MON_EARLY, "2026-06-21T02:30:00Z");
        checkRel("1.5 years ago", MON_EARLY, "2025-06-21T02:30:00Z");
        checkRel("0.25 years ago", MON_EARLY, "2026-09-21T02:30:00Z");

        // Compound durations & directions
        checkRel("2 hours and 30 minutes ago", MON_EARLY, "2026-12-21T00:00:00Z");
        checkRel("1 day, 2 hours and 30 minutes ago", MON_EARLY, "2026-12-20T00:00:00Z");
        checkRel("2h30m ago", MON_EARLY, "2026-12-21T00:00:00Z");
        checkRel("1w 2d ago", MON_EARLY, "2026-12-12T02:30:00Z");
        checkRel("1 day and 1 and a half hours ago", MON_EARLY, "2026-12-20T01:00:00Z");
        checkRel("30 minutes earlier", MON_EARLY, "2026-12-21T02:00:00Z");
        checkRel("2 hours before now", MON_EARLY, "2026-12-21T00:30:00Z");
        checkRel("3 days from now", MON_EARLY, "2026-12-24T02:30:00Z");
        checkRel("2 hours later", MON_EARLY, "2026-12-21T04:30:00Z");
        checkRel("1 week hence", MON_EARLY, "2026-12-28T02:30:00Z");
        checkRel("4 hours ahead", MON_EARLY, "2026-12-21T06:30:00Z");
        checkRel("in 2 hours", MON_EARLY, "2026-12-21T04:30:00Z");
        checkRel("in 1 hour and 15 minutes", MON_EARLY, "2026-12-21T03:45:00Z");
        checkRel("in half an hour", MON_EARLY, "2026-12-21T03:00:00Z");

        // Date-unit duration + time-of-day
        checkRel("2 days ago at 12:00", MON_EARLY, "2026-12-19T12:00:00Z");
        checkRel("one week ago at noon", MON_EARLY, "2026-12-14T12:00:00Z");
        checkRel("3 days from now at 06:00", MON_EARLY, "2026-12-24T06:00:00Z");

        // Relative to anchors
        checkRel("2 hours before yesterday", MON_EARLY, "2026-12-20T00:30:00Z");
        checkRel("3 days before today", MON_EARLY, "2026-12-18T02:30:00Z");
        checkRel("1 hour before yesterday at 12:00", MON_EARLY, "2026-12-20T11:00:00Z");
        checkRel("2 hours after today at midnight", MON_EARLY, "2026-12-21T02:00:00Z");
        checkRel("30 minutes after noon", MON_EARLY, "2026-12-21T12:30:00Z");
        checkRel("2 hours before midnight", MON_EARLY, "2026-12-20T22:00:00Z");
        checkRel("1 week before last monday", MON_EARLY, "2026-12-07T02:30:00Z");
        checkRel("2 hours before the day before yesterday", MON_EARLY, "2026-12-19T00:30:00Z");
    }

    private static void testCompactOffsets() {
        checkRel("-2h", MON_EARLY, "2026-12-21T00:30:00Z");
        checkRel("-3d", MON_EARLY, "2026-12-18T02:30:00Z");
        checkRel("+30m", MON_EARLY, "2026-12-21T03:00:00Z");
        checkRel("-1w2d", MON_EARLY, "2026-12-12T02:30:00Z");
        checkRel("-2h30m", MON_EARLY, "2026-12-21T00:00:00Z");
        checkRel("-1.5h", MON_EARLY, "2026-12-21T01:00:00Z");
        checkRel("+2 hours", MON_EARLY, "2026-12-21T04:30:00Z");
        checkRel("-1y6mo", MON_EARLY, "2025-06-21T02:30:00Z");
        checkRel("-0h", MON_EARLY, "2026-12-21T02:30:00Z");
    }

    private static void testCalendarAndWeekdays() {
        checkRel("last day", MON_EARLY, "2026-12-20T02:30:00Z");
        checkRel("next day", MON_EARLY, "2026-12-22T02:30:00Z");
        checkRel("last week", MON_EARLY, "2026-12-14T02:30:00Z");
        checkRel("next week", MON_EARLY, "2026-12-28T02:30:00Z");
        checkRel("this week", MON_EARLY, "2026-12-21T02:30:00Z");
        checkRel("last month", MON_EARLY, "2026-11-21T02:30:00Z");
        checkRel("next month", MON_EARLY, "2027-01-21T02:30:00Z");
        checkRel("last year", MON_EARLY, "2025-12-21T02:30:00Z");
        checkRel("next year", MON_EARLY, "2027-12-21T02:30:00Z");
        checkRel("last hour", MON_EARLY, "2026-12-21T01:30:00Z");
        checkRel("next hour", MON_EARLY, "2026-12-21T03:30:00Z");
        checkRel("last week at 00:00", MON_EARLY, "2026-12-14T00:00:00Z");
        checkRel("last month at noon", MON_EARLY, "2026-11-21T12:00:00Z");

        checkRel("past 24 hours", MON_EARLY, "2026-12-20T02:30:00Z");
        checkRel("last 2 weeks", MON_EARLY, "2026-12-07T02:30:00Z");
        checkRel("previous 3 days", MON_EARLY, "2026-12-18T02:30:00Z");
        checkRel("prev 6h", MON_EARLY, "2026-12-20T20:30:00Z");
        checkRel("next 3 days", MON_EARLY, "2026-12-24T02:30:00Z");
        checkRel("coming 2 hours", MON_EARLY, "2026-12-21T04:30:00Z");
        checkRel("following 1 week", MON_EARLY, "2026-12-28T02:30:00Z");

        checkRel("last mon", MON_EARLY, "2026-12-14T02:30:00Z");
        checkRel("next monday", MON_EARLY, "2026-12-28T02:30:00Z");
        checkRel("next friday at 18:00", MON_EARLY, "2026-12-25T18:00:00Z");
        checkRel("this tuesday", MON_EARLY, "2026-12-22T02:30:00Z");
        checkRel("this sun", MON_EARLY, "2026-12-27T02:30:00Z");

        // Month-end and leap-year clamping in UTC
        Instant mar31 = Instant.parse("2024-03-31T10:00:00Z");
        checkRel("last month", mar31, "2024-02-29T10:00:00Z");
        Instant feb29 = Instant.parse("2024-02-29T10:00:00Z");
        checkRel("last year", feb29, "2023-02-28T10:00:00Z");
        checkRel("next year", feb29, "2025-02-28T10:00:00Z");
    }

    private static void testRounding() {
        checkRel("now", Instant.parse("2026-12-21T15:21:49.499Z"), "2026-12-21T15:21:49Z");
        checkRel("now", Instant.parse("2026-12-21T15:21:49.500Z"), "2026-12-21T15:21:50Z");
        checkRel("0.5 seconds ago", Instant.parse("2026-12-21T15:21:49.600Z"), "2026-12-21T15:21:49Z");
        // Negative (pre-1970) epoch rounding
        checkRel("now", Instant.parse("1969-12-31T23:59:59.499Z"), "1969-12-31T23:59:59Z");
        checkRel("now", Instant.parse("1969-12-31T23:59:59.500Z"), "1970-01-01T00:00:00Z");
    }

    private static void testRejections() {
        String[] invalid = {
                "", "   ",
                "sun", "sat", "mon", "42", "2 hours", "ago", "in", "last", "-", "+", "utc", "z",
                "yesterday est", "12:00 pst", "12:00 utc utc",
                "2024-13-45", "2024/02/30", "24:00", "12:60", "12:5", "0am", "13pm",
                "1. hours ago", "1.2.3 hours ago", "1e5 hours ago", "2-3 hours ago", "foo-bar", "foo-", "--2h",
                "now at 12:00", "12:00 on now", "last hour at 12:00", "2 hours ago at 12:00",
                "yesterday at", "12:00 on", "1 hour and ago", "1 hour and",
                "yesterday 2 hours", "before yesterday", "day before after tomorrow",
                "0.5 months ago", "1 month and a half ago", "0.7 years ago", "one hundred and hours ago", "twenty twelve hours ago",
                "999999999999 years ago", "1000000000 years ago", "1000001 seconds ago"
        };
        for (String input : invalid) {
            Long got = TimeParser.parseRelative(input, MON_EARLY);
            check(got == null, "expected rejection for \"" + input + "\", got " + (got == null ? "null" : Instant.ofEpochMilli(got)));
        }
        check(TimeParser.optParse(null, ALT) == ALT, "null returns alt");
        check(TimeParser.optParse("   ", ALT) == ALT, "blank returns alt");
    }

    private static void testEndToEndWithSpice() throws Exception {
        AppInit.loadSpice();
        check(TimeParser.optParse("2024-05-08T12:00:00", ALT) == Instant.parse("2024-05-08T12:00:00Z").toEpochMilli(), "SPICE ISO datetime");
        check(TimeParser.optParse("2024-05-08", ALT) == Instant.parse("2024-05-08T00:00:00Z").toEpochMilli(), "SPICE ISO date");
        check(TimeParser.optParse("2024-129T12:00:00", ALT) == Instant.parse("2024-05-08T12:00:00Z").toEpochMilli(), "SPICE DOY");
        check(TimeParser.optParse("2024 May 08 14:30:00", ALT) == Instant.parse("2024-05-08T14:30:00Z").toEpochMilli(), "SPICE calendar");

        long before = System.currentTimeMillis();
        long yesterday = TimeParser.optParse("yesterday", ALT);
        long sixtyMinAgo = TimeParser.optParse("sixty minutes ago", ALT);
        long compact = TimeParser.optParse("-2h", ALT);
        long after = System.currentTimeMillis();
        check(yesterday != ALT && Math.abs(yesterday - (before - 86_400_000L)) <= (after - before) + 2000L, "optParse yesterday");
        check(sixtyMinAgo != ALT && Math.abs(sixtyMinAgo - (before - 3_600_000L)) <= (after - before) + 2000L, "optParse sixty minutes ago");
        check(compact != ALT && Math.abs(compact - (before - 7_200_000L)) <= (after - before) + 2000L, "optParse -2h");
        check(TimeParser.optParse("not a valid date at all", ALT) == ALT, "optParse garbage returns alt");
    }

    private static void testConcurrency() throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<Void>> futures = new ArrayList<>();
            long expected = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli();
            for (int t = 0; t < 8; t++) {
                Callable<Void> task = () -> {
                    for (int i = 0; i < 2000; i++) {
                        Long got = TimeParser.parseRelative("yesterday at 12:00 UTC", MON_EARLY);
                        if (got == null || got != expected)
                            throw new AssertionError("concurrent mismatch: " + got);
                        Long compound = TimeParser.parseRelative("2 hours and 30 minutes ago", MON_EARLY);
                        if (compound == null || compound != Instant.parse("2026-12-21T00:00:00Z").toEpochMilli())
                            throw new AssertionError("concurrent compound mismatch");
                    }
                    return null;
                };
                futures.add(pool.submit(task));
            }
            for (Future<Void> f : futures)
                f.get();
        }
    }

    private static void checkRel(String input, Instant now, String expectedIso) {
        long expected = Instant.parse(expectedIso).toEpochMilli();
        Long got = TimeParser.parseRelative(input, now);
        check(got != null && got == expected, "input=\"" + input + "\" at " + now + ": expected " + expectedIso + ", got " + (got == null ? "null" : Instant.ofEpochMilli(got)));
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
