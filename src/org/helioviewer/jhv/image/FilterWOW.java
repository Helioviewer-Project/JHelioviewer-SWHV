package org.helioviewer.jhv.image;

import org.helioviewer.jhv.thread.ParallelRange;

class FilterWOW implements ImageFilter.Algorithm {

    private static final int SCALES = 6;
    private static final float MIX_FACTOR = 0.99f;
    private static final float ONE_MINUS_MIX_FACTOR = 1f - MIX_FACTOR;
    private static final float SIGMA_E0 = 8.907e-1f;
    private static final float SIGMA_E1 = 2.0072e-1f;
    private static final float BOOST = 1.5f; // restore some crispness after denoising
    private static final float NOISE_THRESH = 1e-10f; // avoid denoising very low noise or blank images

    private static final int BINS = 1 << 16;

    // private static final float[] FILTER = {1f / 16, 4f / 16, 6f / 16, 4f / 16, 1f / 16};
    private static final float FILTER0 = 1f / 16;
    private static final float FILTER1 = 4f / 16;
    private static final float FILTER2 = 6f / 16;
    private static final float FILTER3 = 4f / 16;
    private static final float FILTER4 = 1f / 16;

    @Override
    public float[] filter(float[] data, int width, int height) {
        if (width < 128 || height < 128)
            return data;

        float[] base = data.clone();

        int length = data.length;
        float[] detail = new float[length];
        float[] smooth = new float[length];
        float[] variance = new float[length];
        float[] output = new float[length];

        float noise = 0; // computed for scale 0
        for (int scale = 0; scale < SCALES; scale++) {
            int step = 1 << scale;
            // A trous transform
            convolveHorizontal(base, detail, width, height, step); // Horizontal pass
            convolveVertical(detail, smooth, width, height, step); // Vertical pass
            subtractParallel(base, smooth, detail, width, height); // Coefficients

            float[] swap = base;
            base = smooth;
            smooth = swap;

            // Whiten coefficients
            convolveHorizontalSquared(detail, smooth, width, height, step); // Squared src horizontal pass
            convolveVertical(smooth, variance, width, height, step); // Vertical pass
            // Denoise stage
            if (scale == 0) {
                noise = (1.4826022f / SIGMA_E0) * median(detail);
                if (noise > NOISE_THRESH) { // avoid division by 0
                    float denoiseFactor = 1 / (3 * SIGMA_E0 * noise);
                    denoiseParallel(denoiseFactor, detail, width, height);
                }
            } else if (scale == 1) {
                if (noise > NOISE_THRESH) { // avoid division by 0
                    float denoiseFactor = 1 / (SIGMA_E1 * noise);
                    denoiseParallel(denoiseFactor, detail, width, height);
                }
            }
            synthesisParallel(variance, detail, output, width, height); // Whitened synthesis
        }
        blendParallel(base, data, output, width, height); // Blend with input
        return output;
    }

    // Median absolute value. The bits of non-negative floats sort like their values, so find the bin of the median
    // by its upper 16 bits, then its lower 16 bits.
    static float median(float[] c) {
        int rank = c.length / 2;
        int bits = 0;
        for (int shift = 16; shift >= 0; shift -= 16) {
            int[] counts = countBits(c, bits, shift);
            int bin = 0;
            while (rank >= counts[bin])
                rank -= counts[bin++];
            bits += bin << shift;
        }
        return Float.intBitsToFloat(bits);
    }

    private static int[] countBits(float[] c, int base, int shift) {
        int[] total = new int[BINS];
        // Split into blocks of BINS values, as merging the counts of a smaller chunk costs more than it saves
        ParallelRange.run(Math.ceilDiv(c.length, BINS), (from, to) -> {
            int[] counts = new int[BINS];
            int end = Math.min(to * BINS, c.length);
            for (int i = from * BINS; i < end; i++) {
                int bin = (Float.floatToRawIntBits(Math.abs(c[i])) - base) >> shift;
                if (bin >= 0 && bin < BINS)
                    counts[bin]++;
            }
            synchronized (total) {
                for (int i = 0; i < BINS; i++)
                    total[i] += counts[i];
            }
        });
        return total;
    }

    private static void subtractParallel(float[] base, float[] smooth, float[] detail, int width, int height) {
        ParallelRange.run(height, (from, to) -> {
            for (int y = from; y < to; y++) {
                int rowBase = y * width;
                int rowEnd = rowBase + width;
                for (int idx = rowBase; idx < rowEnd; idx++) {
                    detail[idx] = base[idx] - smooth[idx];
                }
            }
        });
    }

