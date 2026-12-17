package org.helioviewer.jhv.opengl;

import java.awt.Canvas;
import java.awt.EventQueue;
import java.awt.Frame;
import java.lang.reflect.Method;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.helioviewer.jhv.opengl.angle.MacAngleBridge;

import sun.lwawt.macosx.LWCToolkit;

public final class MacMetalHostTest extends Canvas {
    private MacAngleBridge.Host host;

    public static void main(String[] args) throws Exception {
        Frame frame = new Frame("Metal host test");
        MacMetalHostTest canvas = new MacMetalHostTest();
        try {
            EventQueue.invokeAndWait(() -> {
                frame.add(canvas);
                frame.setSize(320, 240);
                frame.setVisible(true);
            });
            MacAngleBridge.prewarm();
            // ScreenMenu waits for Swing in a nested AppKit run loop.
            FutureTask<Void> appKit = new FutureTask<>(() -> {
                FutureTask<Void> task = new FutureTask<>(canvas::attach, null);
                LWCToolkit.invokeAndWait(task, canvas);
                if (!task.isDone())
                    throw new AssertionError("AppKit timed out waiting for the Metal host");
                return task.get();
            });
            Method post = LWCToolkit.class.getDeclaredMethod("performOnMainThreadAfterDelay", Runnable.class, long.class);
            post.setAccessible(true);
            post.invoke(null, appKit, 1L);
            appKit.get(20, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            // Stock OpenJDK can wait indefinitely. Disposal would block on the same event thread.
            System.err.println("AppKit did not finish the Metal host callback within 20 seconds");
            System.exit(1);
        } finally {
            EventQueue.invokeAndWait(frame::dispose);
        }
        System.out.println("MacMetalHostTest passed");
    }

    private void attach() {
        host = MacAngleBridge.create(this, 0, 0, getWidth(), getHeight());
        if (host == null)
            throw new AssertionError("Missing Metal host");
        MacAngleBridge.setScale(host.handle(), 2);
    }

    @Override
    public void removeNotify() {
        // As in AngleCanvas, keep the JAWT layer alive until the peer is removed.
        try {
            if (host != null)
                MacAngleBridge.destroy(host.handle());
        } finally {
            host = null;
            super.removeNotify();
        }
    }
}
