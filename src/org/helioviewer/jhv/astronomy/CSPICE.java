package org.helioviewer.jhv.astronomy;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.ref.Reference;
import java.nio.file.Path;
import java.util.List;

import org.helioviewer.jhv.app.Platform;

import org.lwjgl.system.LibraryResource;

// FFM binding of libspicectx (thread-safe NAIF SPICELIB N0067).
// Each platform thread owns its own native SPICE state synced from the latest
// saved kernel snapshot via spice_ctx_load().
@SuppressWarnings("restricted")
public final class CSPICE {

    private static final ValueLayout.OfInt I = ValueLayout.JAVA_INT;
    private static final ValueLayout.OfDouble D = ValueLayout.JAVA_DOUBLE;
    private static final MemoryLayout P = ValueLayout.ADDRESS;
    private static final int SHORT_LEN = 64;
    private static final int LONG_LEN = 1841;

    private static final MethodHandle ctxSave;
    private static final MethodHandle ctxLoad;
    private static final MethodHandle ctxFree;
    private static final MethodHandle erract;
    private static final MethodHandle errdev;
    private static final MethodHandle trcoff;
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

    private static volatile MemorySegment kernels = MemorySegment.NULL;

    static {
        if (Platform.getResourceDir() == null)
            Platform.init();
        Path path = LibraryResource.load(CSPICE.class, "jhv",
                Platform.getResourceDir().substring(1) + System.mapLibraryName("spicectx"));
        SymbolLookup library = SymbolLookup.libraryLookup(path, Arena.global());
        ctxSave = bind(library, "spice_ctx_save", P);
        ctxLoad = bind(library, "spice_ctx_load", I, P);
        ctxFree = bind(library, "spice_ctx_free", null, P);
        erract = bind(library, "erract_c", null, P, I, P);
        errdev = bind(library, "errdev_c", null, P, I, P);
        trcoff = bind(library, "trcoff_c", null);
        failed = bind(library, "failed_c", I);
        getmsg = bind(library, "getmsg_c", null, P, I, P);
        reset = bind(library, "reset_c", null);
        furnsh = bind(library, "furnsh_c", null, P);
        gdpool = bind(library, "gdpool_c", null, P, I, I, P, P, P);
        bods2c = bind(library, "bods2c_c", null, P, P, P);
        str2et = bind(library, "str2et_c", null, P, P);
        et2utc = bind(library, "et2utc_c", null, D, P, I, I, P);
        deltet = bind(library, "deltet_c", null, D, P, P);
        spkpos = bind(library, "spkpos_c", null, P, D, P, P, P, P, P);
        spkezr = bind(library, "spkezr_c", null, P, D, P, P, P, P, P);
        pxform = bind(library, "pxform_c", null, P, P, D, P);
        m2eul = bind(library, "m2eul_c", null, P, I, I, I, P, P, P);
        spkezpBatch = bind(library, "spice_spkezp_batch", I, I, I, P, P, P, I, P, P);
        spkezBatch = bind(library, "spice_spkez_batch", I, I, I, P, P, P, I, P, P);
    }

    private static MethodHandle bind(SymbolLookup library, String name, MemoryLayout returnLayout, MemoryLayout... argLayouts) {
        FunctionDescriptor descriptor = returnLayout == null
                ? FunctionDescriptor.ofVoid(argLayouts)
                : FunctionDescriptor.of(returnLayout, argLayouts);
        return Linker.nativeLinker().downcallHandle(library.find(name).orElseThrow(), descriptor);
    }

    private static void freeContext(MemorySegment handle) {
        try {
            ctxFree.invokeExact(handle);
        } catch (Throwable e) {
            throw new IllegalStateException("spice_ctx_free failed", e);
        }
    }

    private static void requirePlatformThread() {
        if (Thread.currentThread().isVirtual())
            throw new IllegalStateException("SPICE calls require a platform thread");
    }

    private static void initErrorPolicy(Arena arena) throws Throwable {
        MemorySegment setOp = arena.allocateFrom("SET");
        MemorySegment retAct = arena.allocateFrom("RETURN");
        MemorySegment nullDev = arena.allocateFrom("NULL");
        erract.invokeExact(setOp, (int) retAct.byteSize(), retAct);
        errdev.invokeExact(setOp, (int) nullDev.byteSize(), nullDev);
        trcoff.invokeExact();
    }

