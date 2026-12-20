package org.helioviewer.jhv.image;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferUShort;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

import javax.imageio.ImageIO;

import org.helioviewer.jhv.image.lut.LUT;
import org.helioviewer.jhv.source.RasterSource;

public final class RasterSourceTest {

    private static final byte[] PNG_SIG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final int[] ADAM7_X0 = {0, 4, 0, 2, 0, 1, 0};
    private static final int[] ADAM7_Y0 = {0, 0, 4, 0, 2, 0, 1};
    private static final int[] ADAM7_DX = {8, 8, 4, 4, 2, 2, 1};
    private static final int[] ADAM7_DY = {8, 8, 8, 4, 4, 2, 2};

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("jhv-raster-test-");
        try {
            testGray8Png(dir);
            testGray16Png(dir);
            testGrayPngWithTrns(dir);
            testRgbAndRgbaPng(dir);
            testIndexed256PngAllFilters(dir);
            testIndexed256PngAdam7(dir);
            testIndexedShortAndSub8Png(dir);
            testPngTextMetadata(dir);
            testJpegGrayRgbAndComment(dir);
            testInvalidInputs(dir);
        } finally {
            try (Stream<Path> files = Files.list(dir)) {
                for (Path p : files.toList())
                    Files.deleteIfExists(p);
            }
            Files.deleteIfExists(dir);
        }
        System.out.println("PASS: RasterSource PNG/JPEG decoding, LUTs, metadata and error handling");
    }

    private static void testGray8Png(Path dir) throws Exception {
        Path path = dir.resolve("gray8.png");
        BufferedImage img = new BufferedImage(4, 3, BufferedImage.TYPE_BYTE_GRAY);
        byte[] expected = new byte[12];
        for (int i = 0; i < expected.length; i++) {
            int v = i * 21;
            expected[i] = (byte) v;
            img.getRaster().setSample(i % 4, i / 4, 0, v);
        }
        ImageIO.write(img, "png", path.toFile());

        RasterSource src = new RasterSource(path.toFile());
        assertEqual(4, src.levels(0).getLevel(0).width(), "gray8 width");
        assertEqual(3, src.levels(0).getLevel(0).height(), "gray8 height");
        if (src.lut() != null || src.xml(0) != null)
            throw new AssertionError("Unexpected LUT or XML on gray8 PNG");

        ImageBuffer raw = src.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (raw.format != ImageBuffer.Format.Gray8)
                throw new AssertionError("Expected Gray8, got " + raw.format);
            ByteBuffer buf = ((ByteBuffer) raw.buffer).duplicate();
            for (int i = 0; i < expected.length; i++)
                assertEqual(expected[i] & 0xFF, buf.get(i) & 0xFF, "gray8 pixel " + i);
        } finally {
            raw.free();
        }

        ImageBuffer filtered = src.decode(0, 0, ImageFilter.of(ImageFilter.Type.MGN, null), null, null);
        try {
            if (filtered.format != ImageBuffer.Format.Gray16F)
                throw new AssertionError("Expected filtered Gray16F, got " + filtered.format);
        } finally {
            filtered.free();
        }
    }

    private static void testGray16Png(Path dir) throws Exception {
        Path path = dir.resolve("gray16.png");
        BufferedImage img = new BufferedImage(4, 1, BufferedImage.TYPE_USHORT_GRAY);
        short[] samples = {0, (short) 0x1234, (short) 0x8000, (short) 0xFFFF};
        System.arraycopy(samples, 0, ((DataBufferUShort) img.getRaster().getDataBuffer()).getData(), 0, samples.length);
        ImageIO.write(img, "png", path.toFile());

        RasterSource src = new RasterSource(path.toFile());
        ImageBuffer decoded = src.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (decoded.format != ImageBuffer.Format.Gray16F)
                throw new AssertionError("Expected Gray16F, got " + decoded.format);
            ShortBuffer buf = ((ShortBuffer) decoded.buffer).duplicate();
            for (int i = 0; i < samples.length; i++) {
                short want = Float.floatToFloat16((samples[i] & 0xFFFF) / 65535f);
                assertEqual(want & 0xFFFF, buf.get(i) & 0xFFFF, "gray16 pixel " + i);
            }
        } finally {
            decoded.free();
        }
    }

    private static void testGrayPngWithTrns(Path dir) throws Exception {
        Path path = dir.resolve("gray-trns.png");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(PNG_SIG);
        writeChunk(out, "IHDR", ihdr(2, 1, 8, 0, 0));
        writeChunk(out, "tRNS", new byte[]{0, 42});
        writeChunk(out, "IDAT", deflate(new byte[]{0, 42, (byte) 200}));
        writeChunk(out, "IEND", new byte[0]);
        Files.write(path, out.toByteArray());

        RasterSource src = new RasterSource(path.toFile());
        ImageBuffer decoded = src.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (decoded.format != ImageBuffer.Format.RGBA32)
                throw new AssertionError("Expected RGBA32 for gray PNG with tRNS");
            ByteBuffer rgba = ((ByteBuffer) decoded.buffer).duplicate().order(ByteOrder.BIG_ENDIAN);
            assertEqual(0x00000000, rgba.getInt(), "gray tRNS transparent pixel");
            assertEqual(0xC8C8C8FF, rgba.getInt(), "gray tRNS opaque pixel");
        } finally {
            decoded.free();
        }
    }

    private static void testRgbAndRgbaPng(Path dir) throws Exception {
        Path rgbPath = dir.resolve("rgb.png");
        BufferedImage rgb = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        rgb.setRGB(0, 0, 0x112233);
        rgb.setRGB(1, 0, 0xAABBCC);
        ImageIO.write(rgb, "png", rgbPath.toFile());

        RasterSource rgbSrc = new RasterSource(rgbPath.toFile());
        ImageBuffer rgbBuf = rgbSrc.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (rgbBuf.format != ImageBuffer.Format.RGBA32)
                throw new AssertionError("Expected RGBA32 for RGB PNG");
            ByteBuffer rgba = ((ByteBuffer) rgbBuf.buffer).duplicate().order(ByteOrder.BIG_ENDIAN);
            assertEqual(0x112233FF, rgba.getInt(), "rgb pixel 0");
            assertEqual(0xAABBCCFF, rgba.getInt(), "rgb pixel 1");
        } finally {
            rgbBuf.free();
        }

        Path rgbaPath = dir.resolve("rgba.png");
        BufferedImage argb = new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB);
        argb.setRGB(0, 0, 2, 2, new int[]{0xFF123456, 0x80FF0080, 0x00FFFFFF, 0x40C08040}, 0, 2);
        ImageIO.write(argb, "png", rgbaPath.toFile());

        RasterSource rgbaSrc = new RasterSource(rgbaPath.toFile());
        ImageBuffer rgbaBuf = rgbaSrc.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            ByteBuffer rgba = ((ByteBuffer) rgbaBuf.buffer).duplicate().order(ByteOrder.BIG_ENDIAN);
            assertEqual(0x123456FF, rgba.getInt(), "rgba pixel 0");
            assertEqual(0x80004080, rgba.getInt(), "rgba pixel 1");
            assertEqual(0x00000000, rgba.getInt(), "rgba pixel 2");
            assertEqual(0x30201040, rgba.getInt(), "rgba pixel 3");
        } finally {
            rgbaBuf.free();
        }
    }

    private static void testIndexed256PngAllFilters(Path dir) throws Exception {
        int w = 17;
        int h = 10;
        byte[] indices = new byte[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++)
                indices[y * w + x] = (byte) ((x * 37 + y * 53 + x * y * 7) & 0xFF);
        }
        byte[] plte = rampPalette(256);

        ByteArrayOutputStream scanlines = new ByteArrayOutputStream();
        byte[] prev = new byte[w];
        for (int y = 0; y < h; y++) {
            int filterType = y % 5; // exercises None, Sub, Up, Average, Paeth
            byte[] row = Arrays.copyOfRange(indices, y * w, (y + 1) * w);
            scanlines.write(filterType);
            scanlines.write(filterRow(filterType, row, prev));
            prev = row;
        }
        byte[] compressed = deflate(scanlines.toByteArray());
        int split = compressed.length / 2;
        int trailerSplit = compressed.length - 4;

        Path path = dir.resolve("indexed-filters.png");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(PNG_SIG);
        writeChunk(out, "IHDR", ihdr(w, h, 8, 3, 0));
        writeChunk(out, "PLTE", plte);
        // Split across multiple IDAT chunks including an empty IDAT and a standalone 4-byte Adler-32 trailer
        writeChunk(out, "IDAT", new byte[0]);
        writeChunk(out, "IDAT", Arrays.copyOfRange(compressed, 0, split));
        writeChunk(out, "IDAT", Arrays.copyOfRange(compressed, split, trailerSplit));
        writeChunk(out, "IDAT", Arrays.copyOfRange(compressed, trailerSplit, compressed.length));
        writeChunk(out, "IEND", new byte[0]);
        Files.write(path, out.toByteArray());

        RasterSource src = new RasterSource(path.toFile());
        LUT lut = src.lut();
        if (lut == null)
            throw new AssertionError("Expected built-in LUT for 256-entry indexed PNG");
        ByteBuffer lutBytes = lut.rgba();
        assertEqual(256 * 4, lutBytes.remaining(), "LUT byte length");
        for (int i = 0; i < 256; i++) {
            assertEqual(plte[i * 3] & 0xFF, lutBytes.get(i * 4) & 0xFF, "LUT R " + i);
            assertEqual(plte[i * 3 + 1] & 0xFF, lutBytes.get(i * 4 + 1) & 0xFF, "LUT G " + i);
            assertEqual(plte[i * 3 + 2] & 0xFF, lutBytes.get(i * 4 + 2) & 0xFF, "LUT B " + i);
            assertEqual(255, lutBytes.get(i * 4 + 3) & 0xFF, "LUT A " + i);
        }

        ImageBuffer decoded = src.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (decoded.format != ImageBuffer.Format.Gray8)
                throw new AssertionError("Expected Gray8 for 256-entry indexed PNG");
            ByteBuffer buf = ((ByteBuffer) decoded.buffer).duplicate();
            for (int i = 0; i < indices.length; i++)
                assertEqual(indices[i] & 0xFF, buf.get(i) & 0xFF, "indexed pixel " + i);
        } finally {
            decoded.free();
        }
    }

    private static void testIndexed256PngAdam7(Path dir) throws Exception {
        for (int[] dims : new int[][]{{3, 3}, {19, 17}}) {
            int w = dims[0];
            int h = dims[1];
            byte[] indices = new byte[w * h];
            for (int i = 0; i < indices.length; i++)
                indices[i] = (byte) ((i * 29 + 13) & 0xFF);

            ByteArrayOutputStream scanlines = new ByteArrayOutputStream();
            for (int p = 0; p < 7; p++) {
                int x0 = ADAM7_X0[p];
                int y0 = ADAM7_Y0[p];
                if (w <= x0 || h <= y0)
                    continue;
                int dx = ADAM7_DX[p];
                int dy = ADAM7_DY[p];
                int passW = 1 + (w - 1 - x0) / dx;
                int passH = 1 + (h - 1 - y0) / dy;
                byte[] prev = new byte[passW];
                for (int y = 0; y < passH; y++) {
                    byte[] row = new byte[passW];
                    for (int x = 0; x < passW; x++)
                        row[x] = indices[(y0 + y * dy) * w + (x0 + x * dx)];
                    int filterType = (p + y) % 5;
                    scanlines.write(filterType);
                    scanlines.write(filterRow(filterType, row, prev));
                    prev = row;
                }
            }

            Path path = dir.resolve("adam7-" + w + "x" + h + ".png");
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(PNG_SIG);
            writeChunk(out, "IHDR", ihdr(w, h, 8, 3, 1));
            writeChunk(out, "PLTE", rampPalette(256));
            writeChunk(out, "IDAT", deflate(scanlines.toByteArray()));
            writeChunk(out, "IEND", new byte[0]);
            Files.write(path, out.toByteArray());

            RasterSource src = new RasterSource(path.toFile());
            if (src.lut() == null)
                throw new AssertionError("Expected LUT on Adam7 256-entry indexed PNG");
            ImageBuffer decoded = src.decode(0, 0, ImageFilter.NONE, null, null);
            try {
                if (decoded.format != ImageBuffer.Format.Gray8)
                    throw new AssertionError("Expected Gray8 on Adam7 indexed PNG");
                ByteBuffer buf = ((ByteBuffer) decoded.buffer).duplicate();
                for (int i = 0; i < indices.length; i++)
                    assertEqual(indices[i] & 0xFF, buf.get(i) & 0xFF, "adam7 " + w + "x" + h + " pixel " + i);
            } finally {
                decoded.free();
            }
        }
    }

    private static void testIndexedShortAndSub8Png(Path dir) throws Exception {
        // Short 8-bit palette pads to 256 entries by repeating the last color, matching JDK PNGImageReader.
        Path shortPath = dir.resolve("indexed-short.png");
        byte[] shortPlte = {10, 20, 30, (byte) 200, (byte) 150, 100};
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(PNG_SIG);
        writeChunk(out, "IHDR", ihdr(2, 1, 8, 3, 0));
        writeChunk(out, "PLTE", shortPlte);
        writeChunk(out, "IDAT", deflate(new byte[]{0, 0, 1}));
        writeChunk(out, "IEND", new byte[0]);
        Files.write(shortPath, out.toByteArray());

        RasterSource shortSrc = new RasterSource(shortPath.toFile());
        LUT lut = shortSrc.lut();
        if (lut == null)
            throw new AssertionError("Short 8-bit indexed PNG must keep padded 256-entry built-in LUT");
        ByteBuffer lutBytes = lut.rgba();
        assertEqual(256 * 4, lutBytes.remaining(), "short LUT padded size");
        assertEqual(10, lutBytes.get(0) & 0xFF, "short LUT[0] R");
        assertEqual(20, lutBytes.get(1) & 0xFF, "short LUT[0] G");
        assertEqual(30, lutBytes.get(2) & 0xFF, "short LUT[0] B");
        assertEqual(200, lutBytes.get(255 * 4) & 0xFF, "short LUT[255] padded R");
        assertEqual(150, lutBytes.get(255 * 4 + 1) & 0xFF, "short LUT[255] padded G");
        assertEqual(100, lutBytes.get(255 * 4 + 2) & 0xFF, "short LUT[255] padded B");
        assertEqual(255, lutBytes.get(255 * 4 + 3) & 0xFF, "short LUT[255] padded A");

        ImageBuffer shortBuf = shortSrc.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (shortBuf.format != ImageBuffer.Format.Gray8)
                throw new AssertionError("Expected Gray8 for short 8-bit indexed PNG");
            ByteBuffer pixels = ((ByteBuffer) shortBuf.buffer).duplicate();
            assertEqual(0, pixels.get(0) & 0xFF, "short indexed pixel 0");
            assertEqual(1, pixels.get(1) & 0xFF, "short indexed pixel 1");
        } finally {
            shortBuf.free();
        }

        // 8-bit indexed PNG with tRNS (lengths 1, 2 and 256) and gAMA still decodes raw Gray8 indices via STB.
        byte[] fullPlte = rampPalette(256);
        byte[] trns256 = new byte[256];
        Arrays.fill(trns256, (byte) 200);
        for (byte[] trns : new byte[][]{{0}, {0, (byte) 128}, trns256}) {
            Path trnsPath = dir.resolve("indexed-8bit-trns-" + trns.length + ".png");
            ByteArrayOutputStream outTrns = new ByteArrayOutputStream();
            outTrns.write(PNG_SIG);
            writeChunk(outTrns, "IHDR", ihdr(2, 1, 8, 3, 0));
            writeChunk(outTrns, "gAMA", new byte[]{0, 0, (byte) 0xB1, (byte) 0x8F});
            writeChunk(outTrns, "PLTE", fullPlte);
            writeChunk(outTrns, "tRNS", trns);
            writeChunk(outTrns, "IDAT", deflate(new byte[]{0, 0, 1}));
            writeChunk(outTrns, "IEND", new byte[0]);
            Files.write(trnsPath, outTrns.toByteArray());

            RasterSource trnsSrc = new RasterSource(trnsPath.toFile());
            if (trnsSrc.lut() == null)
                throw new AssertionError("8-bit indexed PNG with tRNS must keep built-in LUT");
            ImageBuffer trnsBuf = trnsSrc.decode(0, 0, ImageFilter.NONE, null, null);
            try {
                if (trnsBuf.format != ImageBuffer.Format.Gray8)
                    throw new AssertionError("Expected Gray8 for 8-bit indexed PNG with tRNS");
                ByteBuffer pixels = ((ByteBuffer) trnsBuf.buffer).duplicate();
                assertEqual(0, pixels.get(0) & 0xFF, "8-bit indexed tRNS pixel 0");
                assertEqual(1, pixels.get(1) & 0xFF, "8-bit indexed tRNS pixel 1");
            } finally {
                trnsBuf.free();
            }
        }

        // Sub-8-bit indexed PNG expands to RGBA32 (matching HEAD's TYPE_BYTE_BINARY -> RGBA32 path).
        Path bit4Path = dir.resolve("indexed-4bit.png");
        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        out2.write(PNG_SIG);
        writeChunk(out2, "IHDR", ihdr(2, 1, 4, 3, 0));
        writeChunk(out2, "PLTE", shortPlte);
        writeChunk(out2, "tRNS", new byte[]{(byte) 0xFF, (byte) 0x80});
        writeChunk(out2, "IDAT", deflate(new byte[]{0, 0x01})); // pixel 0 = index 0, pixel 1 = index 1
        writeChunk(out2, "IEND", new byte[0]);
        Files.write(bit4Path, out2.toByteArray());

        RasterSource bit4Src = new RasterSource(bit4Path.toFile());
        if (bit4Src.lut() != null)
            throw new AssertionError("4-bit indexed PNG should decode as RGBA32 without built-in LUT");
        ImageBuffer bit4Buf = bit4Src.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (bit4Buf.format != ImageBuffer.Format.RGBA32)
                throw new AssertionError("Expected RGBA32 for 4-bit indexed PNG");
            ByteBuffer rgba = ((ByteBuffer) bit4Buf.buffer).duplicate().order(ByteOrder.BIG_ENDIAN);
            assertEqual(0x0A141EFF, rgba.getInt(), "4-bit indexed pixel 0");
            assertEqual(0x644B3280, rgba.getInt(), "4-bit indexed pixel 1 premultiplied");
        } finally {
            bit4Buf.free();
        }
    }

    private static void testPngTextMetadata(Path dir) throws Exception {
        String xml = "<meta><fits><DATE-OBS>2026-01-02T03:04:05</DATE-OBS></fits></meta>";

        // tEXt after IDAT
        Path textPath = dir.resolve("meta-text.png");
        writeMinimalGrayPngWithChunk(textPath, "tEXt", concat("xml\0".getBytes(StandardCharsets.ISO_8859_1), xml.getBytes(StandardCharsets.ISO_8859_1)), true);
        if (!xml.equals(new RasterSource(textPath.toFile()).xml(0)))
            throw new AssertionError("PNG tEXt metadata mismatch");

        // zTXt
        Path ztxtPath = dir.resolve("meta-ztxt.png");
        writeMinimalGrayPngWithChunk(ztxtPath, "zTXt", concat("xml\0\0".getBytes(StandardCharsets.ISO_8859_1), deflate(xml.getBytes(StandardCharsets.ISO_8859_1))), false);
        if (!xml.equals(new RasterSource(ztxtPath.toFile()).xml(0)))
            throw new AssertionError("PNG zTXt metadata mismatch");

        // iTXt uncompressed (UTF-8)
        String utf8Xml = "<meta>Sol\u2609</meta>";
        Path itxtRawPath = dir.resolve("meta-itxt-raw.png");
        writeMinimalGrayPngWithChunk(itxtRawPath, "iTXt", concat("xml\0\0\0en\0\0".getBytes(StandardCharsets.ISO_8859_1), utf8Xml.getBytes(StandardCharsets.UTF_8)), false);
        if (!utf8Xml.equals(new RasterSource(itxtRawPath.toFile()).xml(0)))
            throw new AssertionError("PNG uncompressed iTXt metadata mismatch");

        // iTXt compressed (UTF-8)
        Path itxtZPath = dir.resolve("meta-itxt-z.png");
        writeMinimalGrayPngWithChunk(itxtZPath, "iTXt", concat("xml\0\1\0\0\0".getBytes(StandardCharsets.ISO_8859_1), deflate(utf8Xml.getBytes(StandardCharsets.UTF_8))), false);
        if (!utf8Xml.equals(new RasterSource(itxtZPath.toFile()).xml(0)))
            throw new AssertionError("PNG compressed iTXt metadata mismatch");

        // Priority order: tEXt > iTXt > zTXt regardless of chunk order in file
        Path mixed1 = dir.resolve("meta-mixed-text-wins.png");
        ByteArrayOutputStream out1 = new ByteArrayOutputStream();
        out1.write(PNG_SIG);
        writeChunk(out1, "IHDR", ihdr(1, 1, 8, 0, 0));
        writeChunk(out1, "zTXt", concat("software\0\0".getBytes(StandardCharsets.ISO_8859_1), deflate("ztxt-val".getBytes(StandardCharsets.ISO_8859_1))));
        writeChunk(out1, "iTXt", "software\0\0\0\0\0itxt-val".getBytes(StandardCharsets.UTF_8));
        writeChunk(out1, "IDAT", deflate(new byte[]{0, 42}));
        writeChunk(out1, "tEXt", concat("xml\0".getBytes(StandardCharsets.ISO_8859_1), xml.getBytes(StandardCharsets.ISO_8859_1)));
        writeChunk(out1, "IEND", new byte[0]);
        Files.write(mixed1, out1.toByteArray());
        if (!xml.equals(new RasterSource(mixed1.toFile()).xml(0)))
            throw new AssertionError("PNG tEXt must take priority over earlier zTXt/iTXt");

        Path mixed2 = dir.resolve("meta-mixed-itxt-wins.png");
        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        out2.write(PNG_SIG);
        writeChunk(out2, "IHDR", ihdr(1, 1, 8, 0, 0));
        writeChunk(out2, "zTXt", concat("software\0\0".getBytes(StandardCharsets.ISO_8859_1), deflate("ztxt-val".getBytes(StandardCharsets.ISO_8859_1))));
        writeChunk(out2, "iTXt", concat("xml\0\0\0\0\0".getBytes(StandardCharsets.ISO_8859_1), utf8Xml.getBytes(StandardCharsets.UTF_8)));
        writeChunk(out2, "IDAT", deflate(new byte[]{0, 42}));
        writeChunk(out2, "IEND", new byte[0]);
        Files.write(mixed2, out2.toByteArray());
        if (!utf8Xml.equals(new RasterSource(mixed2.toFile()).xml(0)))
            throw new AssertionError("PNG iTXt must take priority over earlier zTXt");

        // Empty compressed zTXt
        Path emptyZtxtPath = dir.resolve("meta-ztxt-empty.png");
        writeMinimalGrayPngWithChunk(emptyZtxtPath, "zTXt", concat("xml\0\0".getBytes(StandardCharsets.ISO_8859_1), deflate(new byte[0])), false);
        if (!"".equals(new RasterSource(emptyZtxtPath.toFile()).xml(0)))
            throw new AssertionError("Empty PNG zTXt metadata mismatch");

        // Malformed zTXt should log and leave xml null without failing open
        Path badTextPath = dir.resolve("meta-bad.png");
        writeMinimalGrayPngWithChunk(badTextPath, "zTXt", new byte[]{'x', 0, 0, 1, 2, 3}, false);
        RasterSource badTextSrc = new RasterSource(badTextPath.toFile());
        if (badTextSrc.xml(0) != null)
            throw new AssertionError("Malformed zTXt should produce null xml");
    }

    private static void testJpegGrayRgbAndComment(Path dir) throws Exception {
        Path grayPath = dir.resolve("gray.jpg");
        BufferedImage gray = new BufferedImage(8, 8, BufferedImage.TYPE_BYTE_GRAY);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++)
                gray.getRaster().setSample(x, y, 0, 180);
        }
        ImageIO.write(gray, "jpeg", grayPath.toFile());

        RasterSource graySrc = new RasterSource(grayPath.toFile());
        ImageBuffer grayBuf = graySrc.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (grayBuf.format != ImageBuffer.Format.Gray8 || grayBuf.width != 8 || grayBuf.height != 8)
                throw new AssertionError("Expected 8x8 Gray8 for grayscale JPEG");
            int sample = ((ByteBuffer) grayBuf.buffer).get(0) & 0xFF;
            if (Math.abs(sample - 180) > 5)
                throw new AssertionError("Unexpected grayscale JPEG value: " + sample);
        } finally {
            grayBuf.free();
        }

        Path rgbPath = dir.resolve("rgb.jpg");
        BufferedImage rgb = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 8; x++)
                rgb.setRGB(x, y, 0x2080E0);
        }
        ByteArrayOutputStream jpegBytes = new ByteArrayOutputStream();
        ImageIO.write(rgb, "jpeg", jpegBytes);
        // Verify ISO-8859-1 decoding and scanning past SOS up to EOI
        String comment = "<meta><source>caf\u00E9</source></meta>";
        byte[] withCom = insertJpegCommentBeforeEoi(jpegBytes.toByteArray(), comment);
        Files.write(rgbPath, withCom);

        RasterSource rgbSrc = new RasterSource(rgbPath.toFile());
        if (!comment.equals(rgbSrc.xml(0)))
            throw new AssertionError("JPEG COM metadata mismatch: " + rgbSrc.xml(0));
        ImageBuffer rgbBuf = rgbSrc.decode(0, 0, ImageFilter.NONE, null, null);
        try {
            if (rgbBuf.format != ImageBuffer.Format.RGBA32)
                throw new AssertionError("Expected RGBA32 for RGB JPEG");
            ByteBuffer pixels = ((ByteBuffer) rgbBuf.buffer).duplicate();
            assertEqual(255, pixels.get(3) & 0xFF, "JPEG alpha");
        } finally {
            rgbBuf.free();
        }
    }

    private static void testInvalidInputs(Path dir) throws Exception {
        Path empty = dir.resolve("empty.png");
        Files.write(empty, new byte[0]);
        expectFailure(() -> new RasterSource(empty.toFile()), "empty file");

        Path garbage = dir.resolve("garbage.bin");
        Files.writeString(garbage, "not an image at all");
        expectFailure(() -> new RasterSource(garbage.toFile()), "garbage file");

        // Missing IEND
        Path noIend = dir.resolve("no-iend.png");
        ByteArrayOutputStream out0 = new ByteArrayOutputStream();
        out0.write(PNG_SIG);
        writeChunk(out0, "IHDR", ihdr(1, 1, 8, 0, 0));
        writeChunk(out0, "IDAT", deflate(new byte[]{0, 42}));
        Files.write(noIend, out0.toByteArray());
        expectFailure(() -> new RasterSource(noIend.toFile()), "missing IEND");

        // PLTE after IDAT
        Path latePlte = dir.resolve("late-plte.png");
        ByteArrayOutputStream out1 = new ByteArrayOutputStream();
        out1.write(PNG_SIG);
        writeChunk(out1, "IHDR", ihdr(1, 1, 8, 3, 0));
        writeChunk(out1, "IDAT", deflate(new byte[]{0, 0}));
        writeChunk(out1, "PLTE", rampPalette(256));
        writeChunk(out1, "IEND", new byte[0]);
        Files.write(latePlte, out1.toByteArray());
        expectFailure(() -> new RasterSource(latePlte.toFile()), "PLTE after IDAT");

        // Truncated indexed PNG scanlines
        Path truncatedPng = dir.resolve("truncated.png");
        ByteArrayOutputStream out2 = new ByteArrayOutputStream();
        out2.write(PNG_SIG);
        writeChunk(out2, "IHDR", ihdr(4, 4, 8, 3, 0));
        writeChunk(out2, "PLTE", rampPalette(256));
        writeChunk(out2, "IDAT", deflate(new byte[]{0, 1, 2}));
        writeChunk(out2, "IEND", new byte[0]);
        Files.write(truncatedPng, out2.toByteArray());
        RasterSource truncSrc = new RasterSource(truncatedPng.toFile());
        expectFailure(() -> truncSrc.decode(0, 0, ImageFilter.NONE, null, null), "truncated indexed PNG");

        // Corrupt zlib stream inside indexed PNG
        Path badZlib = dir.resolve("bad-zlib.png");
        ByteArrayOutputStream out3 = new ByteArrayOutputStream();
        out3.write(PNG_SIG);
        writeChunk(out3, "IHDR", ihdr(1, 1, 8, 3, 0));
        writeChunk(out3, "PLTE", rampPalette(256));
        writeChunk(out3, "IDAT", new byte[]{0x78, (byte) 0x9C, (byte) 0xFF, (byte) 0xFF});
        writeChunk(out3, "IEND", new byte[0]);
        Files.write(badZlib, out3.toByteArray());
        RasterSource badZlibSrc = new RasterSource(badZlib.toFile());
        expectFailure(() -> badZlibSrc.decode(0, 0, ImageFilter.NONE, null, null), "corrupt indexed PNG zlib");
    }

    private static void writeMinimalGrayPngWithChunk(Path path, String chunkType, byte[] chunkData, boolean afterIdat) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(PNG_SIG);
        writeChunk(out, "IHDR", ihdr(1, 1, 8, 0, 0));
        if (!afterIdat)
            writeChunk(out, chunkType, chunkData);
        writeChunk(out, "IDAT", deflate(new byte[]{0, 42}));
        if (afterIdat)
            writeChunk(out, chunkType, chunkData);
        writeChunk(out, "IEND", new byte[0]);
        Files.write(path, out.toByteArray());
    }

    private static byte[] insertJpegCommentBeforeEoi(byte[] jpeg, String comment) {
        if (jpeg.length < 4 || (jpeg[jpeg.length - 2] & 0xFF) != 0xFF || (jpeg[jpeg.length - 1] & 0xFF) != 0xD9)
            throw new AssertionError("Expected JPEG ending with EOI");
        byte[] comBytes = comment.getBytes(StandardCharsets.ISO_8859_1);
        int segLen = comBytes.length + 2;
        byte[] result = new byte[jpeg.length + 2 + segLen];
        int insertAt = jpeg.length - 2;
        System.arraycopy(jpeg, 0, result, 0, insertAt);
        result[insertAt] = (byte) 0xFF;
        result[insertAt + 1] = (byte) 0xFE;
        result[insertAt + 2] = (byte) (segLen >>> 8);
        result[insertAt + 3] = (byte) segLen;
        System.arraycopy(comBytes, 0, result, insertAt + 4, comBytes.length);
        result[result.length - 2] = (byte) 0xFF;
        result[result.length - 1] = (byte) 0xD9;
        return result;
    }

    private static byte[] ihdr(int w, int h, int bitDepth, int colorType, int interlace) {
        ByteBuffer buf = ByteBuffer.allocate(13).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(w).putInt(h).put((byte) bitDepth).put((byte) colorType).put((byte) 0).put((byte) 0).put((byte) interlace);
        return buf.array();
    }

    private static byte[] rampPalette(int count) {
        byte[] plte = new byte[count * 3];
        for (int i = 0; i < count; i++) {
            plte[i * 3] = (byte) i;
            plte[i * 3 + 1] = (byte) ((i * 3) & 0xFF);
            plte[i * 3 + 2] = (byte) (255 - i);
        }
        return plte;
    }

    private static byte[] filterRow(int filterType, byte[] row, byte[] prev) {
        byte[] out = new byte[row.length];
        for (int x = 0; x < row.length; x++) {
            int raw = row[x] & 0xFF;
            int a = x > 0 ? row[x - 1] & 0xFF : 0;
            int b = prev[x] & 0xFF;
            int c = x > 0 ? prev[x - 1] & 0xFF : 0;
            int pred = switch (filterType) {
                case 0 -> 0;
                case 1 -> a;
                case 2 -> b;
                case 3 -> (a + b) >>> 1;
                case 4 -> {
                    int pa = Math.abs(b - c);
                    int pb = Math.abs(a - c);
                    int pc = Math.abs(a + b - 2 * c);
                    yield pa <= pb && pa <= pc ? a : (pb <= pc ? b : c);
                }
                default -> throw new IllegalArgumentException();
            };
            out[x] = (byte) (raw - pred);
        }
        return out;
    }

    private static void writeChunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer len = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(data.length);
        out.write(len.array());
        out.write(typeBytes);
        out.write(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        ByteBuffer crcBuf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt((int) crc.getValue());
        out.write(crcBuf.array());
    }

    private static byte[] deflate(byte[] input) {
        Deflater deflater = new Deflater();
        try {
            deflater.setInput(input);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            while (!deflater.finished()) {
                int n = deflater.deflate(buf);
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = Arrays.copyOf(a, a.length + b.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void expectFailure(Action action, String label) {
        try {
            action.run();
        } catch (Exception expected) {
            return;
        }
        throw new AssertionError("Expected failure for " + label);
    }

    private static void assertEqual(int expected, int actual, String label) {
        if (expected != actual)
            throw new AssertionError(label + ": expected " + expected + ", got " + actual);
    }

}
