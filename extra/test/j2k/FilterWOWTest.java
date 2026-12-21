package org.helioviewer.jhv.image;

import java.util.Arrays;
import java.util.Random;

// Compares the noise median with a sort, and WOW output with the transform evaluated directly in double precision
public final class FilterWOWTest {

    private static final double[] KERNEL = {1 / 16., 4 / 16., 6 / 16., 4 / 16., 1 / 16.};
    private static final double TOLERANCE = 1e-5;

    public static void main(String[] args) {
        checkMedian(0);
        checkMedian(-0f);
        checkMedian(-3, 1);
        checkMedian(2, -2, 2, -2, 5);
        checkMedian(Float.MIN_VALUE, 0, -Float.MIN_VALUE);
        checkMedian(Float.MAX_VALUE, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
        checkMedian(1, Float.NaN, Float.NaN);
        // Neighbors on both sides of a change in the upper 16 bits
        checkMedian(Math.nextDown(1f), 1, Math.nextUp(1f), Math.nextDown(1f));

        Random random = new Random(1);
        for (int length : new int[]{1000, 1001, 100000}) {
            float[] wide = new float[length];
            float[] levels = new float[length];
            for (int i = 0; i < length; i++) {
                wide[i] = (float) (random.nextGaussian() * Math.pow(10, random.nextInt(-20, 20)));
                levels[i] = random.nextInt(-4, 5) / 255f;
            }
            checkMedian(wide);
            checkMedian(levels);
        }

        checkPixels(128, 131);
        checkPixels(201, 150);
        System.out.println("PASS: WOW noise median and pixels");
    }

    private static void checkMedian(float... values) {
        float[] sorted = new float[values.length];
        for (int i = 0; i < values.length; i++)
            sorted[i] = Math.abs(values[i]);
        Arrays.sort(sorted);
        float expected = sorted[sorted.length / 2];
        float actual = FilterWOW.median(values);
        if (Float.compare(actual, expected) != 0)
            throw new AssertionError("Median of " + values.length + " values: expected " + expected + ", got " + actual);
    }

    private static void checkPixels(int width, int height) {
        Random random = new Random(1);
        float[] data = new float[width * height];
        for (int i = 0; i < data.length; i++)
            data[i] = random.nextFloat();

        double[] expected = reference(data, width, height);
        float[] actual = new FilterWOW().filter(data, width, height);
        for (int i = 0; i < data.length; i++) {
            if (!(Math.abs(actual[i] - expected[i]) <= TOLERANCE))
                throw new AssertionError(width + "x" + height + " at " + i % width + "," + i / width +
                        ": expected " + expected[i] + ", got " + actual[i]);
        }
    }

    private static double[] reference(float[] data, int width, int height) {
        int length = data.length;
        double[] base = new double[length];
        for (int i = 0; i < length; i++)
            base[i] = data[i];

        double[] sum = new double[length];
        double noise = 0;
        for (int scale = 0; scale < 6; scale++) {
            double[] smooth = blur(base, width, height, 1 << scale);
            double[] detail = new double[length];
            double[] square = new double[length];
            for (int i = 0; i < length; i++) {
                detail[i] = base[i] - smooth[i];
                square[i] = detail[i] * detail[i];
            }
            double[] variance = blur(square, width, height, 1 << scale);
            if (scale == 0) {
                double[] sorted = new double[length];
                for (int i = 0; i < length; i++)
                    sorted[i] = Math.abs(detail[i]);
                Arrays.sort(sorted);
                noise = 1.4826022 / 0.8907 * sorted[length / 2];
            }
            // Noise significance in the two finest scales
            double limit = scale == 0 ? 3 * 0.8907 * noise : 0.20072 * noise;
            for (int i = 0; i < length; i++) {
                double weight = scale > 1 ? 1 : 1.5 * Math.abs(detail[i]) / (limit + Math.abs(detail[i]));
                sum[i] += weight * detail[i] / Math.sqrt(variance[i]);
            }
            base = smooth;
        }
        for (int i = 0; i < length; i++)
            sum[i] = 0.01 * (sum[i] + base[i]) + 0.99 * data[i];
        return sum;
    }

    // 5x5 kernel with holes
    private static double[] blur(double[] data, int width, int height, int step) {
        double[] result = new double[data.length];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                for (int j = 0; j < 5; j++)
                    for (int i = 0; i < 5; i++)
                        result[y * width + x] += KERNEL[j] * KERNEL[i] *
                                data[reflect(y + (j - 2) * step, height) * width + reflect(x + (i - 2) * step, width)];
        return result;
    }

    // Reflection around the edge sample, so the line has period 2 * length - 2
    private static int reflect(int n, int length) {
        int m = Math.floorMod(n, 2 * length - 2);
        return m < length ? m : 2 * length - 2 - m;
    }

}
