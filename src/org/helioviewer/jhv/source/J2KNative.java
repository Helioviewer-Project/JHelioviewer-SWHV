package org.helioviewer.jhv.source;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.wcs.ImageGrid;

// FFM binding of native/jpeg2000/jhv_j2k.h.
// The monitor serializes calls on the source. A decode runs outside it.
final class J2KNative implements AutoCloseable {

    // The client refused a response: the source must not be fed any further.
    @SuppressWarnings("serial")
    static final class Refused extends IOException {
        Refused(String message) {
            super(message);
        }
    }

    // Levels are finest first. Without the frame's header only stream is set.
    // The ready levels are the coarsest ones.
    record Frame(long stream, int channels, int ready, ImageGrid[] levels) {}

    record Response(int reason, boolean progressed) {}

    private static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
    private static final ValueLayout.OfLong L = ValueLayout.JAVA_LONG;
    private static final MemoryLayout P = ValueLayout.ADDRESS;
    private static final int MAX_LEVELS = 31;
    private static final long FRAME_SIZE = 296, FRAME_WIDTH = 20, FRAME_HEIGHT = 152, FRAME_X = 284, FRAME_Y = 288;

    private static final SymbolLookup LIBRARY = Platform.loadLibrary("jhvj2k_opj");
    private static final MethodHandle OPEN = bind("open", P, P, P);
    private static final MethodHandle CLOSE = bind("close", null, P);
    private static final MethodHandle NEW_CHANNEL = bind("new_channel", null, P);
    private static final MethodHandle RESPONSE = bind("response", I, P, P, L, I, P, P);
    private static final MethodHandle FRAMES = bind("frames", I, P, P);
    private static final MethodHandle FRAME = bind("frame", I, P, I, P, P);
    private static final MethodHandle XML = bind("xml", L, P, I, P, L, P);
    private static final MethodHandle PALETTE = bind("palette_rgba", I, P, I, P, L, P);
    private static final MethodHandle EXPORT = bind("export", L, P, I, P, L, P);
    private static final MethodHandle IMPORT = bind("import", I, P, I, P, L, P);
    private static final MethodHandle BEGIN = bind("begin_decode", P, P, I, I, P);
    private static final MethodHandle DECODE = bind("decode", L, P, I, I, I, I, P, L, P);
    private static final MethodHandle END = bind("end_decode", null, P);

    private MemorySegment handle;

