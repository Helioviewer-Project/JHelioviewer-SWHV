package org.helioviewer.jhv;

import java.awt.EventQueue;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;

import javax.swing.JFrame;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Message;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.CommandLine;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.gui.LinuxUiScale;
import org.helioviewer.jhv.gui.MainFrame;
import org.helioviewer.jhv.gui.MessageHandler;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.UITimer;
import org.helioviewer.jhv.io.DataSources;
import org.helioviewer.jhv.io.ProxySettings;
import org.helioviewer.jhv.io.samp.SampClient;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.opengl.AnglePbuffer;
import org.helioviewer.jhv.thread.QueueUiThread;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.Timelines;

public class JHelioviewer {

    static void main(String[] args) throws Exception {
        System.setProperty("apple.awt.application.appearance", "NSAppearanceNameDarkAqua");
        System.setProperty("apple.awt.application.name", "JHelioviewer");
        System.setProperty("apple.laf.useScreenMenuBar", "true");
        System.setProperty("sun.awt.noerasebackground", "true");
        //System.setProperty("org.lwjgl.util.NoChecks", "true");
        boolean headless = isHeadless();
        if (!headless) {
            UiThread.install(new AwtUiThread());
            Message.setHandler(new MessageHandler());
        }
        AppInit.prologue(args);

        Settings.load();
        DataSources.initSources();
        // System.setProperty("jsamp.nosystray", "true");

        // Prints the usage message
        if (args.length == 1 && (args[0].equals("-h") || args[0].equals("--help"))) {
            System.out.println(CommandLine.getUsageMessage());
            return;
        }
        // Save command line arguments
        CommandLine.setArguments(args);

        ProxySettings.init();
        try {
            AppInit.loadSpice();
        } catch (Exception e) {
            Log.error("Failed to setup SPICE", e);
            Message.fatalErr("Failed to setup SPICE:\n" + e.getMessage());
            return;
        }

        if (headless)
            startHeadless();
        else
            startGUI();
    }

    private static void startGUI() {
        EventQueue.invokeLater(() -> {
            if (Platform.isLinux())
                LinuxUiScale.applyGdkFallback();
            Log.info("Start main window");
            UIGlobals.setLaf();
            Timelines.init();
            Timelines.restoreVisibility();
            JFrame frame = MainFrame.prepare();

            frame.pack();
            frame.setLocationRelativeTo(null);
            frame.setVisible(true);
            UITimer.start();

            startInitialization();
        });
    }

    // The main thread becomes the UI thread; no AWT toolkit is involved.
    private static void startHeadless() {
        QueueUiThread uiThread = new QueueUiThread();
        UiThread.install(uiThread);
        uiThread.post(() -> {
            Log.info("Start headless mode");
            AnglePbuffer renderer = new AnglePbuffer();
            DisplayController.setRenderRequestHandler(renderer::requestRender);
            DisplayController.display();

            Timelines.init();

            startInitialization();
        });
        uiThread.run();
    }

    private static void startInitialization() {
        Task.submitBackground("init", () -> {
            SampClient.init();
            // At the moment this runs, the EventQueue is blocked (by enforcing to run System.exit on it which is blocking)
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                try {
                    ExportMovie.shutdown();
                } catch (Exception e) {
                    Log.warn("Movie was not shut down properly");
                }
            }, "JHV-FinishMovie"));
            AppInit.initDomain();
            return null;
        }, JHelioviewer::onSuccessInit, "An error occurred during initialization");
    }

    private static void onSuccessInit(Void ignoredResult) {
        DataSources.loadSources(CommandLine::loadRequest);
        CommandLine.load();
    }

    private static boolean isHeadless() {
        if (GraphicsEnvironment.isHeadless()) {
            return true;
        }
        GraphicsDevice[] screens = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        return screens == null || screens.length == 0;
    }

}
