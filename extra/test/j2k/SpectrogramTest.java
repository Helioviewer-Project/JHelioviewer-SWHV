package org.helioviewer.jhv.timelines.radio;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.metadata.XMLMetaDataContainer;
import org.helioviewer.jhv.source.J2KSource;
import org.helioviewer.jhv.wcs.ImageGrid;

// Decodes a lossless local file with the bundled library. Argument: spectrogram.jp2, from make_spectrogram.py,
// whose pixels, palette and metadata are known here. Lower resolutions are computed here from the pixels.
public final class SpectrogramTest {

    private static final int WIDTH = 1999, HEIGHT = 97, LEVELS = 6;

    public static void main(String[] args) throws Exception {
        Path file = Path.of(args[0]);
        J2KSource source = new J2KSource(file);
        try {
            check(source.frames() == 1 && source.displayable(0) && source.isComplete(), "Local file is not complete");
            checkHeader(source);
            System.out.println("PASS: metadata and palette");
            int[][] expected = new int[HEIGHT][WIDTH];
            for (int y = 0; y < HEIGHT; y++) {
                for (int x = 0; x < WIDTH; x++)
                    expected[y][x] = ((x >> 2) + 2 * y + (x * y >> 7) & 255) - 128;
            }
            for (int level = 0; level < LEVELS; level++) {
                checkLevel(source, level, expected);
                expected = reduce(expected);
            }
            check(source.level(0, LEVELS).level() == LEVELS - 1, "Level beyond the coarsest");
            System.out.println("PASS: pixels and crops at every resolution");
        } finally {
            source.close();
        }

        byte[] bytes = Files.readAllBytes(file);
        for (int length : new int[]{0, 40, 1200}) {
            Path damaged = Files.write(Files.createTempFile("damaged", ".jp2"), Arrays.copyOf(bytes, length));
            try {
                new J2KSource(damaged).close();
            } catch (IOException e) {
                continue;
            }
            throw new AssertionError("Opened a file of only " + length + " bytes");
        }
        System.out.println("PASS: files cut in their header are refused");
    }

    private static void checkHeader(J2KSource source) throws Exception {
        XMLMetaDataContainer metadata = new XMLMetaDataContainer(source.xml(0));
        check("2026-03-01T00:00:00".equals(metadata.getRequiredString("DATE-OBS")) && metadata.getRequiredDouble("STARTFRQ") == 20.5 &&
                metadata.getRequiredDouble("END-FREQ") == 400.25, "Metadata: " + source.xml(0));
        LUT lut = source.lut();
        check(lut != null, "No palette");
        ByteBuffer rgba = lut.rgba();
        for (int i = 0; i < 256; i++) {
            check((rgba.get(4 * i) & 255) == i && (rgba.get(4 * i + 1) & 255) == 255 - i && (rgba.get(4 * i + 2) & 255) == i / 2 &&
                    (rgba.get(4 * i + 3) & 255) == 255, "Palette entry " + i);
        }
    }

    private static void checkLevel(J2KSource source, int level, int[][] expected) throws Exception {
        ImageGrid grid = source.level(0, level);
        int width = expected[0].length, height = expected.length;
        check(grid.level() == level && grid.width() == width && grid.height() == height, "Level " + level + ": " + grid);
        checkPixels(source.decodeRegion(0, level, 0, 0, width, height), expected, 0, 0, width, height, "Level " + level);
        int x = width / 3, y = height / 3;
        checkPixels(source.decodeRegion(0, level, x, y, width - x, height / 2), expected, x, y, width - x, height / 2, "Region of level " + level);

        // Panning both ways, zooming in and out, and jumping reuse the overlap with the previous columns.
        RadioJ2KData.Crop previous = null;
        byte[] pixels = null;
        for (int[] span : new int[][]{{0, 300}, {200, 400}, {900, 700}, {850, 700}, {1000, 100}, {700, 900}, {1700, 299}, {0, 90}}) {
            RadioJ2KData.Crop crop = RadioJ2KData.levelCrop(span[0], span[1], WIDTH, grid);
            check(crop.level() == level && crop.x() << level <= span[0] && (crop.x() + crop.width() << level) >= span[0] + span[1] && crop.x() + crop.width() <= width,
                    "Columns " + span[0] + "+" + span[1] + " of level " + level + ": " + crop);
            pixels = RadioJ2KData.decodeCrop(source, crop, previous, pixels);
            checkPixels(pixels, expected, crop.x(), 0, crop.width(), height, "Columns " + crop);
            previous = crop;
        }
    }

    private static void checkPixels(byte[] actual, int[][] expected, int x, int y, int width, int height, String what) {
        check(actual.length == width * height, what + ": " + actual.length + " pixels");
        for (int i = 0; i < actual.length; i++) {
            int value = Math.clamp(expected[y + i / width][x + i % width], -128, 127) + 128;
            check((actual[i] & 255) == value, what + ", pixel " + i % width + "," + i / width + ": " + (actual[i] & 255) + ", expected " + value);
        }
    }

    // The next lower resolution: the low band of the reversible 5/3 wavelet, columns first (ITU-T T.800, annex F).
    private static int[][] reduce(int[][] image) {
        return transpose(lowBand(transpose(lowBand(image))));
    }

    private static int[][] transpose(int[][] image) {
        int[][] result = new int[image[0].length][image.length];
        for (int y = 0; y < image.length; y++) {
            for (int x = 0; x < image[0].length; x++)
                result[x][y] = image[y][x];
        }
        return result;
    }

    private static int[][] lowBand(int[][] rows) {
        int length = rows.length, width = rows[0].length;
        int[][] result = new int[(length + 1) / 2][width];
        for (int x = 0; x < width; x++) {
            for (int n = 0; n < result.length; n++)
                result[n][x] = rows[2 * n][x] + (high(rows, x, 2 * n - 1) + high(rows, x, 2 * n + 1) + 2 >> 2);
        }
        return result;
    }

    private static int high(int[][] rows, int x, int row) {
        row = mirror(row, rows.length);
        return rows[row][x] - (rows[row - 1][x] + rows[mirror(row + 1, rows.length)][x] >> 1);
    }

    private static int mirror(int row, int length) {
        return row < 0 ? -row : row >= length ? 2 * (length - 1) - row : row;
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
