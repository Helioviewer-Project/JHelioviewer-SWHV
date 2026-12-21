package org.helioviewer.jhv.opengl;

import java.awt.BorderLayout;
import java.awt.Canvas;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.opengl.angle.WinAngleBridge;
import org.helioviewer.jhv.thread.UiThread;

@SuppressWarnings("restricted")
public final class WindowsCanvasTest {

    private static final int SWP_NOSIZE = 0x0001;
    private static final int SWP_NOZORDER = 0x0004;
    private static final int SWP_NOACTIVATE = 0x0010;

    private static final class User32 {
        private static final Linker LINKER = Linker.nativeLinker();
        private static final SymbolLookup LIB = SymbolLookup.libraryLookup("user32.dll", Arena.global());

        private static final MethodHandle getWindowRect = LINKER.downcallHandle(
                LIB.find("GetWindowRect").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
        private static final MethodHandle setWindowPos = LINKER.downcallHandle(
                LIB.find("SetWindowPos").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
    }

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Platform.init();
        if (!Platform.isWindows())
            return;
        Directories.createPersistentDirs();
        SwingUtilities.invokeAndWait(WindowsCanvasTest::checkPosition);
        System.out.println("WindowsCanvasTest passed");
    }

    private static void checkPosition() {
        JFrame frame = new JFrame("Canvas positioning test");
        try {
            JPanel content = new JPanel(new BorderLayout());
            JPanel toolbar = new JPanel();
            toolbar.setPreferredSize(new Dimension(400, 47));
            content.add(toolbar, BorderLayout.NORTH);
            JPanel sidebar = new JPanel();
            sidebar.setPreferredSize(new Dimension(173, 300));
            content.add(sidebar, BorderLayout.WEST);
            Canvas canvas = new Canvas();
            content.add(canvas, BorderLayout.CENTER);
            frame.setContentPane(content);
            frame.setBounds(30, 40, 640, 420);
            frame.setVisible(true);
            long handle = WinAngleBridge.hwnd(canvas);
            if (handle == 0L)
                throw new AssertionError("Missing canvas HWND");
            Rectangle javaBounds = canvas.getBounds();
            Rectangle original = nativeBounds(handle);
            // Reproduce the DPI peer update that loses the lightweight parent offsets.
            try {
                if ((int) User32.setWindowPos.invokeExact(MemorySegment.ofAddress(handle), MemorySegment.NULL,
                        0, 0, 0, 0, SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE) == 0)
                    throw new AssertionError("Cannot reposition canvas");
            } catch (RuntimeException | Error e) {
                throw e;
            } catch (Throwable t) {
                throw new AssertionError(t);
            }
            if (original.equals(nativeBounds(handle)))
                throw new AssertionError("Canvas was not displaced");
            WinAngleBridge.syncPosition(canvas);
            if (!original.equals(nativeBounds(handle)))
                throw new AssertionError("Canvas position not restored: " + original + " versus " + nativeBounds(handle));
            if (!javaBounds.equals(canvas.getBounds()))
                throw new AssertionError("Canvas logical bounds changed");
        } finally {
            frame.dispose();
        }
    }

    private static Rectangle nativeBounds(long handle) {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment bounds = arena.allocate(ValueLayout.JAVA_INT, 4);
            if ((int) User32.getWindowRect.invokeExact(MemorySegment.ofAddress(handle), bounds) == 0)
                throw new AssertionError("Cannot read canvas bounds");
            int left = bounds.getAtIndex(ValueLayout.JAVA_INT, 0);
            int top = bounds.getAtIndex(ValueLayout.JAVA_INT, 1);
            int right = bounds.getAtIndex(ValueLayout.JAVA_INT, 2);
            int bottom = bounds.getAtIndex(ValueLayout.JAVA_INT, 3);
            return new Rectangle(left, top, right - left, bottom - top);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }
}
