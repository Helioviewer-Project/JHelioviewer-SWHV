package org.helioviewer.jhv.math;

import java.text.DecimalFormat;

public class MathUtils {

    private static final double LN_2 = Math.log(2);

    public static double mapTo0To360(double x) {
        x %= 360.;
        if (x < 0)
            x += 360.;
        return x;
    }

    public static double mapToMinus180To180(double x) {
        x %= 360.;
        if (x > 180.)
            x -= 360.;
        else if (x < -180.)
            x += 360;
        return x;
    }

    public static double mapToMinusPiToPi(double x) {
        x %= 2 * Math.PI;
        if (x > Math.PI)
            x -= 2 * Math.PI;
        else if (x < -Math.PI)
            x += 2 * Math.PI;
        return x;
    }

    public static DecimalFormat numberFormatter(String pattern, int maxDigits) {
        DecimalFormat f = new DecimalFormat(pattern /*, DecimalFormatSymbols.getInstance(Locale.ENGLISH)*/);
        f.setMaximumFractionDigits(maxDigits);
        return f;
    }

    public static int roundDownTo(int a, int quanta) { // works with pot quanta
        return a & -quanta;
    }

    public static int roundUpTo(int a, int quanta) { // works with pot quanta
        return (a + (quanta - 1)) & -quanta;
    }

    public static double asinh(double x) {
        double a = Math.abs(x);
        if (a < 1e-8)
            return x; // The cubic correction is smaller than half an ulp.
        if (a > 1e8)
            return Math.copySign(Math.log(a) + LN_2, x);
        // Rationalize sqrt(1 + x²) - 1 so log1p retains small increments.
        double square = a * a;
        return Math.copySign(Math.log1p(a + square / (1 + Math.sqrt(1 + square))), x);
    }

}
