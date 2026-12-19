package org.helioviewer.jhv.gui.component;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;

import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.KeyStroke;

import org.helioviewer.jhv.app.AppInfo;
import org.helioviewer.jhv.app.Commands;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.Actions;
import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.MainFrame;
import org.helioviewer.jhv.gui.dialog.AboutDialog;
import org.helioviewer.jhv.gui.dialog.LogDialog;
import org.helioviewer.jhv.gui.dialog.SettingsDialog;
import org.helioviewer.jhv.gui.dialog.TextDialog;
import org.helioviewer.jhv.io.samp.SampClient;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.gui.TimelineActions;

// Menu bar of the main window
@SuppressWarnings("serial")
public final class MenuBar extends JMenuBar {

    public MenuBar(ToolBar toolBar, StatusPanel statusPanel) {
        JMenu fileMenu = new JMenu("File");
        fileMenu.setMnemonic(KeyEvent.VK_F);
        fileMenu.add(new Actions.NewLayer());
        fileMenu.add(new Actions.NewSoarLayer());
        fileMenu.add(new Actions.NewSynopticLayer());
        fileMenu.add(new Actions.NewPunchLayer());
        fileMenu.add(new Actions.OpenLocalFile());
        JMenuItem newTimeline = fileMenu.add(new TimelineActions.NewLayer());
        JMenuItem openTimeline = fileMenu.add(new TimelineActions.OpenLocalFile());
        newTimeline.setEnabled(Timelines.isShown());
        openTimeline.setEnabled(Timelines.isShown());
        fileMenu.add(new Actions.OpenModel());
        fileMenu.addSeparator();
        fileMenu.add(new Actions.LoadState());
        fileMenu.add(new Actions.SaveState());
        fileMenu.add(new Actions.SaveStateAs());
        fileMenu.addSeparator();
        fileMenu.add(new Actions.ReloadSources());

        Actions.ExitProgram exitAction = new Actions.ExitProgram();
        if (Platform.isMacOS()) {
            DesktopIntegration.setQuitHandler((e, response) -> exitAction.actionPerformed(null));
        } else {
            fileMenu.addSeparator();
            fileMenu.add(exitAction);
        }
        add(fileMenu);

        JMenu editMenu = new JMenu("Edit");
        editMenu.setMnemonic(KeyEvent.VK_E);
        editMenu.add(new Actions.Paste());
        editMenu.addSeparator();
        editMenu.add(new Actions.ClearAnnotations());
        add(editMenu);

        JMenu viewMenu = new JMenu("View");
        viewMenu.setMnemonic(KeyEvent.VK_V);
        viewMenu.add(new Actions.ZoomOneToOne());
        viewMenu.add(new Actions.ZoomFit());
        viewMenu.add(new Actions.ZoomIn());
        viewMenu.add(new Actions.ZoomOut());
        viewMenu.add(new Actions.ResetCameraAxis());
        viewMenu.add(new Actions.ResetCamera());
        viewMenu.addSeparator();

        viewMenu.add(new Actions.SeparateMultiviewZoom());

        JMenuItem white = new JMenuItem(Display.whiteBackground ? "Use Black Background" : "Use White Background");
        white.addActionListener(e -> {
            Display.whiteBackground = !Display.whiteBackground;
            white.setText(Display.whiteBackground ? "Use Black Background" : "Use White Background");
            DisplayController.display();
        });
        viewMenu.add(white);

        viewMenu.addSeparator();

        JMenuItem showSidebar = new JMenuItem(toolBar.isSidebarVisible() ? "Hide Sidebar" : "Show Sidebar");
        if (Platform.isMacOS())
            showSidebar.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, DesktopIntegration.menuShortcutMask | InputEvent.CTRL_DOWN_MASK));
        showSidebar.addActionListener(e -> toolBar.setSidebarVisible(!toolBar.isSidebarVisible()));
        toolBar.addPropertyChangeListener("sidebarVisible", e -> showSidebar.setText(toolBar.isSidebarVisible() ? "Hide Sidebar" : "Show Sidebar"));
        viewMenu.add(showSidebar);

        JMenuItem showInspector = new JMenuItem(toolBar.isInspectorVisible() ? "Hide Inspector" : "Show Inspector");
        if (Platform.isMacOS())
            showInspector.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_I, DesktopIntegration.menuShortcutMask | InputEvent.CTRL_DOWN_MASK));
        showInspector.addActionListener(e -> toolBar.setInspectorVisible(!toolBar.isInspectorVisible()));
        toolBar.addPropertyChangeListener("inspectorVisible", e -> showInspector.setText(toolBar.isInspectorVisible() ? "Hide Inspector" : "Show Inspector"));
        viewMenu.add(showInspector);

        JMenuItem showTimelines = new JMenuItem(Timelines.isShown() ? "Hide Timelines" : "Show Timelines");
        showTimelines.addActionListener(e -> {
            MainFrame.toggleTimelines();
            showTimelines.setText(Timelines.isShown() ? "Hide Timelines" : "Show Timelines");
            newTimeline.setEnabled(Timelines.isShown());
            openTimeline.setEnabled(Timelines.isShown());
        });
        viewMenu.add(showTimelines);

        JMenuItem showToolbar = new JMenuItem(toolBar.isVisible() ? "Hide Toolbar" : "Show Toolbar");
        showToolbar.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_T, DesktopIntegration.menuShortcutMask | InputEvent.ALT_DOWN_MASK));
        showToolbar.addActionListener(e -> {
            toolBar.setToolbarVisible(!toolBar.isVisible());
            showToolbar.setText(toolBar.isVisible() ? "Hide Toolbar" : "Show Toolbar");
        });
        viewMenu.add(showToolbar);

        JMenuItem showToolbarText = new JMenuItem(toolBar.isTextVisible() ? "Hide Toolbar Text" : "Show Toolbar Text");
        showToolbarText.addActionListener(e -> {
            toolBar.setTextVisible(!toolBar.isTextVisible());
            showToolbarText.setText(toolBar.isTextVisible() ? "Hide Toolbar Text" : "Show Toolbar Text");
        });
        viewMenu.add(showToolbarText);

        JMenuItem showStatusBar = new JMenuItem(statusPanel.isVisible() ? "Hide Status Bar" : "Show Status Bar");
        showStatusBar.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_SLASH, DesktopIntegration.menuShortcutMask));
        showStatusBar.addActionListener(e -> {
            statusPanel.setStatusBarVisible(!statusPanel.isVisible());
            showStatusBar.setText(statusPanel.isVisible() ? "Hide Status Bar" : "Show Status Bar");
        });
        viewMenu.add(showStatusBar);

        add(viewMenu);

        JMenu movieMenu = new JMenu("Movie");
        movieMenu.setMnemonic(KeyEvent.VK_M);
        movieMenu.add(Actions.PLAY_PAUSE);
        movieMenu.add(Actions.PREVIOUS_FRAME);
        movieMenu.add(Actions.NEXT_FRAME);
        movieMenu.add(Actions.RECORD);
        add(movieMenu);

        JMenu dataMenu = new JMenu("Data");
        dataMenu.setMnemonic(KeyEvent.VK_D);
        JMenuItem refresh = new JMenuItem();
        ViewState.ModeListener refreshLabel = () -> refresh.setText(
                ViewState.isRefresh() ? "Disable Automatic Refresh" : "Enable Automatic Refresh");
        refreshLabel.modeStateChanged();
        ViewState.addModeListener(refreshLabel);
        refresh.addActionListener(e -> Commands.setRefresh(!ViewState.isRefresh()));
        dataMenu.add(refresh);
        dataMenu.addSeparator();
        dataMenu.add(new Actions.SDOCutOut());
        if (Boolean.parseBoolean(Settings.getProperty("startup.sampHub"))) {
            JMenuItem samp = new JMenuItem("Send Data Request via SAMP");
            samp.addActionListener(e -> SampClient.notifyRequestData());
            dataMenu.add(samp);
        }
        add(dataMenu);

        Actions.ShowDialog settingsAction = new Actions.ShowDialog("Settings…", new SettingsDialog()::showDialog);
        if (Platform.isMacOS()) {
            DesktopIntegration.setPreferencesHandler(e -> settingsAction.actionPerformed(null));
            JMenu windowMenu = new JMenu("Window");
            windowMenu.setMnemonic(KeyEvent.VK_W);
            windowMenu.add(new Actions.WindowMinimize());
            windowMenu.add(new Actions.WindowZoom());
            add(windowMenu);
        } else {
            JMenu toolsMenu = new JMenu("Tools");
            toolsMenu.setMnemonic(KeyEvent.VK_T);
            toolsMenu.add(settingsAction);
            add(toolsMenu);
        }

        JMenu helpMenu = new JMenu("Help");
        helpMenu.setMnemonic(KeyEvent.VK_H);
        helpMenu.add(new Actions.ShowDialog("Interaction Guide…", new TextDialog("Interaction Guide", AppInfo.interactionHelp(), true)::showDialog));
        helpMenu.add(new Actions.ShowDialog("Timeline Interaction…", new TextDialog("Timeline Interaction", AppInfo.timelineHelp(), true)::showDialog));

        Actions.ShowDialog aboutAction = new Actions.ShowDialog("About JHelioviewer…", new AboutDialog()::showDialog);
        if (Platform.isMacOS()) {
            DesktopIntegration.setAboutHandler(e -> aboutAction.actionPerformed(null));
        }

        helpMenu.add(new Actions.OpenURLinBrowser("Open User Manual", AppInfo.documentationURL));
        helpMenu.add(new Actions.OpenURLinBrowser("Open Website", AppInfo.websiteURL));
        helpMenu.add(new Actions.OpenURLinBrowser("Open Change Log", AppInfo.changeLogURL));
        helpMenu.add(new Actions.CheckForUpdates());
        helpMenu.addSeparator();
        helpMenu.add(new Actions.ShowDialog("Show Log…", LogDialog::open));
        helpMenu.add(new Actions.OpenURLinBrowser("Report Bug/Request Feature", AppInfo.bugURL));
        if (!Platform.isMacOS()) {
            helpMenu.addSeparator();
            helpMenu.add(aboutAction);
        }

        add(helpMenu);
    }

}