    private static void denoiseParallel(float factor, float[] detail, int width, int height) {
        ParallelRange.run(height, (from, to) -> {
            for (int y = from; y < to; y++) {
                int rowBase = y * width;
                int rowEnd = rowBase + width;
                for (int idx = rowBase; idx < rowEnd; idx++) {
                    float w = Math.abs(detail[idx]) * factor;
                    detail[idx] *= BOOST * w / (1 + w);
                }
            }
        });
    }

    private static void synthesisParallel(float[] variance, float[] detail, float[] output, int width, int height) {
        ParallelRange.run(height, (from, to) -> {
            for (int y = from; y < to; y++) {
                int rowBase = y * width;
                int rowEnd = rowBase + width;
                for (int idx = rowBase; idx < rowEnd; idx++) {
                    float v = variance[idx];
                    if (v > 0)
                        output[idx] += detail[idx] / (float) Math.sqrt(v);
                }
            }
        });
    }

    private static void blendParallel(float[] base, float[] original, float[] output, int width, int height) {
        ParallelRange.run(height, (from, to) -> {
            for (int y = from; y < to; y++) {
                int rowBase = y * width;
                int rowEnd = rowBase + width;
                for (int idx = rowBase; idx < rowEnd; idx++) {
                    output[idx] = (output[idx] + base[idx]) * ONE_MINUS_MIX_FACTOR + original[idx] * MIX_FACTOR;
                }
            }
        });
    }

    private static void convolveHorizontal(float[] src, float[] dest, int width, int height, int step) {
        ParallelRange.run(height, (from, to) -> {
            for (int y = from; y < to; y++) {
                int rowBase = y * width;
                for (int x = 0; x < width; x++) {
                    float sum = 0;
                    int idx_m2 = mirroredIdx(x - 2 * step, width);
                    sum += src[rowBase + idx_m2] * FILTER0;
                    int idx_m1 = mirroredIdx(x - step, width);
                    sum += src[rowBase + idx_m1] * FILTER1;
                    sum += src[rowBase + x] * FILTER2;
                    int idx_p1 = mirroredIdx(x + step, width);
                    sum += src[rowBase + idx_p1] * FILTER3;
                    int idx_p2 = mirroredIdx(x + 2 * step, width);
                    sum += src[rowBase + idx_p2] * FILTER4;
                    dest[rowBase + x] = sum;
                }
            }
        });
    }

    private static void convolveHorizontalSquared(float[] src, float[] dest, int width, int height, int step) {
        ParallelRange.run(height, (from, to) -> {
            for (int y = from; y < to; y++) {
                int rowBase = y * width;
                for (int x = 0; x < width; x++) {
                    float sum = 0;
                    int idx_m2 = mirroredIdx(x - 2 * step, width);
                    float v_m2 = src[rowBase + idx_m2];
                    sum += v_m2 * v_m2 * FILTER0;
                    int idx_m1 = mirroredIdx(x - step, width);
                    float v_m1 = src[rowBase + idx_m1];
                    sum += v_m1 * v_m1 * FILTER1;
                    float v0 = src[rowBase + x];
                    sum += v0 * v0 * FILTER2;
                    int idx_p1 = mirroredIdx(x + step, width);
                    float v_p1 = src[rowBase + idx_p1];
                    sum += v_p1 * v_p1 * FILTER3;
                    int idx_p2 = mirroredIdx(x + 2 * step, width);
                    float v_p2 = src[rowBase + idx_p2];
                    sum += v_p2 * v_p2 * FILTER4;
                    dest[rowBase + x] = sum;
                }
            }
        });
    }

    private static void convolveVertical(float[] src, float[] dest, int width, int height, int step) {
        ParallelRange.run(height, (from, to) -> {
            for (int y = from; y < to; y++) {
                int rowBase = y * width;
                int rowM2 = mirroredIdx(y - 2 * step, height) * width;
                int rowM1 = mirroredIdx(y - step, height) * width;
                int rowP1 = mirroredIdx(y + step, height) * width;
                int rowP2 = mirroredIdx(y + 2 * step, height) * width;
                for (int x = 0; x < width; x++) {
                    float sum = 0;
                    sum += src[rowM2 + x] * FILTER0;
                    sum += src[rowM1 + x] * FILTER1;
                    sum += src[rowBase + x] * FILTER2;
                    sum += src[rowP1 + x] * FILTER3;
                    sum += src[rowP2 + x] * FILTER4;
                    dest[rowBase + x] = sum;
                }
            }
        });
    }

    private static int mirroredIdx(int idx, int size) {
        if (idx < 0) {
            return -idx;
        } else if (idx >= size) {
            return 2 * size - idx - 2;
        }
        return idx;
    }

}
