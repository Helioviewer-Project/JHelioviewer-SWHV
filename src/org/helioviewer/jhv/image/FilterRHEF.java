package org.helioviewer.jhv.image;

import java.util.Arrays;

import org.helioviewer.jhv.thread.ParallelRange;
import org.helioviewer.jhv.wcs.ImageGeometry;

// Radial Histogram Equalizing Filter (Gilly & DeForest 2024): rank-equalizes pixel
// values within ~1-pixel-wide annuli centered on the Sun, flattening the radial
// brightness gradient while preserving the relative structure at each height.
class FilterRHEF implements ImageFilter.Algorithm {

    // Annuli with fewer valid pixels are passed through unfiltered
    private static final int MIN_BIN_COUNT = 5;
    private static final int MAX_BINS = 1 << 20;

    private final ImageGeometry geometry;

    FilterRHEF(ImageGeometry _geometry) {
        geometry = _geometry;
    }

    @Override
    public float[] filter(float[] data, int width, int height) {
        if (width < 1 || height < 1)
            return data;

        double pixX = geometry.pixelSizeX;
        double pixY = geometry.pixelSizeY;
        double llx = -geometry.sunPixel.x * pixX, lly = -geometry.sunPixel.y * pixY;
        double invBinWidth = 1 / Math.min(pixX, pixY); // ~1-pixel-wide annuli

        double dxMax = Math.max(Math.abs(llx), Math.abs(llx + width * pixX));
        double dyMax = Math.max(Math.abs(lly), Math.abs(lly + height * pixY));
        double maxBin = Math.hypot(dxMax, dyMax) * invBinWidth;
        if (!(maxBin < MAX_BINS))
            return data;
        int numBins = (int) maxBin + 1;

        int length = width * height;
        int[] binOf = new int[length];
        double[] dx2 = new double[width];
        for (int x = 0; x < width; x++) {
            double dx = llx + (x + .5) * pixX;
            dx2[x] = dx * dx;
        }
        int processors = Runtime.getRuntime().availableProcessors();
        // Cap total per-chunk histogram memory at 16 MiB (1 << 22 ints).
        int chunks = Math.min(height, Math.min(processors, (1 << 22) / numBins));
        int[][] chunkCounts = new int[chunks][numBins];
        ParallelRange.run(chunks, (cFrom, cTo) -> {
            for (int c = cFrom; c < cTo; c++) {
                int y0 = (int) ((long) c * height / chunks);
                int y1 = (int) ((long) (c + 1) * height / chunks);
                int[] counts = chunkCounts[c];
                for (int y = y0; y < y1; y++) {
                    double dy = lly + (y + .5) * pixY;
                    double dy2 = dy * dy;
                    int rowBase = y * width;
                    for (int x = 0; x < width; x++) {
                        int idx = rowBase + x;
                        // Non-positive and NaN pixels (detector padding, occulters) are excluded and left unchanged.
                        if (data[idx] > 0) {
                            int b = (int) (Math.sqrt(dx2[x] + dy2) * invBinWidth);
                            binOf[idx] = b;
                            counts[b]++;
                        } else {
                            binOf[idx] = -1;
                        }
                    }
                }
            }
        });

        // Prefix-sum per-chunk histograms into global bin offsets and per-chunk scatter cursors
        int[] offset = new int[numBins + 1];
        for (int b = 0; b < numBins; b++) {
            int pos = offset[b];
            for (int c = 0; c < chunks; c++) {
                int n = chunkCounts[c][b];
                chunkCounts[c][b] = pos;
                pos += n;
            }
            offset[b + 1] = pos;
        }

        int total = offset[numBins];
        if (total < MIN_BIN_COUNT)
            return data;

        // Parallel counting-sort scatter of positive pixels by annulus
        int[] order = new int[total];
        ParallelRange.run(chunks, (cFrom, cTo) -> {
            for (int c = cFrom; c < cTo; c++) {
                int i0 = (int) ((long) c * height / chunks) * width;
                int i1 = (int) ((long) (c + 1) * height / chunks) * width;
                int[] cursor = chunkCounts[c];
                for (int i = i0; i < i1; i++) {
                    int b = binOf[i];
                    if (b >= 0)
                        order[cursor[b]++] = i;
                }
            }
        });

        // Balance annulus sorting by cumulative pixel count instead of raw bin index
        int sortTasks = Math.min(numBins, processors);
        int[] binBounds = new int[sortTasks + 1];
        binBounds[sortTasks] = numBins;
        for (int t = 1; t < sortTasks; t++) {
            int target = (int) ((long) t * total / sortTasks);
            int idx = Arrays.binarySearch(offset, 0, numBins + 1, target);
            binBounds[t] = idx >= 0 ? idx : -idx - 1;
        }

        ParallelRange.run(sortTasks, (tFrom, tTo) -> {
            long[] packed = new long[0];
            for (int b = binBounds[tFrom]; b < binBounds[tTo]; b++) {
                int lo = offset[b];
                int hi = offset[b + 1];
                int n = hi - lo;
                if (n < MIN_BIN_COUNT)
                    continue;

                // Pack value bits with the pixel index; positive float bits sort numerically.
                if (packed.length < n)
                    packed = new long[n];
                for (int j = 0; j < n; j++) {
                    int idx = order[lo + j];
                    packed[j] = (long) Float.floatToRawIntBits(data[idx]) << 32 | idx;
                }

                Arrays.sort(packed, 0, n);

                // Equal values get their average rank, like scipy.stats.rankdata(method="average")
                float invRange = 1f / (n - 1);
                int i = 0;
                while (i < n) {
                    long bits = packed[i] >>> 32;
                    int j = i;
                    while (j + 1 < n && packed[j + 1] >>> 32 == bits)
                        j++;
                    float value = .5f * (i + j) * invRange;
                    for (int k = i; k <= j; k++)
                        data[(int) packed[k]] = value;
                    i = j + 1;
                }
            }
        });
        return data;
    }

}
