package org.helioviewer.jhv.io;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.Spice;
import org.helioviewer.jhv.time.TimeUtils;

public final class TimeParser {

    private static final double MAX_QUANTITY = 1_000_000.0;
    private static final LocalTime TONIGHT_TIME = LocalTime.of(20, 0);

    private TimeParser() {}

    private static long roundSec(long milli) {
        return Math.floorDiv(milli + 500L, 1000L) * 1000L;
    }

    public static long optParse(String date, long alt) {
        if (date == null || date.isBlank())
            return alt;

        Long relative = parseRelative(date, Instant.now());
        if (relative != null)
            return relative;

        String spice = Spice.timeParse2UTC(date);
        if (spice != null) { // understood by SPICE, may still fail Java parser
            try {
                return TimeUtils.parse(spice);
            } catch (Exception e) {
                return alt;
            }
        }
        return alt;
    }

    // All relative expressions are evaluated strictly in UTC.
    @Nullable
    static Long parseRelative(String date, Instant now) {
        List<String> tokens = tokenize(date);
        if (tokens == null || tokens.isEmpty())
            return null;
        try {
            OffsetDateTime base = now.atOffset(ZoneOffset.UTC);
            OffsetDateTime parsed = parseExpression(new Cursor(tokens), base);
            return parsed == null ? null : roundSec(parsed.toInstant().toEpochMilli());
        } catch (DateTimeException | ArithmeticException e) {
            return null;
        }
    }

    @Nullable
    private static List<String> tokenize(String input) {
        String s = input.trim().toLowerCase();
        int len = s.length();
        if (len == 0)
            return null;

        List<String> tokens = new ArrayList<>();
        int i = 0;
        if (s.charAt(0) == '+' || s.charAt(0) == '-') {
            tokens.add(s.substring(0, 1));
            i = 1;
        }

        while (i < len) {
            char ch = s.charAt(i);
            if (Character.isWhitespace(ch) || ch == ',') {
                i++;
                continue;
            }
            if (ch >= '0' && ch <= '9') {
                int start = i;
                i++;
                while (i < len) {
                    char c = s.charAt(i);
                    if ((c >= '0' && c <= '9') || c == '.' || c == ':' || c == '-')
                        i++;
                    else
                        break;
                }
                tokens.add(s.substring(start, i));
                continue;
            }
            if (ch >= 'a' && ch <= 'z') {
                int start = i;
                i++;
                while (i < len && s.charAt(i) >= 'a' && s.charAt(i) <= 'z')
                    i++;
                tokens.add(s.substring(start, i));
                if (i < len && s.charAt(i) == '-') {
                    if (i + 1 < len && s.charAt(i + 1) >= 'a' && s.charAt(i + 1) <= 'z')
                        i++; // hyphenated word like "twenty-four"
                    else
                        return null;
                }
                continue;
            }
            return null;
        }

        if (tokens.size() > 1) {
            String last = tokens.getLast();
            if ("utc".equals(last) || "gmt".equals(last) || "z".equals(last))
                tokens.removeLast();
        }
        return tokens;
    }

    @Nullable
    private static OffsetDateTime parseExpression(Cursor c, OffsetDateTime base) {
        if (!c.hasNext())
            return null;

        String first = c.peek();
        // Signed compact/relative offset: -2h, +30m, -1w2d, -2 hours
        if ("-".equals(first) || "+".equals(first)) {
            int sign = "-".equals(first) ? -1 : 1;
            c.next();
            List<Term> terms = parseDuration(c);
            return terms != null && c.done() ? applyDuration(base, terms, sign) : null;
        }

        // "in <duration>"
        if ("in".equals(first)) {
            c.next();
            List<Term> terms = parseDuration(c);
            return terms != null && c.done() ? applyDuration(base, terms, 1) : null;
        }

        // "last|past|previous|prev|next|coming|following <duration>" (e.g., "past 24 hours", "last 2 weeks")
        int mod = parseDirectionModifier(first);
        if (mod != 0) {
            int saved = c.pos;
            c.next();
            List<Term> terms = parseDuration(c);
            if (terms != null && c.done())
                return applyDuration(base, terms, mod);
            c.pos = saved;
        }

        // "<duration> ago|earlier|later|hence|ahead|from now" or "<duration> before|after <anchor>"
        int saved = c.pos;
        List<Term> terms = parseDuration(c);
        if (terms != null && c.hasNext()) {
            String dir = c.next();
            int sign = 0;
            if ("ago".equals(dir) || "earlier".equals(dir)) {
                sign = -1;
            } else if ("later".equals(dir) || "hence".equals(dir) || "ahead".equals(dir)) {
                sign = 1;
            } else if ("from".equals(dir) && c.consume("now")) {
                sign = 1;
            } else if ("before".equals(dir) || "after".equals(dir)) {
                int relSign = "before".equals(dir) ? -1 : 1;
                OffsetDateTime anchor = parseAnchorExpr(c, base);
                if (anchor != null && c.done())
                    return applyDuration(anchor, terms, relSign);
                return null;
            }
            if (sign != 0) {
                OffsetDateTime shifted = applyDuration(base, terms, sign);
                if (shifted == null)
                    return null;
                if (c.done())
                    return shifted;
                if (isDateDuration(terms)) {
                    c.consume("at");
                    LocalTime time = parseTimeOfDay(c);
                    if (time != null && c.done())
                        return shifted.with(time);
                }
                return null;
            }
        }
        c.pos = saved;

        return parseAnchorExpr(c, base);
    }

