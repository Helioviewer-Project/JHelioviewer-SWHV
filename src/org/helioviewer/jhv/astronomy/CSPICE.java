package org.helioviewer.jhv.astronomy;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import org.helioviewer.jhv.app.Platform;

// FFM binding of libspicectx (explicit-context NAIF CSPICE N0067, zero TLS).
// Guards one shared SpiceContext with a fair lock and bounded chunked batch calls
// so background range loads yield to foreground callers and honor cancellation.
@SuppressWarnings("restricted")
public final class CSPICE {

    private static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
    private static final ValueLayout.OfDouble D = ValueLayout.JAVA_DOUBLE;
    private static final MemoryLayout P = ValueLayout.ADDRESS;
    private static final int SHORT_LEN = 64;
    private static final int LONG_LEN = 1841;
    static final int BATCH_CHUNK = 2048;

    private static final MethodHandle failed;
    private static final MethodHandle getmsg;
    private static final MethodHandle reset;
    private static final MethodHandle furnsh;
    private static final MethodHandle gdpool;
    private static final MethodHandle bods2c;
    private static final MethodHandle str2et;
    private static final MethodHandle et2utc;
    private static final MethodHandle deltet;
    private static final MethodHandle spkpos;
    private static final MethodHandle spkezr;
    private static final MethodHandle pxform;
    private static final MethodHandle m2eul;
    private static final MethodHandle spkezpBatch;
    private static final MethodHandle spkezBatch;

    private static final MemorySegment ctx;
    private static final ReentrantLock lock = new ReentrantLock(true);

    static {
        SymbolLookup library = Platform.loadLibrary("spicectx");
        MethodHandle ctxNew = bind(library, "spice_ctx_new", P);
        MethodHandle trcoff = bind(library, "spice_trcoff", null, P);
        failed = bind(library, "spice_failed", I, P);
        getmsg = bind(library, "spice_getmsg", null, P, P, I, P);
        reset = bind(library, "spice_reset", null, P);
        furnsh = bind(library, "spice_furnsh", null, P, P);
        gdpool = bind(library, "spice_gdpool", null, P, P, I, I, P, P, P);
        bods2c = bind(library, "spice_bods2c", null, P, P, P, P);
        str2et = bind(library, "spice_str2et", null, P, P, P);
        et2utc = bind(library, "spice_et2utc", null, P, D, P, I, I, P);
        deltet = bind(library, "spice_deltet", null, P, D, P, P);
        spkpos = bind(library, "spice_spkpos", null, P, P, D, P, P, P, P, P);
        spkezr = bind(library, "spice_spkezr", null, P, P, D, P, P, P, P, P);
        pxform = bind(library, "spice_pxform", null, P, P, P, D, P);
        m2eul = bind(library, "spice_m2eul", null, P, P, I, I, I, P, P, P);
        spkezpBatch = bind(library, "spice_spkezp_batch", I, P, I, I, P, P, P, I, P, P);
        spkezBatch = bind(library, "spice_spkez_batch", I, P, I, I, P, P, P, I, P, P);

        try {
            MemorySegment handle = (MemorySegment) ctxNew.invokeExact();
            if (handle.equals(MemorySegment.NULL))
                throw new IllegalStateException("spice_ctx_new returned NULL");
            trcoff.invokeExact(handle);
            ctx = handle;
        } catch (Throwable e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static MethodHandle bind(SymbolLookup library, String name, MemoryLayout returnLayout, MemoryLayout... argLayouts) {
        FunctionDescriptor descriptor = returnLayout == null
                ? FunctionDescriptor.ofVoid(argLayouts)
                : FunctionDescriptor.of(returnLayout, argLayouts);
        return Linker.nativeLinker().downcallHandle(library.find(name).orElseThrow(), descriptor);
    }

    private static void checkError(Arena arena) throws SpiceException {
        try {
            if ((int) failed.invokeExact(ctx) != 0)
                throw readAndResetError(arena);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("SPICE error check failed", e);
        }
    }

    private static SpiceException errorOrDefault(Arena arena, String fallback) throws Throwable {
        if ((int) failed.invokeExact(ctx) != 0)
            return readAndResetError(arena);
        return new SpiceException(fallback);
    }

    private static SpiceException readAndResetError(Arena arena) throws Throwable {
        try {
            MemorySegment shortBuf = arena.allocate(SHORT_LEN);
            MemorySegment longBuf = arena.allocate(LONG_LEN);
            getmsg.invokeExact(ctx, arena.allocateFrom("SHORT"), SHORT_LEN, shortBuf);
            getmsg.invokeExact(ctx, arena.allocateFrom("LONG"), LONG_LEN, longBuf);
            String shortMsg = shortBuf.getString(0);
            String longMsg = longBuf.getString(0);
            return new SpiceException(longMsg.isEmpty() ? shortMsg : shortMsg + ": " + longMsg);
        } finally {
            reset.invokeExact(ctx);
        }
    }

    static void loadKernels(List<String> files) throws SpiceException {
        if (files.isEmpty())
            return;
        try (Arena arena = Arena.ofConfined()) {
            lock.lock();
            try {
                for (String file : files) {
                    furnsh.invokeExact(ctx, arena.allocateFrom(file));
                    checkError(arena);
                }
            } finally {
                lock.unlock();
            }
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_furnsh failed", e);
        }
    }

    public static double[] gdpool(String name, int start, int room) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(name);
            MemorySegment n = arena.allocate(I);
            MemorySegment values = arena.allocate(D, Math.max(room, 1));
            MemorySegment found = arena.allocate(I);
            int count;
            lock.lock();
            try {
                gdpool.invokeExact(ctx, nameSeg, start, room, n, values, found);
                checkError(arena);
                if (found.get(I, 0) == 0)
                    return new double[0];
                count = n.get(I, 0);
            } finally {
                lock.unlock();
            }
            double[] result = new double[count];
            MemorySegment.copy(values, D, 0, result, 0, count);
            return result;
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_gdpool failed", e);
        }
    }

