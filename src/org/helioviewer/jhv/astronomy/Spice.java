package org.helioviewer.jhv.astronomy;

import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeUtils;

public class Spice {

    // DELTET constants of the leapseconds kernel, leaps [s past J2000 UTC]
    private record LeapSeconds(double deltaTA, double k, double eb, double m0, double m1, double[] deltaAT, double[] leaps) {}

    private static volatile LeapSeconds leapSeconds;

    public static synchronized void loadKernels(List<String> files) throws SpiceException {
        if (files.isEmpty() && leapSeconds != null)
            return;
        CSPICE.loadKernels(files);
        double[] m = CSPICE.gdpool("DELTET/M", 0, 2);
        double[] table = CSPICE.gdpool("DELTET/DELTA_AT", 0, 1000);
        double[] deltaAT = new double[table.length / 2], leaps = new double[table.length / 2];
        for (int i = 0; i < deltaAT.length; i++) {
            deltaAT[i] = table[2 * i];
            leaps[i] = table[2 * i + 1];
        }
        leapSeconds = new LeapSeconds(CSPICE.gdpool("DELTET/DELTA_T_A", 0, 1)[0], CSPICE.gdpool("DELTET/K", 0, 1)[0],
                CSPICE.gdpool("DELTET/EB", 0, 1)[0], m[0], m[1], deltaAT, leaps);
    }

    @Nullable
    public static String timeParse2UTC(String time) {
        try {
            return CSPICE.et2utc(CSPICE.str2et(time), "isoc", 0);
        } catch (SpiceException e) {
            Log.error(e);
        }
        return null;
    }

    @Nullable
    static PositionResponse getRange(String observer, String target, String frame, String abcorr, boolean state, long start, long end, long deltat) throws InterruptedException {
        try {
            if (Thread.interrupted())
                throw new InterruptedException();
            long dt = deltat * 1000;
            int len = (int) Math.ceilDiv(end - start, dt) + 1;
            double[] ets = new double[len];
            for (int i = 0; i < len; i++)
                ets[i] = milli2et(start + i * dt);

            int targId = CSPICE.bods2c(target);
            int obsId = CSPICE.bods2c(observer);
            Position.Cartesian[] position = new Position.Cartesian[len];
            Position.Cartesian[] velocity = state ? new Position.Cartesian[len] : null;
            if (state) {
                double[] sv = CSPICE.spkezBatch(targId, ets, frame, abcorr, obsId);
                for (int i = 0; i < len; i++) {
                    long milli = start + i * dt;
                    int o = i * 6;
                    position[i] = new Position.Cartesian(milli, sv[o] * Sun.RadiusKMeterInv, sv[o + 1] * Sun.RadiusKMeterInv, sv[o + 2] * Sun.RadiusKMeterInv);
                    velocity[i] = new Position.Cartesian(milli, sv[o + 3] * VelocityFactor, sv[o + 4] * VelocityFactor, sv[o + 5] * VelocityFactor);
                }
            } else {
                double[] p = CSPICE.spkezpBatch(targId, ets, frame, abcorr, obsId);
                for (int i = 0; i < len; i++) {
                    long milli = start + i * dt;
                    int o = i * 3;
                    position[i] = new Position.Cartesian(milli, p[o] * Sun.RadiusKMeterInv, p[o + 1] * Sun.RadiusKMeterInv, p[o + 2] * Sun.RadiusKMeterInv);
                }
            }
            return new PositionResponse(position, velocity, start, end);
        } catch (InterruptedException e) {
            throw e;
        } catch (Exception e) {
            Log.error(e);
        }
        return null;
    }

    @Nullable
    static Position getPositionLat(String observer, String target, String frame, JHVTime time) {
        try {
            double[] v = new double[3];
            position(observer, target, frame, "NONE", time.milli, v);
            v = SpiceMath.reclat(v);
            return new Position(time, v[0], v[1], v[2]);
        } catch (SpiceException e) {
            Log.error(e);
        }
        return null;
    }

    @Nullable
    public static Position getCarrington(String target, JHVTime time) {
        try {
            double[] v = new double[3];
            position("SUN", target, "SOLO_IAU_SUN_2009", "NONE", time.milli, v);
            v = SpiceMath.recrad(v);
            return new Position(time, v[0], -v[1], v[2]);
        } catch (Exception e) {
            Log.error(e);
        }
        return null;
    }

    @Nullable
    public static double[] getRotationEuler(String fromFrame, String toFrame, JHVTime time) {
        try {
            double et = milli2et(time.milli);
            return CSPICE.m2eul(CSPICE.pxform(fromFrame, toFrame, et), 3, 2, 1);
        } catch (Exception e) {
            Log.error(e);
        }
        return null;
    }

    /// /

    // sec + CSPICE.deltet(sec, "UTC") as in deltet.c, without the native call
    static double milli2et(long milli) {
        LeapSeconds ls = leapSeconds;
        double sec = (milli - TimeUtils.J2000.milli) / 1000.;
        int i = ls.leaps.length - 1;
        while (i > 0 && sec < ls.leaps[i])
            i--;
        double deltaAT = sec < ls.leaps[0] ? ls.deltaAT[0] - 1 : ls.deltaAT[i]; // as deltet before the first leap second
        double x = sec + ls.deltaTA + deltaAT;
        double m = ls.m0 + ls.m1 * Math.copySign(Math.floor(Math.abs(x) + .5), x); // d_nint, nearest ET second
        return sec + (deltaAT + ls.deltaTA + ls.k * Math.sin(m + ls.eb * Math.sin(m)));
    }

    static final double VelocityFactor = 1000 / Sun.CLIGHT; // km/s to c

    private static void position(String observer, String target, String frame, String abcorr, long milli, double[] result) throws SpiceException {
        double et = milli2et(milli);
        CSPICE.spkpos(target, et, frame, abcorr, observer, result, null);
        result[0] *= Sun.RadiusKMeterInv;
        result[1] *= Sun.RadiusKMeterInv;
        result[2] *= Sun.RadiusKMeterInv;
    }

}
