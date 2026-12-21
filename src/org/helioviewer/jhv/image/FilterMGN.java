package org.helioviewer.jhv.image;

import org.helioviewer.jhv.thread.ParallelRange;

class FilterMGN implements ImageFilter.Algorithm {

    // derived from https://dev.ipol.im/~getreuer/code/
    private static class GaussFilter {

        private static final int SII_MIN_K = 3;
        private static final int SII_MAX_K = 5;

        private static final double sigma0 = 100 / Math.PI;
        private static final short[][] radii0 = {
                {76, 46, 23, 0, 0},
                {82, 56, 37, 19, 0},
                {85, 61, 44, 30, 16}};
        private static final float[][] weights0 = {
                {0.1618f, 0.5502f, 0.9495f, 0, 0},
                {0.0976f, 0.3376f, 0.6700f, 0.9649f, 0},
                {0.0739f, 0.2534f, 0.5031f, 0.7596f, 0.9738f}};

        private static final int BLOCK = 32; // columns filtered together

        // Box weights
        private final float[] weights = new float[SII_MAX_K];
        // Box radii
        private final int[] radii = new int[SII_MAX_K];

        // Specialized for K=3
        GaussFilter(float sigma, int K) {
            int i = K - SII_MIN_K;
            float sum = 0;

            for (int k = 0; k < K; ++k) {
                radii[k] = (int) (radii0[i][k] * (sigma / sigma0) + 0.5);
                sum += weights0[i][k] * (2 * radii[k] + 1);
            }

            for (int k = 0; k < K; ++k)
                weights[k] = weights0[i][k] / sum;
        }

        private static int extension(int N, int n) {
            while (true) {
                if (n < 0)
                    n = -1 - n;         // Reflect over n = -1/2
                else if (n >= N)
                    n = 2 * N - 1 - n;  // Reflect over n = N - 1/2
                else
                    break;
            }
            return n;
        }

        private void convolveRow(float[] dst, float[] src, int N, int offset, double[] scratch, double[] sum) {
            int pad = radii[0] + 1;
            double accum = 0;

            // Use double precision to preserve small differences between cumulative sums.
            // Compute cumulative sum of src over n = -pad,..., N + pad - 1
            for (int n = -pad; n < 0; ++n) {
                accum += src[offset + extension(N, n)];
                scratch[pad + n] = accum;
            }
            for (int n = 0; n < N; ++n) {
                accum += src[offset + n];
                scratch[pad + n] = accum;
            }
            for (int n = N; n < N + pad; ++n) {
                accum += src[offset + extension(N, n)];
                scratch[pad + n] = accum;
            }

            // Compute stacked box filters, one box per loop so that the JIT compiler vectorizes them
            int r0 = radii[0], r1 = radii[1], r2 = radii[2];
            double w0 = weights[0], w1 = weights[1], w2 = weights[2];
            for (int n = 0; n < N; ++n)
                sum[n] = w0 * (scratch[pad + r0 + n] - scratch[pad - r0 - 1 + n]);
            for (int n = 0; n < N; ++n)
                sum[n] += w1 * (scratch[pad + r1 + n] - scratch[pad - r1 - 1 + n]);
            for (int n = 0; n < N; ++n)
                dst[offset + n] = (float) (sum[n] + w2 * (scratch[pad + r2 + n] - scratch[pad - r2 - 1 + n]));
        }

        // The same sums for a block of adjacent columns, in place. Advancing row by row keeps the memory access sequential.
        // The first row of sums stays zero.
        private void convolveColumns(float[] data, int width, int height, int x, int count, double[][] sums) {
            int r0 = radii[0], r1 = radii[1], r2 = radii[2];
            double w0 = weights[0], w1 = weights[1], w2 = weights[2];
            int pad = r0 + 1;
            for (int n = -pad; n < height + pad; ++n) {
                int row = extension(height, n) * width + x;
                double[] prev = sums[pad + n], next = sums[pad + n + 1];
                for (int i = 0; i < count; ++i)
                    next[i] = prev[i] + data[row + i];
            }

            for (int n = 0; n < height; ++n) {
                int row = n * width + x;
                int center = 1 + pad + n;
                double[] hi0 = sums[center + r0], lo0 = sums[center - r0 - 1];
                double[] hi1 = sums[center + r1], lo1 = sums[center - r1 - 1];
                double[] hi2 = sums[center + r2], lo2 = sums[center - r2 - 1];
                for (int i = 0; i < count; ++i)
                    data[row + i] = (float) (w0 * (hi0[i] - lo0[i]) + w1 * (hi1[i] - lo1[i]) + w2 * (hi2[i] - lo2[i]));
            }
        }

        void gaussianConvImage(float[] dst, float[] src, int width, int height) {
            int pad = radii[0] + 1;
            ParallelRange.run(height, (from, to) -> {
                double[] scratch = new double[width + 2 * pad];
                double[] sum = new double[width];
                for (int y = from; y < to; y++)
                    convolveRow(dst, src, width, width * y, scratch, sum);
            });
            ParallelRange.run(Math.ceilDiv(width, BLOCK), (from, to) -> {
                double[][] sums = new double[1 + height + 2 * pad][Math.min(BLOCK, width)];
                for (int x = from * BLOCK; x < Math.min(to * BLOCK, width); x += BLOCK)
                    convolveColumns(dst, width, height, x, Math.min(BLOCK, width - x), sums);
            });
        }

    }

    private static final int K = 3;
    private static final float MIX_FACTOR = 0.97f;
    private static final float ONE_MINUS_MIX_FACTOR = 1f - MIX_FACTOR;
    private static final GaussFilter[] filters = {
            new GaussFilter(1, K), new GaussFilter(4, K), new GaussFilter(16, K), new GaussFilter(64, K)
    };
    private static final float[] weights = {0.125f, 0.25f, 0.5f, 1f};

    private static void gaussNormAccumulate(float[] data, int width, int height, float weight, GaussFilter filter,
                                            float[] conv, float[] conv2, float[] accum) {
        filter.gaussianConvImage(conv, data, width, height);
        ParallelRange.run(height, (from, to) -> {
            int end = to * width;
            for (int i = from * width; i < end; i++) {
                float v = data[i] - conv[i];
                conv[i] = v;
                conv2[i] = v * v;
            }
        });
        filter.gaussianConvImage(conv2, conv2, width, height);
        ParallelRange.run(height, (from, to) -> {
            int end = to * width;
            for (int i = from * width; i < end; i++) {
                accum[i] += conv2[i] == 0 ? 0 : weight * conv[i] / (float) Math.sqrt(conv2[i]);
            }
        });
    }

    @Override
    public float[] filter(float[] data, int width, int height) {
        if (width < 1 || height < 1)
            return data;

        int size = width * height;
        float[] accum = new float[size];
        float[] conv = new float[size];
        float[] conv2 = new float[size];

        for (int i = 0; i < filters.length; i++) {
            gaussNormAccumulate(data, width, height, weights[i], filters[i], conv, conv2, accum);
        }

        ParallelRange.run(height, (from, to) -> {
            int end = to * width;
            for (int i = from * width; i < end; i++) {
                accum[i] = accum[i] * ONE_MINUS_MIX_FACTOR + data[i] * MIX_FACTOR;
            }
        });
        return accum;
    }

}
