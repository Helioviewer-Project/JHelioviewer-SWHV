package org.helioviewer.jhv.source;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.management.ManagementFactory;
import java.lang.management.OperatingSystemMXBean;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.sun.management.UnixOperatingSystemMXBean;

public final class J2KNativeTest {

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static ByteBuffer body(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file)) {
            ByteBuffer data = ByteBuffer.allocateDirect(Math.toIntExact(channel.size()));
            while (data.hasRemaining()) {
                if (channel.read(data) < 0) throw new IOException("Truncated test file");
            }
            return data.flip();
        }
    }

    static byte[] pixels(J2KNative source, int frame, int level) throws IOException {
        J2KNative.Frame info = source.frame(frame);
        int width = info.levels()[level].width(), height = info.levels()[level].height();
        int size = width * height * info.channels();
        ByteBuffer output = ByteBuffer.allocateDirect(size + 16);
        output.position(7).limit(7 + size);
        try (J2KNative.Decode job = source.beginDecode(frame, level)) {
            String warning = job.run(0, 0, width, height, output);
            check(warning == null, "decoder warning: " + warning);
        }
        check(output.position() == 7, "output position changed");
        byte[] bytes = new byte[size];
        output.clear().get(7, bytes);
        check(output.get(6) == 0 && output.get(7 + size) == 0, "output bounds");
        return bytes;
    }

    // A region must match the corresponding rows of a full decode exactly.
    private static void checkLevels(Path path, J2KNative source) throws Exception {
        int frames = source.frames();
        check(frames > 0, "no frames: " + path);
        for (int frame = 0; frame < frames; frame++) {
            source.xml(frame);
            source.palette(frame);
            J2KNative.Frame info = source.frame(frame);
            check(info.ready() == info.levels().length && info.ready() > 0, "local frame not ready");
            for (int level = 0; level < info.ready(); level++) {
                byte[] full = pixels(source, frame, level);
                int width = info.levels()[level].width(), height = info.levels()[level].height();
                int x = width / 4, y = height / 4;
                int w = Math.max(1, width / 2), h = Math.max(1, height / 2);
                int stride = w * info.channels();
                ByteBuffer crop = ByteBuffer.allocateDirect(stride * h);
                try (J2KNative.Decode job = source.beginDecode(frame, level)) {
                    check(job.run(x, y, w, h, crop) == null, "crop warning: " + path);
                }
                ByteBuffer expected = ByteBuffer.wrap(full);
                for (int row = 0; row < h; row++) {
                    int start = ((y + row) * width + x) * info.channels();
                    check(crop.slice(row * stride, stride).equals(expected.slice(start, stride)),
                            "crop mismatch: " + path + " frame " + frame + " level " + level + " row " + row);
                }
            }
        }
    }

    private static void local(Path path) throws Exception {
        try (J2KNative source = new J2KNative(path)) {
            // Jobs outlive their source.
            J2KNative.Frame info = source.frame(0);
            int level = info.levels().length - 1, width = info.levels()[level].width(), height = info.levels()[level].height();
            byte[] expected = pixels(source, 0, level);
            try (J2KNative.Decode first = source.beginDecode(0, level);
                 J2KNative.Decode second = source.beginDecode(0, level);
                 ExecutorService pool = Executors.newFixedThreadPool(2)) {
                // Inspect later frames while the jobs retain their first frame's description.
                checkLevels(path, source);
                source.close();
                List<Future<byte[]>> results = new ArrayList<>();
                for (J2KNative.Decode job : List.of(first, second)) {
                    results.add(pool.submit(() -> {
                        try (job) {
                            ByteBuffer out = ByteBuffer.allocateDirect(expected.length);
                            job.run(0, 0, width, height, out);
                            byte[] bytes = new byte[expected.length];
                            out.get(0, bytes);
                            return bytes;
                        }
                    }));
                }
                for (Future<byte[]> result : results)
                    check(Arrays.equals(result.get(), expected), "decode after source close");
            }
            try { source.frames(); throw new AssertionError("closed source accepted"); }
            catch (CancellationException expectedFailure) { /* Expected. */ }
        }
        System.out.println("exact crops at every level, jobs after close: " + path);
    }

    private static void interleaved(Path first, Path second) throws Exception {
        byte[] expectedA;
        byte[] expectedB;
        try (J2KNative a = new J2KNative(first); J2KNative b = new J2KNative(second)) {
            expectedA = pixels(a, 0, 0);
            expectedB = pixels(b, 0, 0);
        }
        try (J2KNative a = new J2KNative(first); J2KNative b = new J2KNative(second)) {
            pixels(a, 0, 1);
            pixels(b, 0, 1);
            check(Arrays.equals(expectedA, pixels(a, 0, 0)), "first interleaved upgrade");
            check(Arrays.equals(expectedB, pixels(b, 0, 0)), "second interleaved upgrade");
        }
    }

    private static void failures(Path image) throws Exception {
        try (J2KNative missing = new J2KNative(image.resolveSibling("missing.jp2"))) { throw new AssertionError("missing file opened"); }
        catch (IOException expected) { /* Expected. */ }
        try (J2KNative source = new J2KNative(image)) {
            try { source.exportFrame(0); throw new AssertionError("local frame exported"); }
            catch (IOException expected) { /* Expected. */ }
            J2KNative.Frame info = source.frame(0);
            int level = info.levels().length - 1, width = info.levels()[level].width(), height = info.levels()[level].height();
            try { source.beginDecode(0, info.levels().length).close(); throw new AssertionError("level out of range accepted"); }
            catch (IOException expected) { /* Expected. */ }
            try (J2KNative.Decode job = source.beginDecode(0, level)) {
                ByteBuffer small = ByteBuffer.allocateDirect(1);
                try { job.run(0, 0, width, height, small); throw new AssertionError("small buffer accepted"); }
                catch (IOException expected) { check(small.position() == 0, "failed output position"); }
                ByteBuffer output = ByteBuffer.allocateDirect(width * height * info.channels());
                for (int[] region : new int[][]{{-1, 0, width, height}, {0, -1, width, height},
                        {0, 0, 0, height}, {0, 0, width, 0}, {width, 0, 1, 1}, {0, height, 1, 1}}) {
                    try { job.run(region[0], region[1], region[2], region[3], output); throw new AssertionError("invalid region accepted"); }
                    catch (IOException expected) { check(output.position() == 0, "invalid region changed output position"); }
                }
                job.run(0, 0, width, height, output);
                check(output.equals(ByteBuffer.wrap(pixels(source, 0, level))), "job retry after failures");
            }
        }
        OperatingSystemMXBean operatingSystem = ManagementFactory.getOperatingSystemMXBean();
        UnixOperatingSystemMXBean bean = operatingSystem instanceof UnixOperatingSystemMXBean
                ? (UnixOperatingSystemMXBean) operatingSystem : null;
        long before = bean == null ? 0 : bean.getOpenFileDescriptorCount();
        for (int i = 0; i < 200; i++) {
            try (J2KNative source = new J2KNative(image)) {
                pixels(source, 0, source.frame(0).levels().length - 1);
            }
        }
        if (bean != null)
            check(bean.getOpenFileDescriptorCount() == before, "file descriptor leak");
        System.out.println("failures, retry and 200 open/decode/close cycles");
    }

    private static void rejectResponse(byte[] bytes, String label) throws Exception {
        ByteBuffer reply = ByteBuffer.allocateDirect(bytes.length);
        reply.put(bytes).flip();
        try (J2KNative source = new J2KNative(null)) {
            try {
                source.response(reply, 0);
                throw new AssertionError("Accepted " + label);
            } catch (J2KNative.Refused expected) {
                check(!expected.getMessage().isEmpty(), "Missing refusal diagnostic: " + label);
            }
        }
    }

    private static void responseParsing() throws Exception {
        byte[] message = {0x60, 8, 0, 0, 1, 42, 0, 2, 0};
        ByteBuffer reply = ByteBuffer.allocateDirect(message.length);
        reply.put(message).flip();
        try (J2KNative source = new J2KNative(null)) {
            check(source.response(reply, 0).reason() == 2, "valid response baseline");
        }
        for (int cut = 0; cut < message.length; cut++)
            rejectResponse(Arrays.copyOf(message, cut), "response prefix of " + cut + " bytes");
        rejectResponse(new byte[]{0x60, 10, 0, 0, 0, 0, 2, 0}, "unknown class");
        rejectResponse(new byte[]{0x10, 0, 2, 0}, "reserved header form");
        byte[] overlong = new byte[18];
        overlong[0] = 0x60;
        overlong[1] = 8;
        Arrays.fill(overlong, 4, 14, (byte) 0x80);
        overlong[16] = 2;
        rejectResponse(overlong, "overlong length VBAS");
        // A length of Integer.MAX_VALUE with no payload must be refused before allocation.
        rejectResponse(new byte[]{0x60, 8, 0, 0, (byte) 0x87, (byte) 0xff, (byte) 0xff, (byte) 0xff, 0x7f, 0, 2, 0},
                "huge missing payload");
        for (int reason : new int[]{1, 2, 3, 4, 5, 6, 7, 255}) {
            ByteBuffer eor = ByteBuffer.allocateDirect(3);
            eor.put(new byte[]{0, (byte) reason, 0}).flip();
            try (J2KNative source = new J2KNative(null)) {
                check(source.response(eor, 0).reason() == reason, "EOR reason " + reason);
            }
        }
        rejectResponse(new byte[]{0, 0, 0}, "EOR zero");
        rejectResponse(new byte[]{0, 8, 0}, "unknown EOR reason");
        System.out.println("response truncations, unsupported headers, overlong VBAS, missing payload and EOR reasons");
    }

    private static void responseProgress() throws Exception {
        // One byte of metadata bin 0, followed by a byte-limit EOR.
        byte[] message = {0x60, 8, 0, 0, 1, 42, 0, 4, 0};
        ByteBuffer reply = ByteBuffer.allocateDirect(message.length);
        reply.put(message).flip();
        try (J2KNative source = new J2KNative(null)) {
            check(source.response(reply, 0).progressed(), "first delivery made no progress");
            check(!source.response(reply, 0).progressed(), "identical replay made progress");
            source.newChannel();
            check(source.response(reply, 0).progressed(), "replacement-channel replay was refused");
            check(!source.response(reply, 0).progressed(), "replacement-channel replay advanced twice");
            reply.put(0, (byte) 0x70); // Same bytes, now final: this is progress too.
            check(source.response(reply, 0).progressed(), "final flag made no progress");
            check(!source.response(reply, 0).progressed(), "repeated final flag made progress");
            ByteBuffer complete = ByteBuffer.allocateDirect(3);
            complete.put(new byte[]{0, 2, 0}).flip();
            check(source.response(complete, 0).reason() == 2, "empty completed window was refused");
            check(source.response(reply, 0).progressed(), "new window retained old delivery history");
            check(source.response(complete, 1).reason() == 2, "second window completion");
            check(!source.response(reply, 0).progressed(), "another window erased unfinished delivery history");
        }
        try (J2KNative source = new J2KNative(null)) {
            ByteBuffer cached = ByteBuffer.allocateDirect(13);
            cached.put(new byte[]{0x60, 8, 0, 0, 5, 42, 42, 42, 42, 42, 0, 4, 0}).flip();
            source.response(cached, 0);
            source.newChannel();
            reply.put(0, (byte) 0x60);
            // A replacement channel may replay already cached ranges out of order.
            for (int offset : new int[]{4, 0, 2, 1, 3}) {
                reply.put(3, (byte) offset);
                check(source.response(reply, 0).progressed(), "unseen range made no progress");
                check(!source.response(reply, 0).progressed(), "repeated range made progress");
            }
            check(!source.response(cached, 0).progressed(), "coalesced ranges were counted again");
        }
        System.out.println("limited-response progress, duplicate and reordered ranges, final flags and replacement-channel replay");
    }

    private static void palettes(Path folder) throws Exception {
        for (String name : List.of("small", "index2", "clamped", "gray", "swap", "mapped", "unsigned3", "signed4", "unsigned10", "signed10")) {
            // Fixed RGBA bytes for the samples and mappings written by palette_fixtures.
            int[] colors = switch (name) {
                case "small", "index2" -> new int[]{0x000000ff, 0xff0000ff, 0x00ff00ff, 0x0000ffff};
                case "clamped" -> new int[]{0x000000ff, 0xff0000ff};
                case "gray" -> new int[]{0x000000ff, 0x000000ff, 0x000000ff, 0xffffffff};
                case "swap" -> new int[]{0x000000ff, 0x0000ffff, 0x00ff00ff, 0xff0000ff};
                case "mapped" -> new int[]{0x000000ff, 0x00ff00ff, 0x0000ffff, 0xff0000ff};
                case "unsigned3" -> new int[]{0x000000ff, 0x494949ff, 0x929292ff, 0xffffffff};
                case "signed4" -> new int[]{0x000000ff, 0x555555ff, 0xaaaaaaff, 0xffffffff};
                case "unsigned10", "signed10" -> new int[]{0x000000ff, 0x555555ff, 0xabababff, 0xffffffff};
                default -> throw new AssertionError("Missing palette expectation: " + name);
            };
            Path path = folder.resolve(name + ".jp2");
            try (J2KNative source = new J2KNative(path)) {
                ByteBuffer table = source.palette(0);
                check(table != null && table.remaining() == 256 * 4, "palette table size: " + name);
                for (int entry = 0; entry < 256; entry++)
                    check(table.getInt(4 * entry) == colors[Math.min(entry, colors.length - 1)],
                            "palette RGBA bytes: " + name + " entry " + entry);
                // Raw indices stay 0,1,2,3, including the two-bit codestream.
                check(Arrays.equals(pixels(source, 0, 0), new byte[]{0, 1, 2, 3}), "palette indices: " + name);
            }
        }
        local(folder.resolve("small.jp2"));
        for (String name : List.of("index9", "signed-index")) {
            try (J2KNative source = new J2KNative(folder.resolve(name + ".jp2"))) {
                try { source.frame(0); throw new AssertionError("unrepresentable palette index accepted"); }
                catch (IOException expected) { check(expected.getMessage().contains("palette indices"), expected.toString()); }
            }
        }
        MethodHandle palette = Linker.nativeLinker().downcallHandle(SymbolLookup.loaderLookup().find("jhv_j2k_palette_rgba").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
        try (J2KNative source = new J2KNative(folder.resolve("small.jp2")); Arena arena = Arena.ofConfined()) {
            Field field = J2KNative.class.getDeclaredField("handle");
            field.setAccessible(true);
            MemorySegment handle = (MemorySegment) field.get(source);
            MemorySegment output = arena.allocate(1024), error = arena.allocate(256);
            output.fill((byte) 42);
            try {
                int result = (int) palette.invokeExact(handle, 0, output, 1023L, error);
                check(result < 0 && error.getString(0).contains("buffer too small"), "short palette buffer accepted");
                for (byte value : output.toArray(ValueLayout.JAVA_BYTE))
                    check(value == 42, "failed palette call wrote output");
            } catch (Throwable t) {
                if (t instanceof Exception e) throw e;
                if (t instanceof Error e) throw e;
                throw new AssertionError(t);
            }
        }
    }

    // Retry geometry on the same parsed header when color needs resampling.
    // Only the header is inspected: packets still describe the original RGB grids.
    private static void headerFallback(Path folder, Path rgb) throws Exception {
        byte[] bytes = Files.readAllBytes(rgb);
        int at = 0;
        while (at + 49 < bytes.length && !(bytes[at] == (byte) 0xff && bytes[at + 1] == 0x4f
                && bytes[at + 2] == (byte) 0xff && bytes[at + 3] == 0x51)) at++;
        check(at + 49 < bytes.length && bytes[at + 40] == 0 && bytes[at + 41] == 3, "RGB SIZ marker");
        bytes[at + 46] = 2; // Component 1 now needs horizontal resampling.
        Path fallback = folder.resolve("header-fallback.jp2");
        Files.write(fallback, bytes);
        try (J2KNative original = new J2KNative(rgb); J2KNative source = new J2KNative(fallback)) {
            J2KNative.Frame expected = original.frame(0), actual = source.frame(0);
            check(actual.channels() == 1 && Arrays.equals(actual.levels(), expected.levels()),
                    "color geometry did not fall back to the first component");
            check(Arrays.equals(source.frame(0).levels(), actual.levels()), "cached fallback geometry changed");
        }
        bytes[at + 43] = 2; // The first component cannot be shown either.
        Path refused = folder.resolve("header-resampling.jp2");
        Files.write(refused, bytes);
        try (J2KNative source = new J2KNative(refused)) {
            for (int repeat = 0; repeat < 2; repeat++) {
                try { source.frame(0); throw new AssertionError("subsampled first component described"); }
                catch (IOException expected) {
                    check(expected.getMessage().contains("require resampling"), "fallback lost its rendering error");
                }
            }
        }
    }

    // A color description the client does not support, and a malformed codestream.
    private static void unsupported(Path folder) throws Exception {
        Path sycc = folder.resolve("sycc.jp2");
        try (J2KNative source = new J2KNative(sycc)) {
            check(source.frame(0).channels() == 1, "unsupported color description not reduced to its first component");
            checkLevels(sycc, source);
        }
        try (J2KNative source = new J2KNative(folder.resolve("malformed.jp2"))) {
            for (int i = 0; i < 2; i++) {
                try { source.frame(0); throw new AssertionError("malformed codestream described"); }
                catch (IOException expected) {
                    check(!expected.getMessage().startsWith("JPEG 2000 decoder error"), "decoder diagnostic missing: " + expected.getMessage());
                }
            }
            check(source.frames() == 1, "failed inspection lost the source");
        }
        System.out.println("first component for an unsupported color description, malformed codestream diagnostics");
    }

    // Responses written by esajpip's server code for one image, against that image read locally.
    private static void remote(Path folder, Path image) throws Exception {
        Path responses = folder.resolve("responses");
        int levels;
        byte[][] expected;
        try (J2KNative local = new J2KNative(image)) {
            levels = local.frame(0).levels().length;
            expected = new byte[levels][];
            for (int level = 0; level < levels; level++)
                expected[level] = pixels(local, 0, level);
        }
        check(levels > 1, "the image needs several levels");

        byte[] entry;
        try (J2KNative source = new J2KNative(null)) {
            check(source.response(body(responses.resolve("reduced-header.jpp")), 0).reason() == 2, "header response");
            check(source.frames() == 1, "frame count");
            J2KNative.Frame info = source.frame(0);
            check(info.stream() == 0 && info.levels().length == levels && info.ready() == 0, "frame with its header only");
            try { source.beginDecode(0, levels - 1).close(); throw new AssertionError("unready level decoded"); }
            catch (IOException expectedFailure) { check(expectedFailure.getMessage().contains("not ready"), expectedFailure.toString()); }

            check(source.response(body(responses.resolve("reduced.jpp")), 0).reason() == 2, "coarsest window");
            info = source.frame(0);
            check(info.ready() >= 1 && info.ready() < levels, "coarsest level ready alone");
            check(Arrays.equals(pixels(source, 0, levels - 1), expected[levels - 1]), "coarsest pixels");

            check(source.response(body(responses.resolve("limited.jpp")), 0).reason() == 4, "byte-limited window");
            check(source.frame(0).ready() < levels, "byte-limited window made the frame ready");
            check(source.response(body(responses.resolve("continuation.jpp")), 0).reason() == 2, "continued window");
            check(source.frame(0).ready() == levels, "all levels ready");
            for (int level = 0; level < levels; level++)
                check(Arrays.equals(pixels(source, 0, level), expected[level]), "remote pixels at level " + level);
            entry = source.exportFrame(0);
        }

        try (J2KNative source = new J2KNative(null)) {
            source.response(body(responses.resolve("whole-header.jpp")), 0);
            try { source.importFrame(0, Arrays.copyOf(entry, entry.length - 1)); throw new AssertionError("truncated cache entry imported"); }
            catch (IOException expectedFailure) { check(source.frame(0).ready() == 0, "refused cache entry changed the source"); }
            source.importFrame(0, entry);
            check(source.frame(0).ready() == levels && Arrays.equals(source.exportFrame(0), entry), "imported cache entry");
            check(Arrays.equals(pixels(source, 0, 0), expected[0]), "imported pixels");
            // The server knows nothing of an imported frame and sends it again.
            check(source.response(body(responses.resolve("whole.jpp")), 0).reason() == 2, "replay after import");
            ByteBuffer changed = body(responses.resolve("whole.jpp"));
            int at = changed.limit() - 4;
            changed.put(at, (byte) (changed.get(at) ^ 1));
            try { source.response(changed, 0); throw new AssertionError("conflicting response accepted"); }
            catch (J2KNative.Refused refused) { check(refused.getMessage().contains("conflicts"), refused.toString()); }
        }
        System.out.println("JPIP responses: readiness, continuation, pixels at every level, cache entry, refusal");
    }

    private static void resolutionOverrides(Path folder) throws Exception {
        try (DirectoryStream<Path> paths = Files.newDirectoryStream(folder, "resolutions-*.jp2")) {
            for (Path path : paths) {
                int expectedLevels = Integer.parseInt(path.getFileName().toString().split("-")[1]);
                if (expectedLevels == 0) {
                    try (J2KNative source = new J2KNative(path)) {
                        source.frame(0);
                        throw new AssertionError("invalid tile header accepted: " + path);
                    } catch (IOException expectedFailure) { /* Expected. */ }
                    continue;
                }
                try (J2KNative source = new J2KNative(path)) {
                    check(source.frame(0).levels().length == expectedLevels, "tile/component resolution count: " + path);
                    for (int level = 0; level < expectedLevels; level++) {
                        byte[] decoded = pixels(source, 0, level);
                        for (byte value : decoded)
                            check(value == 0, "tile/component pixels: " + path + " level " + level);
                    }
                }
                local(path);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        System.load(Path.of(args[1]).resolve(System.mapLibraryName("jhvj2k_opj")).toString());
        if (args[0].equals("--responses")) {
            responseParsing();
            return;
        }
        responseProgress();
        Path folder = Path.of(args[2]), rgb = Path.of(args[3]);
        palettes(folder);
        resolutionOverrides(folder);
        headerFallback(folder, rgb);
        for (int i = 3; i < args.length; i++)
            local(Path.of(args[i]));
        interleaved(rgb, Path.of(args[5]));
        failures(rgb);
        if (args[0].equals("--replay")) {
            unsupported(folder);
            remote(folder, rgb);
        }
    }
}
