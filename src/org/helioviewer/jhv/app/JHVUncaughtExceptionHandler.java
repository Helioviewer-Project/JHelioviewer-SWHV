package org.helioviewer.jhv.app;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.atomic.AtomicBoolean;

public final class JHVUncaughtExceptionHandler implements Thread.UncaughtExceptionHandler {

    private static final JHVUncaughtExceptionHandler instance = new JHVUncaughtExceptionHandler();

    public static void setupHandlerForThread() {
        Thread.setDefaultUncaughtExceptionHandler(instance);
    }

    private final AtomicBoolean alreadySent = new AtomicBoolean(false);

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        if (alreadySent.compareAndSet(false, true))
            Message.uncaught(format(t, e));
    }

    // Do not use the logger here; this must work even before logging initialization.
    private static String format(Thread t, Throwable e) {
        StringWriter stackTrace = new StringWriter();
        e.printStackTrace(new PrintWriter(stackTrace));

        String msg = "";
        msg += "Uncaught Exception in " + AppInfo.userAgent;
        msg += "\nThread: " + t;
        msg += "\nMessage: " + e.getMessage();
        msg += "\nStacktrace:\n";
        msg += stackTrace;
        msg += "Log:\n" + Log.get();
        return msg;
    }

    private JHVUncaughtExceptionHandler() {}
}
