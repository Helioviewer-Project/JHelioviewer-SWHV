package org.helioviewer.jhv.opengl.angle;

import java.awt.Canvas;
import java.awt.Component;
import java.awt.Window;
import java.awt.geom.AffineTransform;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

import org.lwjgl.system.jawt.JAWTWin32DrawingSurfaceInfo;

@SuppressWarnings("restricted")
public final class WinAngleBridge {

    private static final int GWL_HWNDPARENT = -8;
    private static final int SWP_NOSIZE = 0x0001;
    private static final int SWP_NOZORDER = 0x0004;
    private static final int SWP_NOACTIVATE = 0x0010;

    private static final class User32 {
        private static final Linker LINKER = Linker.nativeLinker();
        private static final SymbolLookup LIB = SymbolLookup.libraryLookup("user32.dll", Arena.global());

        private static final MethodHandle getWindowLongPtr = downcall("GetWindowLongPtrW",
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
        private static final MethodHandle getWindowRect = downcall("GetWindowRect",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        private static final MethodHandle clientToScreen = downcall("ClientToScreen",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        private static final MethodHandle setWindowPos = downcall("SetWindowPos",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));

        private static MethodHandle downcall(String name, FunctionDescriptor descriptor) {
            return LINKER.downcallHandle(LIB.find(name).orElseThrow(), descriptor);
        }
    }

    public static long hwnd(Canvas canvas) {
        Long hwnd = AngleJAWT.withPlatformInfo(canvas, platformInfo -> {
            if (platformInfo == 0L)
                return 0L;
            return JAWTWin32DrawingSurfaceInfo.create(platformInfo).hwnd();
        });
        return hwnd == null ? 0L : hwnd;
    }

    // AWT's Windows DPI update omits lightweight ancestors when repositioning the peer.
    public static void syncPosition(Canvas canvas) {
        int x = canvas.getX();
        int y = canvas.getY();
        Component parent = canvas.getParent();
        while (parent != null && parent.isLightweight()) {
            x += parent.getX();
            y += parent.getY();
            parent = parent.getParent();
        }
        AffineTransform transform = canvas.getGraphicsConfiguration().getDefaultTransform();
        // Match AWT's native ClipRound, which rounds exact halves down.
        x = (int) Math.ceil(x * transform.getScaleX() - .5);
        y = (int) Math.ceil(y * transform.getScaleY() - .5);
        long handle = hwnd(canvas);
        if (handle == 0L)
            return;
        MemorySegment hwnd = MemorySegment.ofAddress(handle);
        try {
            if (parent instanceof Window) {
                // Java's logical insets lose precision at fractional display scales.
                try (Arena arena = Arena.ofConfined()) {
                    MemorySegment window = (MemorySegment) User32.getWindowLongPtr.invokeExact(hwnd, GWL_HWNDPARENT);
                    // Win32 RECT: left, top, right, bottom (4 x int32); POINT: x, y (2 x int32, zero-initialized).
                    MemorySegment bounds = arena.allocate(ValueLayout.JAVA_INT, 4);
                    MemorySegment client = arena.allocate(ValueLayout.JAVA_INT, 2);
                    if ((int) User32.getWindowRect.invokeExact(window, bounds) == 0
                            || (int) User32.clientToScreen.invokeExact(window, client) == 0)
                        throw new IllegalStateException("Cannot read Windows canvas parent bounds");
                    x -= client.getAtIndex(ValueLayout.JAVA_INT, 0) - bounds.getAtIndex(ValueLayout.JAVA_INT, 0);
                    y -= client.getAtIndex(ValueLayout.JAVA_INT, 1) - bounds.getAtIndex(ValueLayout.JAVA_INT, 1);
                }
            }
            if ((int) User32.setWindowPos.invokeExact(hwnd, MemorySegment.NULL, x, y, 0, 0,
                    SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE) == 0)
                throw new IllegalStateException("Cannot synchronize Windows canvas position");
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to call Win32 user32.dll", t);
        }
    }

    private WinAngleBridge() {}
}