    @Nullable
    private static OffsetDateTime parseAnchorExpr(Cursor c, OffsetDateTime base) {
        int saved = c.pos;
        LocalTime leadingTime = parseTimeOfDay(c);
        if (leadingTime != null) {
            if (c.done())
                return base.with(leadingTime);
            c.consume("on");
            Anchor anchor = parseAnchor(c, base);
            if (anchor != null && anchor.allowsTime && c.done())
                return anchor.dt.with(leadingTime);
        }
        c.pos = saved;

        Anchor anchor = parseAnchor(c, base);
        if (anchor == null)
            return null;
        if (c.done())
            return anchor.dt;
        if (anchor.allowsTime) {
            c.consume("at");
            LocalTime time = parseTimeOfDay(c);
            if (time != null && c.done())
                return anchor.dt.with(time);
        }
        return null;
    }

    @Nullable
    private static Anchor parseAnchor(Cursor c, OffsetDateTime base) {
        if (!c.hasNext())
            return null;

        int saved = c.pos;
        String word = c.next();
        switch (word) {
            case "now" -> { return new Anchor(base, false); }
            case "today" -> { return new Anchor(base, true); }
            case "yesterday" -> { return new Anchor(base.minusDays(1), true); }
            case "tomorrow" -> { return new Anchor(base.plusDays(1), true); }
            case "tonight" -> { return new Anchor(base.with(TONIGHT_TIME), true); }
            case "the" -> {
                if (c.consume("day"))
                    return parseDayBeforeAfter(c, base, saved);
            }
            case "day" -> {
                return parseDayBeforeAfter(c, base, saved);
            }
            case "this" -> {
                if (c.hasNext()) {
                    String target = c.next();
                    DayOfWeek dow = parseWeekday(target);
                    if (dow != null)
                        return new Anchor(base.with(TemporalAdjusters.nextOrSame(dow)), true);
                    Unit unit = parseUnit(target);
                    if (unit != null)
                        return new Anchor(base, unit.isDateUnit());
                }
            }
            default -> {
                int mod = parseDirectionModifier(word);
                if (mod != 0 && c.hasNext()) {
                    String target = c.next();
                    DayOfWeek dow = parseWeekday(target);
                    if (dow != null) {
                        OffsetDateTime shifted = mod < 0
                                ? base.with(TemporalAdjusters.previous(dow))
                                : base.with(TemporalAdjusters.next(dow));
                        return new Anchor(shifted, true);
                    }
                    Unit unit = parseUnit(target);
                    if (unit != null) {
                        OffsetDateTime shifted = applyTerm(base, new Term(1.0, unit), mod);
                        if (shifted != null)
                            return new Anchor(shifted, unit.isDateUnit());
                    }
                }
            }
        }
        c.pos = saved;
        return null;
    }

    @Nullable
    private static Anchor parseDayBeforeAfter(Cursor c, OffsetDateTime base, int saved) {
        if (c.consume("before")) {
            if (c.consume("yesterday"))
                return new Anchor(base.minusDays(2), true);
        } else if (c.consume("after")) {
            if (c.consume("tomorrow"))
                return new Anchor(base.plusDays(2), true);
        }
        c.pos = saved;
        return null;
    }

