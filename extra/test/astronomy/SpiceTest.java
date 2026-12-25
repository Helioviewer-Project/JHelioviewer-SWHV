package org.helioviewer.jhv.astronomy;

import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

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
        beforeLoad();
        AppInit.loadSpice();
        ranges();
        apparentVelocity();
        errorRecovery();
        batchContexts();
        concurrent();
        carringtonStarts();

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
        System.out.println("PASS: position/state range and multi-chunk coverage, error and cancellation recovery, concurrent platform/virtual FFM access, Carrington rotation starts, and UTC to ET against deltet, hourly 1960-2060 and around " + table.length / 2 + " leap seconds, worst " + worst + " s");
    }

    // The table comes from SunPy, which takes the light time from the solar surface and not from the center: 2.3 s.
    private static void carringtonStarts() throws Exception {
        double[] sun = new double[3];
        for (int i = 0; i < Carrington.CR_start.length; i++) {
            CSPICE.spkpos("SUN", Spice.milli2et(Carrington.CR_start[i]), "SOLO_IAU_SUN_2009", "LT", "EARTH", sun, null);
            double seconds = Math.atan2(-sun[1], -sun[0]) / Math.TAU * Carrington.CR_SYNODIC_MEAN * 86400;
            if (Math.abs(seconds) > 5)
                throw new AssertionError("Start of Carrington rotation " + (Carrington.CR_MINIMAL + i) + " is off by " + seconds + " s");
        }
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
        for (boolean virtual : new boolean[]{false, true}) {
            ExecutorService pool = virtual ? Executors.newVirtualThreadPerTaskExecutor() : Executors.newFixedThreadPool(threads);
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
    }

    private static void ranges() throws Exception {
        long start = TimeUtils.parse("2026-08-12T15:25:05.554");
        PositionResponse.Interpolated out = new PositionResponse.Interpolated();
        double[] pos = new double[3], vel = new double[3], reference = new double[6], lt = new double[1];
        for (long span : new long[]{0, 1, 59999, 60000, 60001, 14515000, 3 * 86400_000L}) {
            long end = start + span;
            for (boolean state : new boolean[]{false, true}) {
                PositionResponse response = Spice.getRange("EARTH", "MOON", "J2000", "LT+S", state, start, end, 60);
                if (response == null)
                    throw new AssertionError("No local range for span " + span + ", state " + state);
                long[] probes = span > CSPICE.BATCH_CHUNK * 60_000L
                        ? new long[]{start, start + (CSPICE.BATCH_CHUNK - 1L) * 60_000L, start + CSPICE.BATCH_CHUNK * 60_000L, start + (CSPICE.BATCH_CHUNK + 1L) * 60_000L, start + 2L * CSPICE.BATCH_CHUNK * 60_000L, end}
                        : new long[]{end};
                for (long probe : probes) {
                    if (state)
                        response.interpolateState(probe, start, end, pos, vel, out);
                    else
                        response.interpolateRectangular(probe, start, end, pos, out);
                    if (out.time != probe)
                        throw new AssertionError("Local range shifted the requested probe by " + (probe - out.time) + " ms");
                    CSPICE.spkezr("MOON", Spice.milli2et(probe), "J2000", "LT+S", "EARTH", reference, lt);
                    for (int i = 0; i < 3; i++) {
                        if (Math.abs(pos[i] / Sun.RadiusKMeterInv - reference[i]) > 0.01)
                            throw new AssertionError("Local range mismatch at probe " + probe);
                        if (state && Math.abs(vel[i] / Spice.VelocityFactor - reference[i + 3]) > 1e-5)
                            throw new AssertionError("Local state range mismatch at probe " + probe);
                    }
                }
            }
        }
    }

    private static void errorRecovery() throws Exception {
        try {
            CSPICE.str2et("NOT_A_VALID_DATE");
            throw new AssertionError("Expected SpiceException for invalid date");
        } catch (SpiceException expected) {
            if (expected.getMessage() == null || expected.getMessage().isEmpty())
                throw new AssertionError("Empty SpiceException message");
        }
        double et = CSPICE.str2et("2026-08-12T12:00:00");
        if (!"2026-08-12T12:00:00".equals(CSPICE.et2utc(et, "isoc", 0)))
            throw new AssertionError("SPICE context did not recover after scalar error");

        // Second-chunk NaN error recovery in both batch variants
        double[] badEts = new double[CSPICE.BATCH_CHUNK + 88];
        for (int i = 0; i < badEts.length; i++)
            badEts[i] = et + i * 60.0;
        badEts[CSPICE.BATCH_CHUNK + 38] = Double.NaN;
        int moon = CSPICE.bods2c("MOON");
        int earth = CSPICE.bods2c("EARTH");
        for (boolean state : new boolean[]{false, true}) {
            try {
                if (state)
                    CSPICE.spkezBatch(moon, badEts, "J2000", "LT+S", earth);
                else
                    CSPICE.spkezpBatch(moon, badEts, "J2000", "LT+S", earth);
                throw new AssertionError("Expected SpiceException for NaN epoch in batch (state=" + state + ")");
            } catch (SpiceException expected) {
                if (expected.getMessage() == null || expected.getMessage().isEmpty())
                    throw new AssertionError("Empty batch SpiceException message");
            }
            for (int i = 0; i < CSPICE.BATCH_CONTEXTS; i++) { // contexts rotate, reach the one that failed
                double[] ok = state
                        ? CSPICE.spkezBatch(moon, new double[]{et}, "J2000", "LT+S", earth)
                        : CSPICE.spkezpBatch(moon, new double[]{et}, "J2000", "LT+S", earth);
                if (ok.length != (state ? 6 : 3))
                    throw new AssertionError("SPICE context did not recover after batch error");
            }
        }

        // Cancellation propagates InterruptedException instead of falling back or corrupting state
        long start = TimeUtils.parse("2026-08-12T12:00:00");
        long end = start + 3 * 86400_000L;
        Thread.currentThread().interrupt();
        try {
            Spice.getRange("EARTH", "MOON", "J2000", "LT+S", true, start, end, 60);
            throw new AssertionError("Expected InterruptedException for cancelled range");
        } catch (InterruptedException expected) {
            if (Thread.currentThread().isInterrupted())
                throw new AssertionError("Interrupt status should have been cleared");
        }
        if (Spice.getRange("EARTH", "MOON", "J2000", "LT+S", true, start, start + 60_000L, 60) == null)
            throw new AssertionError("SPICE range failed after cancellation");
    }

    private static void beforeLoad() throws Exception {
        try {
            CSPICE.spkezBatch(301, new double[]{0}, "J2000", "NONE", 399);
            throw new AssertionError("Expected SpiceException for a batch before the kernels are loaded");
        } catch (SpiceException expected) {
        }
    }

    private static void batchContexts() throws Exception {
        int moon = CSPICE.bods2c("MOON");
        int earth = CSPICE.bods2c("EARTH");
        double et = CSPICE.str2et("2026-08-12T12:00:00");
        Set<MemorySegment> contexts = new HashSet<>(CSPICE.batchContexts);
        if (contexts.size() != CSPICE.BATCH_CONTEXTS)
            throw new AssertionError("Expected " + CSPICE.BATCH_CONTEXTS + " idle batch contexts, got " + contexts.size());

        try {
            CSPICE.loadKernels(List.of("unused"));
            throw new AssertionError("Expected IllegalStateException for a second kernel load");
        } catch (IllegalStateException expected) {
        }

        // An error leaves the context in the pool
        for (int i = 0; i < CSPICE.BATCH_CONTEXTS; i++) {
            try {
                CSPICE.spkezBatch(moon, new double[]{Double.NaN}, "J2000", "LT+S", earth);
                throw new AssertionError("Expected SpiceException for NaN epoch");
            } catch (SpiceException expected) {
            }
        }
        checkContexts(contexts, moon, earth, et);

        // Cancel while holding a context
        double[] ets = new double[500_000];
        for (int i = 0; i < ets.length; i++)
            ets[i] = et + i;
        FutureTask<double[]> holding = new FutureTask<>(() -> CSPICE.spkezBatch(moon, ets, "J2000", "LT+S", earth));
        Thread holder = Thread.ofPlatform().start(holding);
        while (holder.isAlive() && CSPICE.batchContexts.size() == CSPICE.BATCH_CONTEXTS)
            Thread.onSpinWait();
        holder.interrupt();
        checkInterrupted(holding);
        checkContexts(contexts, moon, earth, et);

        // Cancel while waiting for a context
        List<MemorySegment> borrowed = new ArrayList<>();
        CSPICE.batchContexts.drainTo(borrowed);
        FutureTask<double[]> waiting = new FutureTask<>(() -> CSPICE.spkezBatch(moon, new double[]{et}, "J2000", "LT+S", earth));
        Thread waiter = Thread.ofPlatform().start(waiting);
        while (waiter.isAlive() && waiter.getState() != Thread.State.WAITING)
            Thread.onSpinWait();
        waiter.interrupt();
        checkInterrupted(waiting);
        CSPICE.batchContexts.addAll(borrowed);
        checkContexts(contexts, moon, earth, et);
    }

    private static void checkInterrupted(Future<double[]> future) throws Exception {
        try {
            future.get();
            throw new AssertionError("Expected InterruptedException for cancelled batch");
        } catch (ExecutionException e) {
            if (!(e.getCause() instanceof InterruptedException))
                throw e;
        }
    }

    // All contexts are back, and each gives exactly the results of the scalar context
    private static void checkContexts(Set<MemorySegment> contexts, int target, int observer, double et) throws Exception {
        if (CSPICE.batchContexts.size() != CSPICE.BATCH_CONTEXTS || !contexts.equals(new HashSet<>(CSPICE.batchContexts)))
            throw new AssertionError("Batch contexts were not all returned");
        double[] ets = {et, et + 60, et + 86400};
        double[] state = new double[6], lt = new double[1];
        for (int i = 0; i < CSPICE.BATCH_CONTEXTS; i++) { // contexts rotate
            for (String frame : new String[]{"J2000", "SOLO_IAU_SUN_2009", "SOLO_HEEQ"}) {
                double[] batch = CSPICE.spkezBatch(target, ets, frame, "LT+S", observer);
                for (int j = 0; j < ets.length; j++) {
                    CSPICE.spkezr("MOON", ets[j], frame, "LT+S", "EARTH", state, lt);
                    for (int k = 0; k < 6; k++)
                        if (Double.doubleToRawLongBits(batch[j * 6 + k]) != Double.doubleToRawLongBits(state[k]))
                            throw new AssertionError("Batch context differs from the scalar context in " + frame);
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
