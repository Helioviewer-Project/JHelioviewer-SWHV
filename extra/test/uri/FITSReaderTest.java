package org.helioviewer.jhv.source;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.lang.management.BufferPoolMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;

import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.image.ClipSet;
import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.image.ImageFilter;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.metadata.DetectorMask;

import org.json.JSONArray;
import org.json.JSONObject;

import nom.tam.fits.BasicHDU;
import nom.tam.fits.Fits;
import nom.tam.fits.FitsFactory;
import nom.tam.image.compression.hdu.CompressedImageHDU;

public final class FITSReaderTest {

    private static final Path data = Path.of("extra/test/data/fits");

    public static void main(String[] args) throws Exception {
        Platform.init();
        Directories.createCacheDirs();
        FitsFactory.setUseHierarch(true);
        FitsFactory.setLongStringsEnabled(true);
        BufferPoolMXBean mapped = ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class).stream()
                .filter(pool -> pool.getName().equals("mapped")).findFirst().orElseThrow();
        long maps = mapped.getCount();
        JSONArray fixtures = new JSONObject(Files.readString(data.resolve("manifest.json"))).getJSONArray("images");
        for (int i = 0; i < fixtures.length(); i++) {
            JSONObject fixture = fixtures.getJSONObject(i);
            Path path = data.resolve(fixture.getString("file"));
            int bitpix = fixture.getInt("bitpix"), width = fixture.getInt("width"), height = fixture.getInt("height");
            int hdu = fixture.getInt("hdu"), planes = fixture.getInt("planes");
            ByteBuffer expected = ByteBuffer.wrap(Files.readAllBytes(data.resolve(path.getFileName().toString().replace(".fits", ".raw"))))
                    .order(ByteOrder.LITTLE_ENDIAN);
            try (Fits headers = new Fits(path.toFile())) {
                for (BasicHDU<?> image : headers.read()) {
                    if (image.getData() != null && image.getData().getSize() > 0 && !image.getData().isDeferred())
                        throw new AssertionError("Header scan loaded pixels: " + path);
                }
            }
            for (int plane = 0; plane < planes; plane++) {
                try (Arena arena = Arena.ofShared()) {
                    MemorySegment pixels = FITSReader.read(arena, path, hdu, bitpix, width, height, plane, tileRows(path, hdu, height), 1, 1);
                    if (!pixels.isNative() || pixels.byteSize() != (long) width * height * Float.BYTES || mapped.getCount() != maps)
                        throw new AssertionError("Expected native pixels independent of the file mapping: " + path);
                    for (int j = 0; j < width * height; j++)
                        compareOne(pixels, j, expected, plane * width * height + j, bitpix);
                    MemorySegment sampled = FITSReader.read(arena, path, hdu, bitpix, width, height, plane, 1, 3, 4);
                    for (int y = 0, index = 0; y < height; y += 4)
                        for (int x = 0; x < width; x += 3)
                            compareOne(sampled, index++, expected, plane * width * height + y * width + x, bitpix);
                }
            }
            if (mapped.getCount() != maps)
                throw new AssertionError("Mapping leaked after " + path);
            System.out.println("PASS raw/subset planes: " + path.getFileName());
        }
        checkInfinities();
        checkScaling();
        checkSparseClipping();
        checkLargeClippingSample();
        checkDisplayCurves();
        checkFaintAsinh("PUNCH_L3_CAM_20260425001600_v0k.fits");
        checkFaintAsinh("psp_L3_wispr_20231227T150508_V1_1211.fits");
        checkScalingMode();
        checkSelection();
        checkMixedImages();
        checkCoupledCube();
        FITSSource ccor = new FITSSource(data.getParent().resolve("CCOR2_1A_20260902T211514_V00_NC.fits").toFile());
        try {
            // Astropy excludes the missing pixels that the old NTF decoder turned into zeros.
            if (!new ClipSet.Range(0f, 2.8012987e-8f).equals(ccor.clipSet().percentile05()))
                throw new AssertionError("CCOR2 missing pixels changed the 0.5% clipping range");
        } finally {
            ccor.close();
        }
        Path directory = Files.createTempDirectory("jhv-fits-Å-[0]+-");
        try {
            Path imagePath = directory.resolve("image Å [0](raw)+1.fits");
            Files.copy(data.resolve("integer32.fits"), imagePath);
            FITSSource named = new FITSSource(imagePath.toFile());
            named.close();
            Files.delete(imagePath);
            Path gzip = directory.resolve("image.fits.gz");
            try (GZIPOutputStream output = new GZIPOutputStream(Files.newOutputStream(gzip))) {
                Files.copy(data.resolve("integer32.fits"), output);
            }
            long before = stagedFiles();
            FITSSource source = new FITSSource(gzip.toFile());
            ImageProcessingSettings.FITSParameters settings = new ImageProcessingSettings(() -> {}).fitsParameters();
            try (ImageBufferOwner image = new ImageBufferOwner(source.decode(0, 0, ImageFilter.NONE, settings, settings.clipRange(source.clipSet())))) {
                if (image.buffer.width != 70 || image.buffer.height != 35)
                    throw new AssertionError("Image dimensions");
            }
            source.close();
            source.close();
            try {
                source.decode(0, 0, ImageFilter.NONE, settings, settings.clipRange(source.clipSet()));
                throw new AssertionError("Closed source accepted a decode");
            } catch (IllegalStateException expected) {
                // A closed source cannot reopen or map its staged input.
            }
            if (stagedFiles() != before)
                throw new AssertionError("gzip staging leaked");
            try {
                try (GZIPOutputStream output = new GZIPOutputStream(Files.newOutputStream(gzip))) {
                    output.write(new byte[4000]);
                }
                new FITSSource(gzip.toFile());
                throw new AssertionError("Invalid FITS input accepted");
            } catch (Exception expected) {
                if (stagedFiles() != before)
                    throw new AssertionError("Failed constructor leaked gzip staging");
            }
            Files.delete(gzip);
            Path brokenGzip = directory.resolve("broken.fits.gz");
            Files.write(brokenGzip, new byte[]{0x1f, (byte) 0x8b});
            try {
                new FITSSource(brokenGzip.toFile());
                throw new AssertionError("Broken gzip header accepted");
            } catch (IOException expected) {
                if (stagedFiles() != before)
                    throw new AssertionError("Broken gzip header leaked staging");
            }
            Files.delete(brokenGzip);
            Path truncated = directory.resolve("truncated.fits");
            Files.write(truncated, new byte[4000]);
            try (Arena arena = Arena.ofShared()) {
                FITSReader.read(arena, truncated, 1, 16, 70, 35, 0, 1, 1, 1);
                throw new AssertionError("Malformed input accepted");
            } catch (IllegalArgumentException expected) {
                if (mapped.getCount() != maps)
                    throw new AssertionError("Failed read leaked mapping");
            }
            Files.delete(truncated);
        } finally {
            try (Stream<Path> files = Files.list(directory)) {
                for (Path file : files.toList())
                    Files.deleteIfExists(file);
            }
            Files.delete(directory);
        }
        DetectorMask.loadBuiltins();
        if (DetectorMask.EUI_OCCULTED == DetectorMask.NONE)
            throw new AssertionError("Packaged EUI detector mask did not load");
        ImageBuffer mask = DetectorMask.EUI_OCCULTED.getImageBuffer();
        byte[] bytes = new byte[mask.width * mask.height];
        ((ByteBuffer) mask.buffer).get(0, bytes);
        // Astropy reference for the actual packaged mask, with JHV's Y reversal.
        if (!digest(bytes).equals("e7f7b98f09886bebd6188ad1e6ea215f4e91baa3b33a0fb656ae9bf2c763f456"))
            throw new AssertionError("Packaged EUI detector mask pixels/orientation");
        if (mapped.getCount() != maps)
            throw new AssertionError("Mapping leak");
        System.out.println("PASS paths, gzip/error cleanup, CCOR2 clipping, and detector mask");
    }

    private static void checkScaling() throws Exception {
        Path path = Files.createTempFile("jhv-scaled-pixels-", ".fits");
        try (Arena arena = Arena.ofShared()) {
            try (Fits fits = new Fits()) {
                BasicHDU<?> image = Fits.makeHDU(new short[][]{{0, 1, 2, 3}, {4, 5, 6, 7}, {8, 9, 10, 11}, {12, 13, 14, 15}});
                image.getHeader().addValue("BZERO", 10, null);
                image.getHeader().addValue("BSCALE", -2, null);
                image.getHeader().addValue("BLANK", 2, null);
                fits.addHDU(image);
                fits.write(path.toFile());
            }
            MemorySegment pixels = FITSReader.read(arena, path, 1, 16, 4, 4, 0, 4, 1, 1);
            for (int i = 0; i < 16; i++) {
                float value = pixels.getAtIndex(ValueLayout.JAVA_FLOAT, i);
                if (i == 2 ? !Float.isNaN(value) : value != 10 - 2 * i)
                    throw new AssertionError("CFITSIO scaling or integer BLANK conversion");
            }
            ClipSet clips = FITSData.calculateClipSet(pixels, 1);
            if (!new ClipSet.Range(-20, 10).equals(clips.percentile05()))
                throw new AssertionError("Clipping must use scaled finite pixels");
            float[] extremes = {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY,
                    -3e9f, (float) Integer.MIN_VALUE, -2e9f, -1e9f, 0, 1, 2, 3, 4, 5, Float.MAX_VALUE};
            clips = FITSData.calculateClipSet(MemorySegment.ofArray(extremes), 1);
            if (!new ClipSet.Range(-3e9f, Float.MAX_VALUE).equals(clips.percentile05()))
                throw new AssertionError("Finite values must not collide with undefined-pixel sentinels");
        } finally {
            Files.delete(path);
        }
        System.out.println("PASS scaled float pixels, BLANK and finite-only clipping");
    }

    private static void checkDisplayCurves() {
        MemorySegment pixels = MemorySegment.ofArray(new float[]{-1, 0, 128, 256, 257});
        FITSData image = new FITSData(5, 1, -32, null);
        ClipSet.Range clip = new ClipSet.Range(0, 256);
        ImageProcessingSettings settings = new ImageProcessingSettings(() -> {});
        settings.setGamma(.5);
        settings.setBeta(.125);
        settings.setAlpha(100);
        for (ImageProcessingSettings.ScalingMode mode : ImageProcessingSettings.ScalingMode.values()) {
            settings.setScalingMode(mode);
            double midpoint = switch (mode) {
                case Gamma -> Math.sqrt(.5);
                // With beta = 1/8 the midpoint is asinh(16) / asinh(32).
                case Beta -> Math.log(16 + Math.hypot(16, 1)) / Math.log(32 + Math.hypot(32, 1));
                case Alpha -> Math.log(51) / Math.log(101);
            };
            try (ImageBuffer.WriteBuffer output = image.createBuffer(clip)) {
                image.writePixels(pixels, output, settings.fitsParameters(), clip);
                ShortBuffer values = output.shortBuffer();
                if (values.get(0) != 0 || values.get(1) != 0 || values.get(2) != Float.floatToFloat16((float) midpoint)
                        || Float.float16ToFloat(values.get(3)) != 1 || Float.float16ToFloat(values.get(4)) != 1)
                    throw new AssertionError("Wrong midpoint or clipping endpoints for " + mode);
            }
        }
    }

    private static void checkSparseClipping() throws Exception {
        Path path = Files.createTempFile("jhv-sparse-", ".fits");
        try {
            // On a 1024-wide image the grid visits every fourth column. Only the second plane
            // has any finite samples on that grid, and it has just nine.
            float[][][] planes = new float[3][1][1024];
            for (float[][] plane : planes)
                Arrays.fill(plane[0], Float.NaN);
            for (int i = 0; i < 400; i++) {
                planes[0][0][2 * i + 1] = i;
                planes[1][0][i < 9 ? 4 * i : 2 * i + 1] = i + 100;
            }
            try (Fits fits = new Fits()) {
                fits.addHDU(Fits.makeHDU(planes));
                fits.addHDU(Fits.makeHDU(new float[][]{{1, 2, 3}, {4, 5, 6}, {7, 8, 9}}));
                fits.write(path.toFile());
            }
            ImageProcessingSettings.FITSParameters settings = new ImageProcessingSettings(() -> {}).fitsParameters();
            for (int plane = 0; plane < 3; plane++) {
                FITSSource source = new FITSSource(path.toFile(), new ImageProcessingSettings.FITSSelection(0, plane));
                try {
                    ClipSet clips = source.clipSet();
                    if (plane == 2) {
                        if (settings.clipRange(clips) != null)
                            throw new AssertionError("An all-NaN plane contributed a clipping range");
                        continue;
                    }
                    int offset = plane * 100;
                    if (!new ClipSet(new ClipSet.Range(offset, offset + 399), new ClipSet.Range(offset + 2, offset + 398)).equals(clips))
                        throw new AssertionError("Sparse plane " + plane + " lost finite pixels: " + clips);
                    try (ImageBufferOwner image = new ImageBufferOwner(source.decode(0, 0, ImageFilter.NONE, settings, settings.clipRange(clips)))) {
                        ShortBuffer pixels = (ShortBuffer) image.buffer.buffer;
                        float midtone = Float.float16ToFloat(pixels.get(401));
                        if (pixels.get(800) != 0 || !(midtone > 0 && midtone < 1) || Float.float16ToFloat(pixels.get(799)) != 1)
                            throw new AssertionError("Sparse image lost its background, midtone or peak");
                    }
                } finally {
                    source.close();
                }
            }
            FITSSource tiny = new FITSSource(path.toFile(), new ImageProcessingSettings.FITSSelection(1, 0));
            try {
                if (!new ClipSet.Range(1, 9).equals(settings.clipRange(tiny.clipSet())))
                    throw new AssertionError("Small images must use all available pixels");
            } finally {
                tiny.close();
            }
        } finally {
            Files.delete(path);
        }
    }

    private static void checkLargeClippingSample() {
        // A grid can miss an entire band of finite pixels. Later pixels must
        // still contribute once the percentile array fills up.
        float[] values = new float[1024 * 512];
        Arrays.fill(values, 0, values.length / 2, 1);
        for (int i = values.length / 2; i < values.length; i++)
            values[i] = i;
        MemorySegment pixels = MemorySegment.ofArray(values);
        ClipSet clips = FITSData.calculateClipSet(pixels, 1);
        if (clips.percentile05().lower() != 1 || clips.percentile05().upper() < 500_000
                || !clips.equals(FITSData.calculateClipSet(pixels, 1)))
            throw new AssertionError("Large clipping samples must cover the whole plane and repeat on reload");
    }

    private static void checkFaintAsinh(String filename) throws Exception {
        FITSSource source = new FITSSource(data.getParent().resolve(filename).toFile());
        try {
            ImageProcessingSettings settings = new ImageProcessingSettings(() -> {});
            settings.setClippingMode(ImageProcessingSettings.ClippingMode.Percentile05);
            settings.setGamma(1);
            ImageProcessingSettings.FITSParameters linear = settings.fitsParameters();
            settings.setScalingMode(ImageProcessingSettings.ScalingMode.Beta);
            settings.setBeta(ImageProcessingSettings.ScalingMode.Beta.valueOf(12));
            ImageProcessingSettings.FITSParameters asinh = settings.fitsParameters();
            ClipSet.Range clip = asinh.clipRange(source.clipSet());
            // These radiances are so small that asinh(x) and x agree at display precision.
            try (ImageBufferOwner expected = new ImageBufferOwner(source.decode(0, 0, ImageFilter.NONE, linear, clip));
                 ImageBufferOwner actual = new ImageBufferOwner(source.decode(0, 0, ImageFilter.NONE, asinh, clip))) {
                if (actual.buffer.format != ImageBuffer.Format.Gray16F || !actual.buffer.buffer.equals(expected.buffer.buffer))
                    throw new AssertionError("Asinh lost faint intensities in " + filename);
            }
        } finally {
            source.close();
        }
    }

    private static void checkInfinities() throws Exception {
        for (boolean wide : new boolean[]{false, true}) {
            Path path = Files.createTempFile("jhv-infinite-pixels-", ".fits");
            try (Arena arena = Arena.ofShared()) {
                try (Fits fits = new Fits()) {
                    Object values = wide ? new double[][]{{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, .5}}
                            : new float[][]{{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, .5f}};
                    BasicHDU<?> image = Fits.makeHDU(values);
                    image.getHeader().addValue("HV_DMIN", 0.0, null);
                    image.getHeader().addValue("HV_DMAX", 1.0, null);
                    fits.addHDU(image);
                    fits.write(path.toFile());
                }
                MemorySegment actual = FITSReader.read(arena, path, 1, wide ? -64 : -32, 4, 1, 0, 1, 1, 1);
                if (!Float.isNaN(actual.getAtIndex(ValueLayout.JAVA_FLOAT, 0))
                        || actual.getAtIndex(ValueLayout.JAVA_FLOAT, 1) != Float.POSITIVE_INFINITY
                        || actual.getAtIndex(ValueLayout.JAVA_FLOAT, 2) != Float.NEGATIVE_INFINITY)
                    throw new AssertionError("Reader must preserve NaN and both infinity signs");
                FITSSource source = new FITSSource(path.toFile());
                try {
                    ImageProcessingSettings.FITSParameters settings = new ImageProcessingSettings(() -> {}).fitsParameters();
                    ClipSet.Range clip = new ClipSet.Range(10, 20);
                    try (ImageBufferOwner owner = new ImageBufferOwner(source.decode(0, 0, ImageFilter.NONE, settings, clip))) {
                        ShortBuffer pixels = (ShortBuffer) owner.buffer.buffer;
                        if (Float.float16ToFloat(pixels.get(0)) != 0 || Float.float16ToFloat(pixels.get(1)) != 1
                                || Float.float16ToFloat(pixels.get(2)) != 1)
                            throw new AssertionError("NaN must display low; both infinities must display high");
                        if (!(Float.float16ToFloat(pixels.get(3)) > 0))
                            throw new AssertionError("Header range must take precedence over the supplied clip");
                    }
                } finally {
                    source.close();
                }
            } finally {
                Files.deleteIfExists(path);
            }
        }
        System.out.println("PASS float/double infinity preservation and full-white display");
    }

    private static void checkScalingMode() {
        ImageProcessingSettings settings = new ImageProcessingSettings(() -> {});
        settings.setBeta(0.125);
        check(settings, ImageProcessingSettings.ScalingMode.Beta);
        settings.setAlpha(100);
        check(settings, ImageProcessingSettings.ScalingMode.Alpha);
        settings.setGamma(0.5);
        check(settings, ImageProcessingSettings.ScalingMode.Gamma);
    }

    private static void check(ImageProcessingSettings settings, ImageProcessingSettings.ScalingMode mode) {
        if (settings.fitsParameters().scalingMode() != mode)
            throw new AssertionError("Editing a value did not select its scaling " + mode);
    }

    private static void checkSelection() throws Exception {
        Path path = Files.createTempFile("jhv-fits-selection-", ".fits");
        try {
            try (Fits fits = new Fits()) {
                fits.addHDU(BasicHDU.getDummyHDU());
                BasicHDU<?> signal = Fits.makeHDU(new byte[][][]{{{1, 2}, {3, 4}}, {{11, 12}, {13, 14}}});
                signal.getHeader().addValue("EXTNAME", "Signal", null);
                fits.addHDU(signal);
                BasicHDU<?> uncertainty = Fits.makeHDU(new byte[][]{{21, 22}, {23, 24}});
                uncertainty.getHeader().addValue("EXTNAME", "Uncertainty", null);
                fits.addHDU(uncertainty);
                fits.write(path.toFile());
            }
            ImageProcessingSettings.FITSParameters settings = new ImageProcessingSettings(() -> {}).fitsParameters();
            for (int hdu = 1; hdu <= 2; hdu++) {
                for (int plane = 0; plane < (hdu == 1 ? 2 : 1); plane++) {
                    ImageProcessingSettings.FITSSelection selection = new ImageProcessingSettings.FITSSelection(hdu, plane);
                    FITSSource source = new FITSSource(path.toFile(), selection);
                    try {
                        if (source.frames() != 1 || source.images().size() != 2 || !source.selection().equals(selection)
                                || !source.xml(0).contains(hdu == 1 ? "Signal" : "Uncertainty"))
                            throw new AssertionError("HDU selection metadata or frame count");
                        try (ImageBufferOwner owner = new ImageBufferOwner(source.decode(0, 0, ImageFilter.NONE, settings, null))) {
                            ByteBuffer pixels = (ByteBuffer) owner.buffer.buffer;
                            int base = hdu == 1 ? plane * 10 : 20;
                            byte[] expected = {(byte) (base + 3), (byte) (base + 4), (byte) (base + 1), (byte) (base + 2)};
                            if (!pixels.equals(ByteBuffer.wrap(expected)))
                                throw new AssertionError("Selected HDU/plane pixels or Y reversal");
                        }
                    } finally {
                        source.close();
                    }
                }
            }
            FITSSource automatic = new FITSSource(path.toFile());
            try {
                if (!automatic.selection().equals(new ImageProcessingSettings.FITSSelection(1, 0)))
                    throw new AssertionError("Default cube selection");
            } finally {
                automatic.close();
            }
            for (ImageProcessingSettings.FITSSelection invalid : new ImageProcessingSettings.FITSSelection[]{new ImageProcessingSettings.FITSSelection(0, 0),
                    new ImageProcessingSettings.FITSSelection(1, -1), new ImageProcessingSettings.FITSSelection(1, 2), new ImageProcessingSettings.FITSSelection(2, 1)}) {
                try {
                    FITSSource source = new FITSSource(path.toFile(), invalid);
                    source.close();
                    throw new AssertionError("Invalid selection accepted: " + invalid);
                } catch (IllegalArgumentException expected) {
                    // Invalid selections fail before any pixels are decoded.
                }
            }
        } finally {
            Files.delete(path);
        }
        System.out.println("PASS source HDU/plane selection, metadata, defaults and bounds");
    }

    private static void checkMixedImages() throws Exception {
        Path path = Files.createTempFile("jhv-mixed-images-", ".fits");
        try {
            try (Fits fits = new Fits();
                 Fits whole = new Fits(data.resolve("rice-whole.fits").toFile());
                 Fits blocks = new Fits(data.resolve("rice-block.fits").toFile())) {
                fits.addHDU(Fits.makeHDU(new byte[][]{{73}}));
                fits.addHDU(whole.read()[1]);
                fits.addHDU(blocks.read()[1]);
                fits.write(path.toFile());
            }
            ImageProcessingSettings.FITSParameters settings = new ImageProcessingSettings(() -> {}).fitsParameters();
            for (ImageProcessingSettings.FITSSelection requested : new ImageProcessingSettings.FITSSelection[]{
                    null, new ImageProcessingSettings.FITSSelection(0, 0), new ImageProcessingSettings.FITSSelection(2, 2)}) {
                FITSSource source = new FITSSource(path.toFile(), requested);
                try {
                    ImageProcessingSettings.FITSSelection expected = requested == null
                            ? new ImageProcessingSettings.FITSSelection(1, 0) : requested;
                    if (!source.selection().equals(expected) || source.images().size() != 3
                            || source.images().get(1).planes() != 3 || source.images().get(2).planes() != 3)
                        throw new AssertionError("Mixed FITS selection or compressed cube dimensions");
                    ClipSet.Range clip = requested == null ? null : new ClipSet.Range(0, 100);
                    try (ImageBufferOwner owner = new ImageBufferOwner(source.decode(0, 0, ImageFilter.NONE, settings, clip))) {
                        ImageBuffer image = owner.buffer;
                        if (expected.hdu() == 0) {
                            if (image.format != ImageBuffer.Format.Gray8 || ((ByteBuffer) image.buffer).get(0) != 73)
                                throw new AssertionError("Byte pixels must ignore clipping");
                        } else if (clip == null) {
                            if (image.format != ImageBuffer.Format.Gray8 || !image.buffer.equals(ByteBuffer.allocate(70 * 35)))
                                throw new AssertionError("Missing range must produce a cleared byte buffer");
                        } else if (image.format != ImageBuffer.Format.Gray16F || image.width != 70 || image.height != 35) {
                            throw new AssertionError("Compressed cube display format or axes");
                        }
                    }
                } finally {
                    source.close();
                }
            }
        } finally {
            Files.delete(path);
        }
    }

    private static void checkCoupledCube() throws Exception {
        for (String key : new String[]{"PC1_3", "PC2_3", "CD1_3", "CD2_3"}) {
            Path path = Files.createTempFile("jhv-coupled-cube-", ".fits");
            try {
                try (Fits fits = new Fits()) {
                    BasicHDU<?> image = Fits.makeHDU(new byte[2][2][2]);
                    image.getHeader().addValue(key, 1.0, null);
                    fits.addHDU(image);
                    fits.write(path.toFile());
                }
                try {
                    FITSSource source = new FITSSource(path.toFile(), new ImageProcessingSettings.FITSSelection(0, 1));
                    source.close();
                    throw new AssertionError("Spatially coupled cube accepted: " + key);
                } catch (IllegalArgumentException expected) {
                    if (!expected.getMessage().contains("coupled"))
                        throw expected;
                }
            } finally {
                Files.delete(path);
            }
        }
        System.out.println("PASS spatially coupled cubes rejected before publishing incorrect geometry");
    }

    private static int tileRows(Path path, int hdu, int height) throws Exception {
        try (Fits fits = new Fits(path.toFile())) {
            BasicHDU<?> image = fits.read()[hdu - 1];
            return image instanceof CompressedImageHDU ? image.getHeader().getIntValue("ZTILE2", 1) : height;
        }
    }

    private static long stagedFiles() throws Exception {
        try (Stream<Path> files = Files.list(Directories.fileCacheDir.toPath())) {
            return files.filter(path -> path.getFileName().toString().startsWith("fits-")).count();
        }
    }

    private static void compareOne(MemorySegment actual, int index, ByteBuffer expected, int offset, int bitpix) {
        float value = switch (bitpix) {
            case 8 -> expected.get(offset) & 0xFF;
            case 16 -> expected.getShort(offset * 2);
            case 32 -> expected.getInt(offset * 4);
            case 64 -> expected.getLong(offset * 8);
            case -32 -> expected.getFloat(offset * 4);
            case -64 -> (float) expected.getDouble(offset * 8);
            default -> throw new AssertionError("Unsupported BITPIX");
        };
        if (Float.floatToIntBits(actual.getAtIndex(ValueLayout.JAVA_FLOAT, index)) != Float.floatToIntBits(value))
            throw new AssertionError("Pixel " + offset + " differs for BITPIX " + bitpix);
    }

    private static String digest(byte[] pixels) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(pixels));
    }

    private record ImageBufferOwner(ImageBuffer buffer) implements AutoCloseable {
        @Override
        public void close() throws Exception {
            Method free = ImageBuffer.class.getDeclaredMethod("free");
            free.setAccessible(true);
            free.invoke(buffer);
        }
    }
}