    @Nullable
    private static LocalTime parseTimeOfDay(Cursor c) {
        if (!c.hasNext())
            return null;

        int saved = c.pos;
        String tok = c.next();
        if ("noon".equals(tok))
            return LocalTime.NOON;
        if ("midnight".equals(tok))
            return LocalTime.MIDNIGHT;

        if (tok.isEmpty() || tok.charAt(0) < '0' || tok.charAt(0) > '9') {
            c.pos = saved;
            return null;
        }

        int hour;
        int minute = 0;
        int second = 0;
        boolean hasColon = tok.indexOf(':') >= 0;
        if (hasColon) {
            String[] parts = tok.split(":", -1);
            if (parts.length != 2 && parts.length != 3) {
                c.pos = saved;
                return null;
            }
            hour = parseDigits(parts[0], 1, 2);
            minute = parseDigits(parts[1], 2, 2);
            second = parts.length == 3 ? parseDigits(parts[2], 2, 2) : 0;
            if (hour < 0 || minute < 0 || second < 0) {
                c.pos = saved;
                return null;
            }
        } else {
            hour = parseDigits(tok, 1, 2);
            if (hour < 0) {
                c.pos = saved;
                return null;
            }
        }

        boolean hasAm = c.consume("am");
        boolean hasPm = !hasAm && c.consume("pm");
        if (hasAm || hasPm) {
            if (hour < 1 || hour > 12 || minute > 59 || second > 59) {
                c.pos = saved;
                return null;
            }
            int h24 = hasAm ? (hour == 12 ? 0 : hour) : (hour == 12 ? 12 : hour + 12);
            return LocalTime.of(h24, minute, second);
        }

        if (!hasColon || hour > 23 || minute > 59 || second > 59) {
            c.pos = saved;
            return null;
        }
        return LocalTime.of(hour, minute, second);
    }

    private static int parseDigits(String s, int minLen, int maxLen) {
        int len = s.length();
        if (len < minLen || len > maxLen)
            return -1;
        int value = 0;
        for (int i = 0; i < len; i++) {
            char ch = s.charAt(i);
            if (ch < '0' || ch > '9')
                return -1;
            value = value * 10 + (ch - '0');
        }
        return value;
    }

    @Nullable
    private static List<Term> parseDuration(Cursor c) {
        int saved = c.pos;
        Term first = parseTerm(c);
        if (first == null) {
            c.pos = saved;
            return null;
        }
        List<Term> terms = new ArrayList<>();
        terms.add(first);
        while (c.hasNext()) {
            int before = c.pos;
            boolean hadAnd = c.consume("and");
            Term next = parseTerm(c);
            if (next != null) {
                terms.add(next);
            } else {
                if (hadAnd) {
                    c.pos = saved;
                    return null;
                }
                c.pos = before;
                break;
            }
        }
        return terms;
    }

    @Nullable
    private static Term parseTerm(Cursor c) {
        int saved = c.pos;
        double qty = parseQuantity(c);
        if (qty < 0 || !c.hasNext()) {
            c.pos = saved;
            return null;
        }
        Unit unit = parseUnit(c.next());
        if (unit == null) {
            c.pos = saved;
            return null;
        }
        // Support trailing "and a half" (e.g., "an hour and a half ago") unless it starts a new term ("1 day and a half hour ago").
        if (qty == (long) qty) {
            int afterUnit = c.pos;
            if (consumeAndAHalf(c)) {
                if (c.hasNext() && parseUnit(c.peek()) != null) {
                    c.pos = afterUnit;
                } else if (qty + 0.5 <= MAX_QUANTITY) {
                    qty += 0.5;
                } else {
                    c.pos = saved;
                    return null;
                }
            }
        }
        return new Term(qty, unit);
    }

