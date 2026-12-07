package org.helioviewer.jhv.app;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextArea;

import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.TransferAccess;
import org.helioviewer.jhv.gui.component.HTMLPane;
import org.helioviewer.jhv.gui.dialog.BaseDialog;
import org.helioviewer.jhv.thread.UiThread;

public final class JHVUncaughtExceptionHandler {

    // This method should be called once when the application starts
    public static void setupHandlerForThread(boolean headless) {
        Thread.setDefaultUncaughtExceptionHandler(headless ? new Headless() : new Presenter(JHVUncaughtExceptionHandler::showErrorDialog));
    }

    // A frontend without Swing dialogs shows the report itself, on the UI thread.
    public static void setPresenter(Consumer<String> show) {
        Thread.setDefaultUncaughtExceptionHandler(new Presenter(show));
    }

    private abstract static class Base implements Thread.UncaughtExceptionHandler {
        private final AtomicBoolean alreadySent = new AtomicBoolean(false);

        @Override
        public final void uncaughtException(Thread t, Throwable e) {
            if (alreadySent.compareAndSet(false, true))
                handle(format(t, e));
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

        abstract void handle(String msg);
    }

    private static final class Presenter extends Base {
        private final Consumer<String> show;

        Presenter(Consumer<String> _show) {
            show = _show;
        }

        @Override
        void handle(String msg) {
            UiThread.post(() -> show.accept(msg));
        }
    }

    private static void showErrorDialog(String msg) {
        HTMLPane report = new HTMLPane();
        report.setOpaque(false);
        report.addHyperlinkListener(DesktopIntegration.hyperOpenURL);
        report.setBorder(BorderFactory.createEmptyBorder(0, 0, BaseDialog.GAP, 0));
        report.setText("Fatal error detected." +
                "<p>Please email this report at <a href='mailto:" + AppInfo.emailAddress + "'>" + AppInfo.emailAddress + "</a> " +
                "or use it to open an issue at <a href='" + AppInfo.bugURL + "'>" + AppInfo.bugURL + "</a>.<br/>");

        JButton copy = new JButton("Copy Report");
        copy.addActionListener(e -> TransferAccess.writeClipboard(msg));
        JPanel copyPanel = new JPanel(new BorderLayout());
        copyPanel.add(copy, BorderLayout.LINE_START);

        JTextArea textArea = new JTextArea();
        textArea.setText(msg);
        textArea.setCaretPosition(0);
        textArea.setEditable(false);
        textArea.setLineWrap(true);
        JScrollPane scrollPane = new JScrollPane(textArea);
        scrollPane.setPreferredSize(new Dimension(600, 400));

        Object[] objects = new Object[]{report, copyPanel, new JSeparator(), scrollPane};

        JOptionPane optionPane = new JOptionPane();
        optionPane.setMessage(objects);
        optionPane.setMessageType(JOptionPane.ERROR_MESSAGE);
        optionPane.setOptions(new String[]{"Quit JHelioviewer", "Continue"});
        optionPane.createDialog("JHelioviewer: Fatal Error").setVisible(true);

        if ("Quit JHelioviewer".equals(optionPane.getValue()))
            System.exit(1);
    }

    private static final class Headless extends Base {
        @Override
        void handle(String msg) {
            System.err.println(msg);
            System.exit(1);
        }
    }

    private JHVUncaughtExceptionHandler() {}
}
