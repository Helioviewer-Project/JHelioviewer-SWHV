package org.helioviewer.jhv.image;

import java.util.Random;

// Compares MGN output with box sums evaluated directly at every pixel
public final class FilterMGNTest {

    private static final int[] SIGMAS = {1, 4, 16, 64};
    private static final double[] MIX = {0.125, 0.25, 0.5, 1};
    private static final double[] RADII = {76, 46, 23};
    private static final double[] WEIGHTS = {0.1618, 0.5502, 0.9495};
    private static final double TOLERANCE = 1e-5;

    public static void main(String[] args) {
        // Around the 32-column block, and heights below and above the largest box radius (153)
        int[][] sizes = {{1, 20}, {31, 5}, {32, 64}, {33, 160}, {65, 40}, {200, 7}};
        for (int[] size : sizes)
            check(size[0], size[1]);
        System.out.println("PASS: MGN pixels for partial column blocks and images smaller than the box radius");
    }

    private static void check(int width, int height) {
        Random random = new Random(1);
        float[] data = new float[width * height];
        for (int i = 0; i < data.length; i++)
            data[i] = random.nextFloat();

        float[] expected = reference(data, width, height);
        float[] actual = new FilterMGN().filter(data, width, height);
        for (int i = 0; i < data.length; i++) {
            if (!(Math.abs(actual[i] - expected[i]) <= TOLERANCE))
                throw new AssertionError(width + "x" + height + " at " + i % width + "," + i / width +
                        ": expected " + expected[i] + ", got " + actual[i]);
        }
    }

    private static float[] reference(float[] data, int width, int height) {
        int length = data.length;
        double[] sum = new double[length];
        for (int k = 0; k < SIGMAS.length; k++) {
            float[] mean = blur(data, width, height, SIGMAS[k]);
            float[] difference = new float[length];
            float[] square = new float[length];
            for (int i = 0; i < length; i++) {
                difference[i] = data[i] - mean[i];
                square[i] = difference[i] * difference[i];
            }
            float[] variance = blur(square, width, height, SIGMAS[k]);
            for (int i = 0; i < length; i++)
                sum[i] += MIX[k] * difference[i] / Math.sqrt(variance[i]);
        }
        float[] result = new float[length];
        for (int i = 0; i < length; i++)
            result[i] = (float) (0.03 * sum[i] + 0.97 * data[i]);
        return result;
    }

    private static float[] blur(float[] data, int width, int height, int sigma) {
        float[] rows = new float[data.length];
        float[] result = new float[data.length];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                rows[y * width + x] = blurAt(data, y * width, 1, width, x, sigma);
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                result[y * width + x] = blurAt(rows, x, width, height, y, sigma);
        return result;
    }

    // Three stacked boxes around one sample of a line, normalized to unit weight
    private static float blurAt(float[] data, int offset, int stride, int length, int position, int sigma) {
        double sum = 0;
        double total = 0;
        for (int k = 0; k < RADII.length; k++) {
            int radius = (int) Math.round(RADII[k] * sigma * Math.PI / 100);
            for (int n = -radius; n <= radius; n++)
                sum += WEIGHTS[k] * data[offset + stride * reflect(position + n, length)];
            total += WEIGHTS[k] * (2 * radius + 1);
        }
        return (float) (sum / total);
    }

    // Reflection with the edge sample repeated, so the line has period 2 * length
    private static int reflect(int n, int length) {
        int m = Math.floorMod(n, 2 * length);
        return m < length ? m : 2 * length - 1 - m;
    }

}