    public static int bods2c(String name) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment nameSeg = arena.allocateFrom(name);
            MemorySegment code = arena.allocate(I);
            MemorySegment found = arena.allocate(I);
            lock.lock();
            try {
                bods2c.invokeExact(ctx, nameSeg, code, found);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            if (found.get(I, 0) == 0)
                throw new SpiceException("Unknown SPICE body: " + name);
            return code.get(I, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_bods2c failed", e);
        }
    }

    public static double str2et(String timstr) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment timstrSeg = arena.allocateFrom(timstr);
            MemorySegment et = arena.allocate(D);
            lock.lock();
            try {
                str2et.invokeExact(ctx, timstrSeg, et);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            return et.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_str2et failed", e);
        }
    }

    public static String et2utc(double et, String format, int prec) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            int len = 64;
            MemorySegment formatSeg = arena.allocateFrom(format);
            MemorySegment out = arena.allocate(len);
            lock.lock();
            try {
                et2utc.invokeExact(ctx, et, formatSeg, prec, len, out);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            return out.getString(0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_et2utc failed", e);
        }
    }

    public static double deltet(double epoch, String eptype) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment eptypeSeg = arena.allocateFrom(eptype);
            MemorySegment delta = arena.allocate(D);
            lock.lock();
            try {
                deltet.invokeExact(ctx, epoch, eptypeSeg, delta);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            return delta.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_deltet failed", e);
        }
    }

    public static void spkpos(String target, double et, String ref, String abcorr, String obs,
                              double[] ptarg, double[] lt) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment targetSeg = arena.allocateFrom(target);
            MemorySegment refSeg = arena.allocateFrom(ref);
            MemorySegment abcorrSeg = arena.allocateFrom(abcorr);
            MemorySegment obsSeg = arena.allocateFrom(obs);
            MemorySegment posSeg = arena.allocate(D, 3);
            MemorySegment ltSeg = arena.allocate(D);
            lock.lock();
            try {
                spkpos.invokeExact(ctx, targetSeg, et, refSeg, abcorrSeg, obsSeg, posSeg, ltSeg);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            MemorySegment.copy(posSeg, D, 0, ptarg, 0, 3);
            if (lt != null)
                lt[0] = ltSeg.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_spkpos failed", e);
        }
    }

    public static void spkezr(String target, double et, String ref, String abcorr, String obs,
                              double[] starg, double[] lt) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment targetSeg = arena.allocateFrom(target);
            MemorySegment refSeg = arena.allocateFrom(ref);
            MemorySegment abcorrSeg = arena.allocateFrom(abcorr);
            MemorySegment obsSeg = arena.allocateFrom(obs);
            MemorySegment stateSeg = arena.allocate(D, 6);
            MemorySegment ltSeg = arena.allocate(D);
            lock.lock();
            try {
                spkezr.invokeExact(ctx, targetSeg, et, refSeg, abcorrSeg, obsSeg, stateSeg, ltSeg);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            MemorySegment.copy(stateSeg, D, 0, starg, 0, 6);
            if (lt != null)
                lt[0] = ltSeg.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_spkezr failed", e);
        }
    }

    public static double[] spkezpBatch(int targ, double[] ets, String ref, String abcorr, int obs) throws SpiceException, InterruptedException {
        return runBatch(spkezpBatch, "spice_spkezp_batch", 3, targ, ets, ref, abcorr, obs);
    }

    public static double[] spkezBatch(int targ, double[] ets, String ref, String abcorr, int obs) throws SpiceException, InterruptedException {
        return runBatch(spkezBatch, "spice_spkez_batch", 6, targ, ets, ref, abcorr, obs);
    }

    private static double[] runBatch(MethodHandle fn, String op, int stride, int targ, double[] ets,
                                     String ref, String abcorr, int obs) throws SpiceException, InterruptedException {
        if (Thread.interrupted())
            throw new InterruptedException();
        if (ets.length == 0)
            return new double[0];
        int chunk = Math.min(ets.length, BATCH_CHUNK);
        double[] out = new double[Math.multiplyExact(ets.length, stride)];
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment refSeg = arena.allocateFrom(ref);
            MemorySegment abcorrSeg = arena.allocateFrom(abcorr);
            MemorySegment etsSeg = arena.allocate(D, chunk);
            MemorySegment outSeg = arena.allocate(D, (long) chunk * stride);
            for (int offset = 0; offset < ets.length; offset += chunk) {
                if (Thread.interrupted())
                    throw new InterruptedException();
                int count = Math.min(chunk, ets.length - offset);
                MemorySegment.copy(ets, offset, etsSeg, D, 0, count);
                lock.lockInterruptibly();
                try {
                    if ((int) fn.invokeExact(ctx, targ, count, etsSeg, refSeg, abcorrSeg, obs, outSeg, MemorySegment.NULL) != 0)
                        throw errorOrDefault(arena, op + " failed");
                } finally {
                    lock.unlock();
                }
                MemorySegment.copy(outSeg, D, 0, out, offset * stride, count * stride);
            }
            return out;
        } catch (SpiceException | InterruptedException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(op + " failed", e);
        }
    }

    public static double[][] pxform(String from, String to, double et) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment fromSeg = arena.allocateFrom(from);
            MemorySegment toSeg = arena.allocateFrom(to);
            MemorySegment matSeg = arena.allocate(D, 9);
            lock.lock();
            try {
                pxform.invokeExact(ctx, fromSeg, toSeg, et, matSeg);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            double[][] m = new double[3][3];
            for (int row = 0; row < 3; row++)
                MemorySegment.copy(matSeg, D, (long) row * 3 * Double.BYTES, m[row], 0, 3);
            return m;
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_pxform failed", e);
        }
    }

    public static double[] pxformEuler(String from, String to, double et, int axis3, int axis2, int axis1) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment fromSeg = arena.allocateFrom(from);
            MemorySegment toSeg = arena.allocateFrom(to);
            MemorySegment matSeg = arena.allocate(D, 9);
            MemorySegment a3 = arena.allocate(D);
            MemorySegment a2 = arena.allocate(D);
            MemorySegment a1 = arena.allocate(D);
            lock.lock();
            try {
                pxform.invokeExact(ctx, fromSeg, toSeg, et, matSeg);
                checkError(arena);
                m2eul.invokeExact(ctx, matSeg, axis3, axis2, axis1, a3, a2, a1);
                checkError(arena);
            } finally {
                lock.unlock();
            }
            return new double[]{a3.get(D, 0), a2.get(D, 0), a1.get(D, 0)};
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_pxform/spice_m2eul failed", e);
        }
    }

    private CSPICE() {}

}
