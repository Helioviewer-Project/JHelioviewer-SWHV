package org.helioviewer.jhv.gui;

import java.awt.EventQueue;

import javax.annotation.Nonnull;

import org.helioviewer.jhv.thread.UiThread;

// The AWT event dispatch thread as the UI thread.
public final class AwtUiThread implements UiThread.Impl {

    @Override
    public void post(@Nonnull Runnable task) {
        EventQueue.invokeLater(task);
    }

    @Override
    public boolean isUiThread() {
        return EventQueue.isDispatchThread();
    }

}
