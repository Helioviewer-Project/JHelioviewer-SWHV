package org.helioviewer.jhv.io;

import org.helioviewer.jhv.astronomy.Spice;
import org.helioviewer.jhv.time.TimeUtils;

import org.ocpsoft.prettytime.nlp.PrettyTimeParser;

public final class TimeParser {

    private static final class PrettyHolder {
        // Use the no-arg constructor: PrettyTimeParser(TimeZone) skips word-number translations, and AppInit sets UTC default.
        static final PrettyTimeParser PARSER = new PrettyTimeParser();
    }

    private TimeParser() {}

    private static long roundSec(long milli) {
        return Math.floorDiv(milli + 500L, 1000L) * 1000L;
    }

    public static long optParse(String date, long alt) {
        if (date == null || date.isBlank())
            return alt;

        String spice = Spice.timeParse2UTC(date);
        if (spice != null) { // understood by SPICE, may still fail Java parser
            try {
                return TimeUtils.parse(spice);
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