    private static double parseQuantity(Cursor c) {
        if (!c.hasNext())
            return -1;

        int saved = c.pos;
        String tok = c.next();
        char ch = tok.charAt(0);
        if (ch >= '0' && ch <= '9') {
            double v = parseNumeric(tok);
            if (v < 0) {
                c.pos = saved;
                return -1;
            }
            if (tok.indexOf('.') < 0 && consumeAndAHalf(c)) {
                if (v + 0.5 > MAX_QUANTITY) {
                    c.pos = saved;
                    return -1;
                }
                v += 0.5;
            }
            return v;
        }

        if ("a".equals(tok) || "an".equals(tok)) {
            if (c.consume("half")) {
                consumeOfArticle(c);
                return 0.5;
            }
            if (c.consume("quarter")) {
                consumeOfArticle(c);
                return 0.25;
            }
            if (c.consume("couple")) {
                c.consume("of");
                return 2.0;
            }
            if (c.consume("hundred")) {
                double v = 100.0 + parseHundredRemainder(c);
                if (consumeAndAHalf(c))
                    v += 0.5;
                return v;
            }
            return 1.0;
        }

        if ("half".equals(tok)) {
            consumeOfArticle(c);
            return 0.5;
        }
        if ("quarter".equals(tok)) {
            consumeOfArticle(c);
            return 0.25;
        }

        c.pos = saved;
        int w = parseWordNumber(c);
        if (w < 0)
            return -1;
        double v = w;
        if (consumeAndAHalf(c))
            v += 0.5;
        return v;
    }