    private static void ensureLoaded(Arena arena) throws SpiceException {
        requirePlatformThread();
        MemorySegment snapshot = kernels;
        try {
            if (snapshot.equals(MemorySegment.NULL)) {
                initErrorPolicy(arena);
                return;
            }
            if ((int) ctxLoad.invokeExact(snapshot) != 0)
                throw errorOrDefault(arena, "spice_ctx_load failed");
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("SPICE context load failed", e);
        } finally {
            Reference.reachabilityFence(snapshot);
        }
    }

    private static void checkError(Arena arena) throws SpiceException {
        try {
            if ((int) failed.invokeExact() != 0)
                throw readAndResetError(arena);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("SPICE error check failed", e);
        }
    }

    private static SpiceException errorOrDefault(Arena arena, String fallback) throws Throwable {
        if ((int) failed.invokeExact() != 0)
            return readAndResetError(arena);
        return new SpiceException(fallback);
    }

    private static SpiceException readAndResetError(Arena arena) throws Throwable {
        MemorySegment shortBuf = arena.allocate(SHORT_LEN);
        MemorySegment longBuf = arena.allocate(LONG_LEN);
        getmsg.invokeExact(arena.allocateFrom("SHORT"), SHORT_LEN, shortBuf);
        getmsg.invokeExact(arena.allocateFrom("LONG"), LONG_LEN, longBuf);
        reset.invokeExact();
        String shortMsg = shortBuf.getString(0);
        String longMsg = longBuf.getString(0);
        return new SpiceException(longMsg.isEmpty() ? shortMsg : shortMsg + ": " + longMsg);
    }

    static synchronized void loadKernels(List<String> files) throws SpiceException {
        requirePlatformThread();
        MemorySegment prev = kernels;
        if (files.isEmpty() && !prev.equals(MemorySegment.NULL))
            return;
        try (Arena arena = Arena.ofConfined()) {
            if ((int) ctxLoad.invokeExact(MemorySegment.NULL) != 0)
                throw new SpiceException("spice_ctx_load(NULL) failed");
            initErrorPolicy(arena);
            if (!prev.equals(MemorySegment.NULL) && (int) ctxLoad.invokeExact(prev) != 0)
                throw errorOrDefault(arena, "spice_ctx_load failed");
            for (String file : files) {
                furnsh.invokeExact(arena.allocateFrom(file));
                checkError(arena);
            }
            MemorySegment raw = (MemorySegment) ctxSave.invokeExact();
            if (raw.equals(MemorySegment.NULL))
                throw errorOrDefault(arena, "spice_ctx_save failed");
            kernels = raw.reinterpret(0, Arena.ofAuto(), CSPICE::freeContext);
        } catch (SpiceException e) {
            clearCallingThread();
            throw e;
        } catch (Throwable e) {
            clearCallingThread();
            throw new IllegalStateException("SPICE kernel load failed", e);
        } finally {
            Reference.reachabilityFence(prev);
        }
    }

    private static void clearCallingThread() {
        try {
            if ((int) failed.invokeExact() != 0)
                reset.invokeExact();
            int ignored = (int) ctxLoad.invokeExact(MemorySegment.NULL);
            if (ignored != 0)
                reset.invokeExact();
        } catch (Throwable ignored) {
        }
    }

