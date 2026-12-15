package org.helioviewer.jhv.astronomy;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeUtils;

public class SpiceTest {

    public static void main(String[] arguments) throws Exception {
        Locale.setDefault(Locale.US);
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        ranges();
        apparentVelocity();
        concurrent();

        double worst = 0;
        long start = TimeUtils.parse("1960-01-01T00:00:00"), end = TimeUtils.parse("2060-01-01T00:00:00");
        for (long milli = start; milli < end; milli += 3_600_001)
            worst = Math.max(worst, difference(milli));
        double[] table = CSPICE.gdpool("DELTET/DELTA_AT", 0, 1000);
        for (int i = 1; i < table.length; i += 2) {
            long leap = TimeUtils.J2000.milli + Math.round(table[i] * 1000);
            for (long d = -2000; d <= 2000; d++)
                worst = Math.max(worst, difference(leap + d));
        }
        if (worst > Math.ulp(2e9))
            throw new AssertionError("milli2et differs from deltet by " + worst + " s");
        System.out.println("PASS: position/state range coverage, concurrent FFM access, and UTC to ET against deltet, hourly 1960-2060 and around " + table.length / 2 + " leap seconds, worst " + worst + " s");
    }

    private static void concurrent() throws Exception {
        long start = TimeUtils.parse("2026-08-12T12:00:00");
        long end = start + 12 * 3600_000L;
        JHVTime time = new JHVTime(start);
        PositionResponse refPos = Spice.getRange("EARTH", "MOON", "J2000", "LT+S", false, start, end, 60);
        PositionResponse refState = Spice.getRange("SSB", "SOLO", "J2000", "NONE", true, start, end, 60);
        Position refCarr = Spice.getCarrington("SOLO", time);
        double[] refEuler = Spice.getRotationEuler("SOLO_SRF", "SOLO_IAU_SUN_2009", time);
        String refUtc = Spice.timeParse2UTC("2026-08-12T12:00:00");
        if (refPos == null || refState == null || refCarr == null || refEuler == null || refUtc == null)
            throw new AssertionError("Reference SPICE calls failed");

        PositionResponse.Interpolated refOut = new PositionResponse.Interpolated();
        double[] refP = new double[3], refSp = new double[3], refSv = new double[3];
        long probe = start + 1830_000L;
        refPos.interpolateRectangular(probe, start, end, refP, refOut);
        refState.interpolateState(probe, start, end, refSp, refSv, refOut);

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<Void>> futures = new ArrayList<>(threads);
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    PositionResponse.Interpolated out = new PositionResponse.Interpolated();
                    double[] p = new double[3], sp = new double[3], sv = new double[3];
                    for (int iter = 0; iter < 4; iter++) {
                        PositionResponse posResp = Spice.getRange("EARTH", "MOON", "J2000", "LT+S", false, start, end, 60);
                        PositionResponse stateResp = Spice.getRange("SSB", "SOLO", "J2000", "NONE", true, start, end, 60);
                        Position carr = Spice.getCarrington("SOLO", time);
                        double[] euler = Spice.getRotationEuler("SOLO_SRF", "SOLO_IAU_SUN_2009", time);
                        String utc = Spice.timeParse2UTC("2026-08-12T12:00:00");
                        if (posResp == null || stateResp == null || carr == null || euler == null || !refUtc.equals(utc))
                            throw new AssertionError("Concurrent SPICE call returned null or mismatched UTC");
                        posResp.interpolateRectangular(probe, start, end, p, out);
                        stateResp.interpolateState(probe, start, end, sp, sv, out);
                        for (int i = 0; i < 3; i++) {
                            if (p[i] != refP[i] || sp[i] != refSp[i] || sv[i] != refSv[i] || euler[i] != refEuler[i])
                                throw new AssertionError("Concurrent SPICE mismatch on component " + i);
                        }
                        if (carr.distance != refCarr.distance || carr.lon != refCarr.lon || carr.lat != refCarr.lat)
                            throw new AssertionError("Concurrent Carrington mismatch");
                    }
                    return null;
                }));
            }
            for (Future<Void> f : futures)
                f.get();
        } finally {
            pool.shutdown();
        }
    }

    private static void ranges() throws Exception {
        long start = TimeUtils.parse("2026-08-12T15:25:05.554");
        PositionResponse.Interpolated out = new PositionResponse.Interpolated();
        double[] pos = new double[3], vel = new double[3], reference = new double[6], lt = new double[1];
        for (long span : new long[]{0, 1, 59999, 60000, 60001, 14515000}) {
            long end = start + span;
            for (boolean state : new boolean[]{false, true}) {
                PositionResponse response = Spice.getRange("EARTH", "MOON", "J2000", "LT+S", state, start, end, 60);
                if (response == null)
                    throw new AssertionError("No local range for span " + span + ", state " + state);
                if (state)
                    response.interpolateState(end, start, end, pos, vel, out);
                else
                    response.interpolateRectangular(end, start, end, pos, out);
                if (out.time != end)
                    throw new AssertionError("Local range shifted the requested end by " + (end - out.time) + " ms");
                CSPICE.spkezr("MOON", Spice.milli2et(end), "J2000", "LT+S", "EARTH", reference, lt);
                for (int i = 0; i < 3; i++) {
                    if (Math.abs(pos[i] / Sun.RadiusKMeterInv - reference[i]) > 0.01)
                        throw new AssertionError("Local range did not interpolate its final bracket");
                    if (state && Math.abs(vel[i] / Spice.VelocityFactor - reference[i + 3]) > 1e-5)
                        throw new AssertionError("Local state range did not interpolate its final bracket");
                }
            }
        }
    }

    private static void apparentVelocity() throws Exception {
        long time = TimeUtils.parse("2026-08-12T19:12:35.554");
        double[] before = new double[3], after = new double[3], state = new double[6], lt = new double[1];
        // A longer difference suppresses numerical noise from light-time-corrected positions.
        double start = Spice.milli2et(time - 10000), end = Spice.milli2et(time + 10000);
        CSPICE.spkpos("MOON", start, "J2000", "LT+S", "EARTH", before, lt);
        CSPICE.spkpos("MOON", end, "J2000", "LT+S", "EARTH", after, lt);
        CSPICE.spkezr("MOON", Spice.milli2et(time), "J2000", "LT+S", "EARTH", state, lt);
        for (int i = 0; i < 3; i++)
            if (Math.abs((after[i] - before[i]) / (end - start) - state[i + 3]) > 1e-6)
                throw new AssertionError("Corrected velocity is not the derivative of corrected position");
    }

    private static double difference(long milli) throws Exception {
        double sec = (milli - TimeUtils.J2000.milli) / 1000.;
        double et = sec + CSPICE.deltet(sec, "UTC");
        return Math.abs(Spice.milli2et(milli) - et);
    }

}
