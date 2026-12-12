package org.helioviewer.jhv.source;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.SplittableRandom;
import java.util.function.DoubleUnaryOperator;

import javax.annotation.Nullable;

import org.helioviewer.jhv.base.ArrayUtils;
import org.helioviewer.jhv.image.ClipSet;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.math.MathUtils;
import org.helioviewer.jhv.thread.ParallelRange;

record FITSData(int width, int height, int bitpix, @Nullable ClipSet.Range headerRange) {

    private static final int MAX_SAMPLES = 512 * 512;
    private static final int SCALE_LOOKUP_SIZE = 1 << 16;
    private static final short HALF_FLOAT_ZERO = Float.floatToFloat16(0f);
    private static final short HALF_FLOAT_ONE = Float.floatToFloat16(1f);

    private @Nullable ClipSet.Range displayRange(@Nullable ClipSet.Range clip) {
        if (bitpix == 8)
            return null;
        return headerRange != null ? headerRange : clip;
    }

    ImageBuffer.WriteBuffer createBuffer(@Nullable ClipSet.Range clip) {
        ImageBuffer.Format format = displayRange(clip) == null ? ImageBuffer.Format.Gray8 : ImageBuffer.Format.Gray16F;
        return ImageBuffer.createWriteBuffer(width, height, format);
    }

    void writePixels(MemorySegment pixels, ImageBuffer.WriteBuffer output, ImageProcessingSettings.FITSParameters state,
                     @Nullable ClipSet.Range clip) {
        ClipSet.Range range = displayRange(clip);
        if (range != null) {
            float min = range.lower();
            float max = range.upper();
            if (min >= max)
                max = min + 1;
            convertPixels(pixels, output.shortBuffer(), min, max, state);
        } else if (bitpix == 8) {
            ByteBuffer bytes = output.byteBuffer();
            for (int y = 0; y < height; y++) {
                int inLine = width * y;
                int outLine = width * (height - 1 - y);
                for (int x = 0; x < width; x++)
                    bytes.put(outLine + x, (byte) pixels.getAtIndex(ValueLayout.JAVA_FLOAT, inLine + x));
            }
        } else {
            output.clearPixels();
        }
    }

    static @Nullable ClipSet calculateClipSet(MemorySegment pixels, int minSamples) {
        int length = Math.toIntExact(pixels.byteSize() / Float.BYTES);
        float[] samples = new float[Math.min(length, MAX_SAMPLES)];
        // The normal grid fits in full. If a fallback finds more finite values,
        // reservoir sampling bounds heap usage and a fixed seed keeps reloads stable.
        SplittableRandom random = new SplittableRandom(0);
        int count = 0;
        for (int i = 0; i < length; i++) {
            float value = pixels.getAtIndex(ValueLayout.JAVA_FLOAT, i);
            if (!Float.isFinite(value))
                continue;
            if (count < samples.length) {
                samples[count] = value;
            } else {
                int index = random.nextInt(count + 1);
                if (index < samples.length)
                    samples[index] = value;
            }
            count++;
        }
        if (count < minSamples)
            return null;
        count = Math.min(count, samples.length);
        return new ClipSet(percentileRange(samples, count, ImageProcessingSettings.ClippingMode.Percentile001.percentile()),
                percentileRange(samples, count, ImageProcessingSettings.ClippingMode.Percentile05.percentile()));
    }

    private void convertPixels(MemorySegment pixels, ShortBuffer outData, float min, float max, ImageProcessingSettings.FITSParameters state) {
        float range = max - min;
        double toIndex = SCALE_LOOKUP_SIZE / (double) range;
        short[] lookup = scaleLookup(state, range);
        ParallelRange.run(height, (from, to) -> {
            for (int j = from; j < to; j++) {
                int inLine = width * j;
                int outLine = width * (height - 1 - j);
                for (int i = 0; i < width; i++) {
                    float value = pixels.getAtIndex(ValueLayout.JAVA_FLOAT, inLine + i);
                    double index = (value - min) * toIndex;
                    // Both infinities display white. NaNs and values at or below the lower limit display black.
                    if (Float.isInfinite(value) || index >= lookup.length)
                        outData.put(outLine + i, HALF_FLOAT_ONE);
                    else
                        outData.put(outLine + i, index > 0 ? lookup[(int) index] : HALF_FLOAT_ZERO);
                }
            }
        });
    }

    private static ClipSet.Range percentileRange(float[] values, int length, double percentile) {
        float lower = ArrayUtils.selectKth(values, 0, length - 1, Math.clamp((int) (percentile * length), 0, length - 1));
        float upper = ArrayUtils.selectKth(values, 0, length - 1, Math.clamp((int) ((1 - percentile) * length), 0, length - 1));
        return new ClipSet.Range(lower, upper);
    }

    private static short[] scaleLookup(ImageProcessingSettings.FITSParameters state, float range) {
        DoubleUnaryOperator mapping = switch (state.scalingMode()) {
            case Gamma -> x -> Math.pow(x, state.gamma());
            case Beta -> {
                double k = range * state.beta();
                double scale = 1. / MathUtils.asinh(k);
                yield x -> scale * MathUtils.asinh(x * k);
            }
            case Alpha -> {
                double alpha = state.alpha();
                double scale = 1. / Math.log1p(alpha);
                yield x -> scale * Math.log1p(x * alpha);
            }
        };
        short[] values = new short[SCALE_LOOKUP_SIZE];
        for (int i = 0; i < values.length; i++) {
            double x = (i + .5) / SCALE_LOOKUP_SIZE;
            values[i] = Float.floatToFloat16((float) Math.clamp(mapping.applyAsDouble(x), 0, 1));
        }
        return values;
    }
}
