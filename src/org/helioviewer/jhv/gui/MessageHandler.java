package org.helioviewer.jhv.gui;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JTextArea;
import javax.swing.UIManager;

import org.helioviewer.jhv.app.AppInfo;
import org.helioviewer.jhv.app.Message;
import org.helioviewer.jhv.gui.component.HTMLPane;
import org.helioviewer.jhv.gui.dialog.BaseDialog;
import org.helioviewer.jhv.gui.dialog.TextDialog;

public final class MessageHandler implements Message.Handler {

    @Override
    public void err(String title, Object msg) {
        show(title, msg, JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void warn(String title, Object msg) {
        show(title, msg, JOptionPane.WARNING_MESSAGE);
    }

    @Override
    public void fatalErr(String msg) {
        String text = Message.format(msg);
        Runnable show = () -> JOptionPane.showMessageDialog(null, text, "Fatal Error", JOptionPane.ERROR_MESSAGE);
        if (EventQueue.isDispatchThread()) {
            show.run();
            return;
        }
        try {
            EventQueue.invokeAndWait(show);
        } catch (Exception e) {
            if (e instanceof InterruptedException)
                Thread.currentThread().interrupt();
            System.err.println("Fatal Error: " + text);
        }
    }

    @Override
    public void uncaught(String report) {
        EventQueue.invokeLater(() -> showFatalError(report));
    }

    @Override
    public void ready(String html) {
        EventQueue.invokeLater(() -> new TextDialog("Ready", html, false).showDialog());
    }

    @Override
    public boolean confirm(String title, String msg, String yesLabel, String noLabel) {
        AtomicBoolean accepted = new AtomicBoolean(false);
        Runnable show = () -> {
            JTextArea textArea = new JTextArea(msg, 0, 50);
            textArea.setEditable(false);
            textArea.setLineWrap(true);
            textArea.setWrapStyleWord(true);
            textArea.setOpaque(false);
            textArea.setBorder(null);
            textArea.setFont(UIManager.getFont("Label.font"));
            textArea.setSize(textArea.getPreferredSize().width, Short.MAX_VALUE);
            JOptionPane optionPane = new JOptionPane(textArea, JOptionPane.WARNING_MESSAGE, JOptionPane.YES_NO_OPTION,
                    null, new Object[]{noLabel, yesLabel}, noLabel);
            JDialog dialog = optionPane.createDialog(MainFrame.get(), title);
            try {
                dialog.setAlwaysOnTop(true);
                dialog.setVisible(true);
            } finally {
                dialog.dispose();
            }
            accepted.set(yesLabel.equals(optionPane.getValue()));
        };
        if (EventQueue.isDispatchThread()) {
            show.run();
            return accepted.get();
        }
        try {
            EventQueue.invokeAndWait(show);
        } catch (Exception e) {
            if (e instanceof InterruptedException)
                Thread.currentThread().interrupt();
        }
        return accepted.get();
    }

    private static void showFatalError(String msg) {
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
        JDialog dialog = optionPane.createDialog("JHelioviewer: Fatal Error");
        try {
            dialog.setVisible(true);
        } finally {
            dialog.dispose();
        }

        if ("Quit JHelioviewer".equals(optionPane.getValue()))
            System.exit(1);
    }

    private static void show(String title, Object msg, int type) {
        if (Thread.currentThread().isInterrupted())
            return;

        EventQueue.invokeLater(() -> {
            JTextArea textArea = new JTextArea();
            textArea.setText(Message.format(msg));
            textArea.setEditable(false);
            textArea.setLineWrap(true);
            JScrollPane scrollPane = new JScrollPane(textArea);
            scrollPane.setPreferredSize(new Dimension(600, 400));

            HTMLPane report = new HTMLPane();
            report.setOpaque(false);
            report.addHyperlinkListener(DesktopIntegration.hyperOpenURL);
            String url = "https://github.com/Helioviewer-Project/api/issues/new";
            report.setText("If this is a JPIP connection failure, you can open a bug report for the<br>Helioviewer server at <a href='" + url + "'>" + url + "</a>.");

            JOptionPane optionPane = new JOptionPane();
            optionPane.setMessage(new Object[]{report, scrollPane});
            optionPane.setMessageType(type);
            optionPane.setOptions(new String[]{"Close"});
            JDialog dialog = optionPane.createDialog(MainFrame.get(), title);
            try {
                dialog.setVisible(true);
            } finally {
                dialog.dispose();
            }
        });
    }

}