    // A local JP2/JPX file, or an empty JPIP source for null.
    J2KNative(@Nullable Path path) throws IOException {
        if (path != null && path.toString().indexOf('\0') >= 0)
            throw new IOException("NUL in JPEG 2000 path");
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            MemorySegment encoded = path == null ? MemorySegment.NULL : arena.allocateFrom(path.toString());
            handle = (MemorySegment) OPEN.invokeExact(encoded, error);
            if (handle.equals(MemorySegment.NULL))
                throw new IOException(error.getString(0));
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    synchronized void newChannel() {
        requireOpen();
        try {
            NEW_CHANNEL.invokeExact(handle);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    // One response for a frame, or metadata (-1). Each window tracks its own continuation.
    synchronized Response response(ByteBuffer body, int window) throws Refused {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            MemorySegment progress = arena.allocate(I);
            int reason = (int) RESPONSE.invokeExact(handle, MemorySegment.ofBuffer(body), (long) body.remaining(), window, progress, error);
            if (reason < 0)
                throw new Refused(error.getString(0));
            return new Response(reason, progress.get(I, 0) != 0);
        } catch (Refused | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    synchronized int frames() throws IOException {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            return (int) checked((int) FRAMES.invokeExact(handle, error), error);
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    // Fails if the frame cannot be decoded.
    synchronized Frame frame(int frame) throws IOException {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            MemorySegment info = arena.allocate(FRAME_SIZE, 8);
            checked((int) FRAME.invokeExact(handle, frame, info, error), error);
            int levels = info.get(I, 12);
            if (levels < 0 || levels > MAX_LEVELS)
                throw new IOException("Invalid JPEG 2000 level count");
            ImageGrid[] resolutions = new ImageGrid[levels];
            int x = info.get(I, FRAME_X), y = info.get(I, FRAME_Y);
            for (int l = 0; l < levels; l++) {
                int step = 1 << l;
                double firstX = (double) Math.ceilDiv(x, step) * step - x + .5;
                double firstY = (double) Math.ceilDiv(y, step) * step - y + .5;
                resolutions[l] = new ImageGrid(l, info.get(I, FRAME_WIDTH + 4L * l), info.get(I, FRAME_HEIGHT + 4L * l), firstX, firstY);
            }
            return new Frame(info.get(L, 0), info.get(I, 8), info.get(I, 16), resolutions);
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    @Nullable
    synchronized String xml(int frame) throws IOException {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            long size = checked((long) XML.invokeExact(handle, frame, MemorySegment.NULL, 0L, error), error);
            if (size == 0)
                return null;
            MemorySegment text = arena.allocate(size);
            checked((long) XML.invokeExact(handle, frame, text, size, error), error);
            return new String(text.toArray(ValueLayout.JAVA_BYTE), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    @Nullable
    synchronized ByteBuffer palette(int frame) throws IOException {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            int size = (int) checked((int) PALETTE.invokeExact(handle, frame, MemorySegment.NULL, 0L, error), error);
            if (size == 0)
                return null;
            ByteBuffer table = ByteBuffer.allocateDirect(size);
            checked((int) PALETTE.invokeExact(handle, frame, MemorySegment.ofBuffer(table), (long) size, error), error);
            return table;
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    // Disk cache entry of a JPIP frame.
    synchronized byte[] exportFrame(int frame) throws IOException {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            long size = checked((long) EXPORT.invokeExact(handle, frame, MemorySegment.NULL, 0L, error), error);
            MemorySegment entry = arena.allocate(size);
            checked((long) EXPORT.invokeExact(handle, frame, entry, size, error), error);
            return entry.toArray(ValueLayout.JAVA_BYTE);
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    // Validation refusal leaves the source unchanged. Allocation failure may
    // retain earlier validated bins; retrying is safe.
    synchronized void importFrame(int frame, byte[] entry) throws IOException {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            checked((int) IMPORT.invokeExact(handle, frame, arena.allocateFrom(ValueLayout.JAVA_BYTE, entry), (long) entry.length, error), error);
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    // Takes an immutable input for a ready level; the job outlives close().
    synchronized Decode beginDecode(int frame, int level) throws IOException {
        requireOpen();
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment error = arena.allocate(256);
            MemorySegment job = (MemorySegment) BEGIN.invokeExact(handle, frame, level, error);
            if (job.equals(MemorySegment.NULL))
                throw new IOException(error.getString(0));
            return new Decode(job);
        } catch (IOException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new AssertionError("Invalid JPEG 2000 native binding", e);
        }
    }

    // Use from one thread.
    static final class Decode implements AutoCloseable {

        private MemorySegment job;

        private Decode(MemorySegment _job) {
            job = _job;
        }

        // Fills a direct buffer with Gray8 or RGBA rows of a region of the level
        // without changing its position.
        void run(int x, int y, int width, int height, ByteBuffer output) throws IOException {
            if (job.equals(MemorySegment.NULL))
                throw new CancellationException("JPEG 2000 decode job is closed");
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment error = arena.allocate(256);
                checked((long) DECODE.invokeExact(job, x, y, width, height,
                        MemorySegment.ofBuffer(output), (long) output.remaining(), error), error);
            } catch (IOException | RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new AssertionError("Invalid JPEG 2000 native binding", e);
            }
        }

        @Override
        public void close() {
            if (!job.equals(MemorySegment.NULL)) {
                try {
                    END.invokeExact(job);
                } catch (RuntimeException | Error e) {
                    throw e;
                } catch (Throwable e) {
                    throw new AssertionError("Invalid JPEG 2000 native binding", e);
                }
                job = MemorySegment.NULL;
            }
        }

    }

    @Override
    public synchronized void close() {
        if (!handle.equals(MemorySegment.NULL)) {
            try {
                CLOSE.invokeExact(handle);
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable e) {
                throw new AssertionError("Invalid JPEG 2000 native binding", e);
            }
            handle = MemorySegment.NULL;
        }
    }

    private void requireOpen() {
        if (handle.equals(MemorySegment.NULL))
            throw new CancellationException("JPEG 2000 source is closed");
    }

    private static MethodHandle bind(String name, @Nullable MemoryLayout result, MemoryLayout... arguments) {
        return Platform.downcall(LIBRARY, "jhv_j2k_" + name, result, arguments);
    }

    private static long checked(long value, MemorySegment error) throws IOException {
        if (value < 0)
            throw new IOException(error.getString(0));
        return value;
    }

}
