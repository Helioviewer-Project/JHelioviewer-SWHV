package org.helioviewer.jhv.time;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import org.helioviewer.jhv.astronomy.Spice;

import org.ocpsoft.prettytime.nlp.PrettyTimeParser;

public final class TimeUtils {

    private static final DateTimeFormatter milliFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS");
    public static final DateTimeFormatter sqlTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final ZoneId localZone = resolveLocalZone();
    private static final DateTimeFormatter fileFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss.SSS").withZone(localZone); //! local time
    private static final DateTimeFormatter logFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(localZone); //! local time

    private static final class PrettyHolder {
        // Use the no-arg constructor: PrettyTimeParser(TimeZone) skips word-number translations, and AppInit sets UTC default.
        static final PrettyTimeParser PARSER = new PrettyTimeParser();
    }

    private TimeUtils() {}

    private static ZoneId resolveLocalZone() {
        String tz = System.getProperty("user.timezone");
        return tz == null || tz.isBlank() ? ZoneOffset.UTC : ZoneId.of(tz);
    }

    public static final long DAY_IN_MILLIS = 86400000;
    public static final long MINUTE_IN_MILLIS = 60000;

    public static final JHVTime START = new JHVTime(floorSec(System.currentTimeMillis()));
    public static final JHVTime MINIMAL_TIME = new JHVTime("1990-01-01T00:00:00");
    public static final JHVTime MAXIMAL_TIME = new JHVTime("2050-01-01T00:00:00");
    public static final JHVTime J2000 = new JHVTime("2000-01-01T12:00:00");

    private static final double MAX_FRAMES = 96;
    private static final int MIN_DEF_CADENCE = 60;

    public static int defaultCadence(long start, long end) {
        return (int) Math.max(MIN_DEF_CADENCE, (end - start) / MAX_FRAMES / 1000);
    }

    public static long floorSec(long milli) {
        return Math.floorDiv(milli, 1000L) * 1000L;
    }

    private static long roundSec(long milli) {
        return Math.floorDiv(milli + 500L, 1000L) * 1000L;
    }

    public static long ceilSec(long milli) {
        return Math.ceilDiv(milli, 1000L) * 1000L;
    }

    public static long floorDay(long milli) {
        return Math.floorDiv(milli, DAY_IN_MILLIS) * DAY_IN_MILLIS;
    }

    public static OffsetDateTime utc(long milli) {
        return Instant.ofEpochMilli(milli).atOffset(ZoneOffset.UTC);
    }

    public static String format(DateTimeFormatter formatter, long milli) {
        return formatter.format(utc(milli));
    }

    public static String format(long milli) { // always three digits milli
        return format(milliFormatter, milli);
    }

    public static String formatShort(long milli) { // without trailing zeros milli
        return format(DateTimeFormatter.ISO_LOCAL_DATE_TIME, milli);
    }

    public static String formatDate(long milli) {
        return format(DateTimeFormatter.ISO_LOCAL_DATE, milli);
    }

    public static String formatTime(long milli) {
        return format(DateTimeFormatter.ISO_LOCAL_TIME, milli);
    }

    public static String formatZ(long milli) {
        return format(DateTimeFormatter.ISO_INSTANT, milli);
    }

    public static String formatFilename(long milli) { //! local time
        return fileFormatter.format(Instant.ofEpochMilli(milli));
    }

    public static String formatLog(long milli) { //! local time
        return logFormatter.format(Instant.ofEpochMilli(milli));
    }

    public static long parse(DateTimeFormatter formatter, String date) {
        return LocalDateTime.parse(date, formatter).toInstant(ZoneOffset.UTC).toEpochMilli();
    }

    public static long parse(String date) {
        try {
            return LocalDateTime.parse(date, DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException e) { // for Angelos
            if (date.indexOf(' ') < 0)
                throw e;
            return LocalDateTime.parse(date.replace(' ', 'T'), DateTimeFormatter.ISO_LOCAL_DATE_TIME).toInstant(ZoneOffset.UTC).toEpochMilli();
        }
    }

    public static long parseDate(String date) {
        return LocalDate.parse(date, DateTimeFormatter.ISO_LOCAL_DATE).toEpochDay() * DAY_IN_MILLIS;
    }

    public static long optParse(String date, long alt) {
        if (date == null || date.isBlank())
            return alt;

        String spice = Spice.timeParse2UTC(date);
        if (spice != null) { // understood by SPICE, may still fail Java parser
            try {
                return parse(spice);
            } catch (Exception e) {
                return alt;
            }
        }
        // try NLP
        try {
            return roundSec(PrettyHolder.PARSER.parse(date).getFirst().getTime());
        } catch (Exception e) {
            return alt;
        }
    }

}
