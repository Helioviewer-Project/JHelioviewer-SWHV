package org.helioviewer.jhv.opengl.angle;

import java.awt.Canvas;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

import org.helioviewer.jhv.app.Platform;

public final class MacAngleBridge {
    public record Host(long handle, long layer) {}

    private static final SymbolLookup LOOKUP = Platform.loadLibrary("jhvmetalhost");

    private static final MethodHandle CREATE = Platform.downcall(LOOKUP, "jhv_metal_host_create",
            ValueLayout.ADDRESS, ValueLayout.ADDRESS,
            ValueLayout.JAVA_DOUBLE, ValueLayout.JAVA_DOUBLE, ValueLayout.JAVA_DOUBLE, ValueLayout.JAVA_DOUBLE);
    private static final MethodHandle GET_LAYER = Platform.downcall(LOOKUP, "jhv_metal_host_get_layer",
            ValueLayout.ADDRESS, ValueLayout.ADDRESS);
    private static final MethodHandle SET_SCALE = Platform.downcall(LOOKUP, "jhv_metal_host_set_scale",
            null, ValueLayout.ADDRESS, ValueLayout.JAVA_DOUBLE);
    private static final MethodHandle DESTROY = Platform.downcall(LOOKUP, "jhv_metal_host_destroy",
            null, ValueLayout.ADDRESS);

    public static void prewarm() {
        // Force class initialization and native symbol resolution before the first canvas attach.
    }

    public static Host create(Canvas canvas, double x, double y, double width, double height) {
        return AngleJAWT.withPlatformInfo(canvas, platformInfo -> {
            if (platformInfo == 0L)
                return null;

            long handle = 0L;
            try {
                MemorySegment surfaceLayers = MemorySegment.ofAddress(platformInfo);
                handle = ((MemorySegment) CREATE.invokeExact(surfaceLayers, x, y, width, height)).address();
                if (handle == 0L)
                    return null;

                MemorySegment metalHost = MemorySegment.ofAddress(handle);
                long layer = ((MemorySegment) GET_LAYER.invokeExact(metalHost)).address();
                if (layer == 0L)
                    throw new IllegalStateException("Metal host did not expose a CAMetalLayer");
                return new Host(handle, layer);
            } catch (RuntimeException | Error e) {
                if (handle != 0L)
                    destroy(handle);
                throw e;
            } catch (Throwable t) {
                if (handle != 0L)
                    destroy(handle);
                throw new IllegalStateException("Failed to create Metal host layer", t);
            }
        });
    }

    public static void setScale(long handle, double scale) {
        try {
            MemorySegment metalHost = MemorySegment.ofAddress(handle);
            SET_SCALE.invokeExact(metalHost, scale);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to scale Metal host layer", t);
        }
    }

    public static void destroy(long handle) {
        if (handle == 0L)
            return;

        try {
            MemorySegment metalHost = MemorySegment.ofAddress(handle);
            DESTROY.invokeExact(metalHost);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to destroy Metal host layer", t);
        }
    }

    private MacAngleBridge() {}
}