    private static double parseNumeric(String tok) {
        int dots = 0;
        for (int i = 0; i < tok.length(); i++) {
            char ch = tok.charAt(i);
            if (ch == '.') {
                dots++;
                if (dots > 1 || i == 0 || i == tok.length() - 1)
                    return -1;
            } else if (ch < '0' || ch > '9') {
                return -1;
            }
        }
        try {
            double v = Double.parseDouble(tok);
            return Double.isFinite(v) && v >= 0 && v <= MAX_QUANTITY ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void consumeOfArticle(Cursor c) {
        c.consume("of");
        if (!c.consume("a"))
            c.consume("an");
    }

    private static boolean consumeAndAHalf(Cursor c) {
        int saved = c.pos;
        if (c.consume("and") && (c.consume("a") || c.consume("an")) && c.consume("half"))
            return true;
        c.pos = saved;
        return false;
    }

    private static int parseWordNumber(Cursor c) {
        if (!c.hasNext())
            return -1;
        if (c.consume("zero"))
            return 0;
        int value = parseUnderHundred(c);
        if (value > 0 && value < 20 && c.consume("hundred"))
            return value * 100 + parseHundredRemainder(c);
        return value;
    }

    private static int parseHundredRemainder(Cursor c) {
        int saved = c.pos;
        c.consume("and");
        int rem = parseUnderHundred(c);
        if (rem > 0)
            return rem;
        c.pos = saved;
        return 0;
    }

    private static int parseUnderHundred(Cursor c) {
        if (!c.hasNext())
            return -1;
        int saved = c.pos;
        String first = c.next();
        int small = parseSmallWord(first);
        if (small > 0)
            return small;
        int tens = parseTensWord(first);
        if (tens > 0) {
            if (c.hasNext()) {
                int ones = parseOnesWord(c.peek());
                if (ones > 0) {
                    c.next();
                    return tens + ones;
                }
            }
            return tens;
        }
        c.pos = saved;
        return -1;
    }

    private static int parseOnesWord(String w) {
        return switch (w) {
            case "one" -> 1;
            case "two" -> 2;
            case "three" -> 3;
            case "four" -> 4;
            case "five" -> 5;
            case "six" -> 6;
            case "seven" -> 7;
            case "eight" -> 8;
            case "nine" -> 9;
            default -> -1;
        };
    }

    private static int parseSmallWord(String w) {
        int ones = parseOnesWord(w);
        if (ones > 0)
            return ones;
        return switch (w) {
            case "ten" -> 10;
            case "eleven" -> 11;
            case "twelve" -> 12;
            case "thirteen" -> 13;
            case "fourteen" -> 14;
            case "fifteen" -> 15;
            case "sixteen" -> 16;
            case "seventeen" -> 17;
            case "eighteen" -> 18;
            case "nineteen" -> 19;
            default -> -1;
        };
    }

    private static int parseTensWord(String w) {
        return switch (w) {
            case "twenty" -> 20;
            case "thirty" -> 30;
            case "forty" -> 40;
            case "fifty" -> 50;
            case "sixty" -> 60;
            case "seventy" -> 70;
            case "eighty" -> 80;
            case "ninety" -> 90;
            default -> -1;
        };
    }

    private static int parseDirectionModifier(String w) {
        return switch (w) {
            case "last", "past", "previous", "prev" -> -1;
            case "next", "coming", "following" -> 1;
            default -> 0;
        };
    }

    @Nullable
    private static DayOfWeek parseWeekday(String w) {
        return switch (w) {
            case "monday", "mon" -> DayOfWeek.MONDAY;
            case "tuesday", "tue", "tues" -> DayOfWeek.TUESDAY;
            case "wednesday", "wed" -> DayOfWeek.WEDNESDAY;
            case "thursday", "thu", "thur", "thurs" -> DayOfWeek.THURSDAY;
            case "friday", "fri" -> DayOfWeek.FRIDAY;
            case "saturday", "sat" -> DayOfWeek.SATURDAY;
            case "sunday", "sun" -> DayOfWeek.SUNDAY;
            default -> null;
        };
    }

    @Nullable
    private static Unit parseUnit(String w) {
        return switch (w) {
            case "s", "sec", "secs", "second", "seconds" -> Unit.SECOND;
            case "m", "min", "mins", "minute", "minutes" -> Unit.MINUTE;
            case "h", "hr", "hrs", "hour", "hours" -> Unit.HOUR;
            case "d", "day", "days" -> Unit.DAY;
            case "w", "wk", "wks", "week", "weeks" -> Unit.WEEK;
            case "mo", "mos", "month", "months" -> Unit.MONTH;
            case "y", "yr", "yrs", "year", "years" -> Unit.YEAR;
            default -> null;
        };
    }

    private static boolean isDateDuration(List<Term> terms) {
        for (Term term : terms) {
            if (!term.unit.isDateUnit())
                return false;
        }
        return true;
    }

    @Nullable
    private static OffsetDateTime applyDuration(OffsetDateTime dt, List<Term> terms, int sign) {
        OffsetDateTime result = dt;
        for (Term term : terms) {
            result = applyTerm(result, term, sign);
            if (result == null)
                return null;
        }
        return result;
    }

    @Nullable
    private static OffsetDateTime applyTerm(OffsetDateTime dt, Term term, int sign) {
        double v = term.value;
        long whole = (long) v;
        boolean isWhole = v == (double) whole;
        return switch (term.unit) {
            case YEAR -> {
                if (isWhole)
                    yield dt.plusYears(sign * whole);
                double months = v * 12.0;
                long roundedMonths = Math.round(months);
                yield Math.abs(months - roundedMonths) < 1e-9 ? dt.plusMonths(sign * roundedMonths) : null;
            }
            case MONTH -> isWhole ? dt.plusMonths(sign * whole) : null;
            case WEEK -> isWhole ? dt.plusWeeks(sign * whole) : addSeconds(dt, sign, v * (7.0 * 86400.0));
            case DAY -> isWhole ? dt.plusDays(sign * whole) : addSeconds(dt, sign, v * 86400.0);
            case HOUR -> isWhole ? dt.plusHours(sign * whole) : addSeconds(dt, sign, v * 3600.0);
            case MINUTE -> isWhole ? dt.plusMinutes(sign * whole) : addSeconds(dt, sign, v * 60.0);
            case SECOND -> isWhole ? dt.plusSeconds(sign * whole) : addSeconds(dt, sign, v);
        };
    }

    private static OffsetDateTime addSeconds(OffsetDateTime dt, int sign, double seconds) {
        long wholeSec = (long) Math.floor(seconds);
        long remNanos = Math.round((seconds - wholeSec) * 1_000_000_000.0);
        return dt.plusSeconds(sign * wholeSec).plusNanos(sign * remNanos);
    }

    private enum Unit {
        SECOND, MINUTE, HOUR, DAY, WEEK, MONTH, YEAR;

        boolean isDateUnit() {
            return this != SECOND && this != MINUTE && this != HOUR;
        }
    }

    private record Term(double value, Unit unit) {}

    private record Anchor(OffsetDateTime dt, boolean allowsTime) {}

    private static final class Cursor {
        final List<String> tokens;
        int pos;

        Cursor(List<String> _tokens) {
            tokens = _tokens;
        }

        boolean hasNext() {
            return pos < tokens.size();
        }

        boolean done() {
            return pos == tokens.size();
        }

        String peek() {
            return tokens.get(pos);
        }

        String next() {
            return tokens.get(pos++);
        }

        boolean consume(String word) {
            if (pos < tokens.size() && tokens.get(pos).equals(word)) {
                pos++;
                return true;
            }
            return false;
        }
    }

}