    public static double[] gdpool(String name, int start, int room) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment n = arena.allocate(I);
            MemorySegment values = arena.allocate(D, room);
            MemorySegment found = arena.allocate(I);
            gdpool.invokeExact(arena.allocateFrom(name), start, room, n, values, found);
            checkError(arena);
            if (found.get(I, 0) == 0)
                return new double[0];
            int count = n.get(I, 0);
            double[] result = new double[count];
            MemorySegment.copy(values, D, 0, result, 0, count);
            return result;
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("gdpool_c failed", e);
        }
    }

    public static int bods2c(String name) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment code = arena.allocate(I);
            MemorySegment found = arena.allocate(I);
            bods2c.invokeExact(arena.allocateFrom(name), code, found);
            checkError(arena);
            if (found.get(I, 0) == 0)
                throw new SpiceException("Unknown SPICE body: " + name);
            return code.get(I, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("bods2c_c failed", e);
        }
    }

    public static double str2et(String timstr) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment et = arena.allocate(D);
            str2et.invokeExact(arena.allocateFrom(timstr), et);
            checkError(arena);
            return et.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("str2et_c failed", e);
        }
    }

    public static String et2utc(double et, String format, int prec) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            int len = 64;
            MemorySegment out = arena.allocate(len);
            et2utc.invokeExact(et, arena.allocateFrom(format), prec, len, out);
            checkError(arena);
            return out.getString(0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("et2utc_c failed", e);
        }
    }

    public static double deltet(double epoch, String eptype) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment delta = arena.allocate(D);
            deltet.invokeExact(epoch, arena.allocateFrom(eptype), delta);
            checkError(arena);
            return delta.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("deltet_c failed", e);
        }
    }

    public static void spkpos(String target, double et, String ref, String abcorr, String obs,
                              double[] ptarg, double[] lt) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment posSeg = arena.allocate(D, 3);
            MemorySegment ltSeg = arena.allocate(D);
            spkpos.invokeExact(arena.allocateFrom(target), et, arena.allocateFrom(ref),
                    arena.allocateFrom(abcorr), arena.allocateFrom(obs), posSeg, ltSeg);
            checkError(arena);
            MemorySegment.copy(posSeg, D, 0, ptarg, 0, 3);
            if (lt != null)
                lt[0] = ltSeg.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spkpos_c failed", e);
        }
    }

    public static void spkezr(String target, double et, String ref, String abcorr, String obs,
                              double[] starg, double[] lt) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment stateSeg = arena.allocate(D, 6);
            MemorySegment ltSeg = arena.allocate(D);
            spkezr.invokeExact(arena.allocateFrom(target), et, arena.allocateFrom(ref),
                    arena.allocateFrom(abcorr), arena.allocateFrom(obs), stateSeg, ltSeg);
            checkError(arena);
            MemorySegment.copy(stateSeg, D, 0, starg, 0, 6);
            if (lt != null)
                lt[0] = ltSeg.get(D, 0);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spkezr_c failed", e);
        }
    }

    public static double[] spkezpBatch(int targ, double[] ets, String ref, String abcorr, int obs) throws SpiceException {
        if (ets.length == 0)
            return new double[0];
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment etsSeg = arena.allocateFrom(D, ets);
            MemorySegment outSeg = arena.allocate(D, (long) ets.length * 3);
            if ((int) spkezpBatch.invokeExact(targ, ets.length, etsSeg, arena.allocateFrom(ref),
                    arena.allocateFrom(abcorr), obs, outSeg, MemorySegment.NULL) != 0)
                throw errorOrDefault(arena, "spice_spkezp_batch failed");
            return outSeg.toArray(D);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_spkezp_batch failed", e);
        }
    }

    public static double[] spkezBatch(int targ, double[] ets, String ref, String abcorr, int obs) throws SpiceException {
        if (ets.length == 0)
            return new double[0];
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment etsSeg = arena.allocateFrom(D, ets);
            MemorySegment outSeg = arena.allocate(D, (long) ets.length * 6);
            if ((int) spkezBatch.invokeExact(targ, ets.length, etsSeg, arena.allocateFrom(ref),
                    arena.allocateFrom(abcorr), obs, outSeg, MemorySegment.NULL) != 0)
                throw errorOrDefault(arena, "spice_spkez_batch failed");
            return outSeg.toArray(D);
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("spice_spkez_batch failed", e);
        }
    }

    public static double[][] pxform(String from, String to, double et) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment matSeg = arena.allocate(D, 9);
            pxform.invokeExact(arena.allocateFrom(from), arena.allocateFrom(to), et, matSeg);
            checkError(arena);
            double[][] m = new double[3][3];
            for (int row = 0; row < 3; row++)
                MemorySegment.copy(matSeg, D, (long) row * 3 * Double.BYTES, m[row], 0, 3);
            return m;
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("pxform_c failed", e);
        }
    }

    public static double[] m2eul(double[][] r, int axis3, int axis2, int axis1) throws SpiceException {
        try (Arena arena = Arena.ofConfined()) {
            ensureLoaded(arena);
            MemorySegment matSeg = arena.allocate(D, 9);
            for (int row = 0; row < 3; row++)
                MemorySegment.copy(r[row], 0, matSeg, D, (long) row * 3 * Double.BYTES, 3);
            MemorySegment a3 = arena.allocate(D);
            MemorySegment a2 = arena.allocate(D);
            MemorySegment a1 = arena.allocate(D);
            m2eul.invokeExact(matSeg, axis3, axis2, axis1, a3, a2, a1);
            checkError(arena);
            return new double[]{a3.get(D, 0), a2.get(D, 0), a1.get(D, 0)};
        } catch (SpiceException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("m2eul_c failed", e);
        }
    }

    private CSPICE() {}

}
