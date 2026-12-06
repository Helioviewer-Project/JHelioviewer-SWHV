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
        helpMenu.add(new Actions.ShowDialog("Interaction Guide…", new TextDialog("Interaction Guide", interactionHelp(), true)::showDialog));
        helpMenu.add(new Actions.ShowDialog("Timeline Interaction…", new TextDialog("Timeline Interaction", timelineHelp(), true)::showDialog));

        Actions.ShowDialog aboutAction = new Actions.ShowDialog("About JHelioviewer…", new AboutDialog()::showDialog);
        if (Platform.isMacOS()) {
            DesktopIntegration.setAboutHandler(e -> aboutAction.actionPerformed(null));
        }

        helpMenu.add(new Actions.OpenURLinBrowser("Open User Manual", AppInfo.documentationURL));
        helpMenu.add(new Actions.OpenURLinBrowser("Open Website", "https://www.jhelioviewer.org"));
        helpMenu.add(new Actions.OpenURLinBrowser("Open Change Log", "https://github.com/Helioviewer-Project/JHelioviewer-SWHV/blob/master/changelog.md"));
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

    private static String interactionHelp() {
        String shortcut = "⌘ / Ctrl";
        return """
                <b>Image canvas</b>
                Click the canvas to give it keyboard focus.
                Drag to pan or rotate in the selected mode.
                Scroll to zoom. Enable <b>Separate Multiview Zoom</b> in the <b>View</b> menu to zoom the view under the pointer.
                <b>Double-click</b> — reset the view. <b>Right-click</b> — copy the displayed time and cursor coordinates.
                <b>Shift + drag</b> (or <b>Shift + click</b> for Cross) — draw an annotation with the selected annotation tool.
                <b>Shift + N / P</b> — select the next / previous annotation.
                <b>Shift + Delete / Backspace</b> — delete the selected annotation.
                <b>Hold X, Y, or Z</b> — choose the axis in Rotate Axis mode. Release to restore the default (normally Y).

                <b>Movie playback and recording</b>
                <b>%1$s + P</b> plays or pauses the movie. <b>%1$s + R</b> starts or stops recording.
                With the movie slider focused: <b>Space</b> — play/pause; <b>Left / Right</b> — previous / next frame.
                <b>Scroll over the movie slider</b> — step through frames.
                On the slider: <b>⌥ / Alt + drag</b> — trim the nearest range boundary; <b>%1$s + drag</b> — move the playback range.

                <b>Sidebar, layers, and Inspector</b>
                Toggle the <b>Sidebar</b> and <b>Inspector</b> panes from the toolbar or the <b>View</b> menu.
                In the layer list: <b>%1$s + C</b> — copy the selected layer's time.
                <b>Hover an image row and click the clock below its visibility checkbox</b> — set it as the master layer.
                <b>Double-click an image layer's name or time</b> — change its dataset. Drag image layer rows to reorder them.
                Use the <b>Inspector</b> header to toggle visibility or open image metadata.
                When a section has multiple layers, click the Inspector title to switch layers.

                <b>Adjustment controls</b>
                <b>Scroll over a slider, angle knob, or numeric spinner</b> — adjust its value.
                <b>Double-click an adjustment slider or angle knob</b> — reset it. Drag between a range slider's handles to move both together.

                <b>Timelines</b>
                In the <b>View</b> menu, choose <b>Show Timelines</b> or <b>Hide Timelines</b>.
                See <b>Help → Timeline Interaction</b> for graph, axis, TimeHeight, and overview controls.

                <b>Dataset selection</b>
                <b>%1$s + click</b> — add or remove individual selections.
                <b>Shift + click</b> — select a range. Change Dataset accepts only one dataset.

                <b>Type to search</b>
                Focus a dataset tree or list, the colormap drop-down, or the FITS metadata table, then type.
                Search ignores case and matches the beginning of a name. Use <b>*text</b> to find text anywhere; <b>?</b> matches one character.
                Image and timeline dataset trees also search collapsed branches.

                <b>While the search popup is open</b>
                <b>Up / Down</b> — previous / next match. <b>Home / End</b> — first / last match.
                <b>Backspace</b> — edit the search. <b>Esc</b> — close the search popup.
                Where multiple selection is allowed:
                <b>%1$s + Up / Down</b> — add the previous / next match to the selection.
                <b>%1$s + A</b> — select all matches for the current search.
                """.formatted(shortcut);
    }

    private static String timelineHelp() {
        return """
                <b>Plot and movie time</b>
                <b>Click an empty part of the plot</b> — seek the movie to that time.
                <b>Drag the vertical movie-time marker</b> — scrub through movie frames.
                <b>Drag elsewhere</b> — pan time horizontally and value scales vertically.
                Click an interactive event or feature to activate it instead of seeking the movie.

                <b>TimeHeight speed tracks</b>
                With <b>Image Slice</b> enabled in <b>TimeHeight</b> mode:
                <b>Hold Shift and click successive points</b> — draw a speed track (segments show plane-of-sky speed); release <b>Shift</b> to finish.
                <b>⌥ / Alt + click a point</b> — delete it (or click <b>Clear points</b> in the Inspector to remove all tracks).

                <b>Wheel or trackpad scrolling over the plot</b>
                <b>Scroll</b> — zoom time around the pointer.
                <b>Shift + scroll</b> — pan time.
                <b>⌥ / Alt + scroll</b> — zoom values only.
                <b>Ctrl + scroll</b> — zoom time and values together.
                Over the time-axis labels, scrolling zooms time even with modifiers held.
                Over a value-axis label area, scrolling zooms that value axis without a modifier.

                <b>Which value scales are affected?</b>
                In overlaid mode, vertical dragging or value zooming over the plot affects all value axes. Start over a value-axis label area to target that axis.
                In stacked mode, value adjustments affect only the plot under the pointer (or where the drag started). Time is shared by all plots.
                <b>Double-click</b> in an overlaid plot to fit value scales to the visible data; double-click a value-axis label area to restore its default scale.
                In stacked mode, double-click a plot or its value axis to restore that plot's default scale.

                <b>Overview strip and plot size</b>
                The highlighted interval below the plot is the time range shown.
                <b>Drag the highlighted interval</b> — move the range without changing its duration.
                <b>Left-click</b> — center the range on the clicked time.
                <b>Right-click left / right of the range center</b> — shift the range to later / earlier times.
                Use the buttons beside the overview strip to <b>Hide / Show plot</b> or <b>Maximize / Restore plot</b>.
                Drag the divider above the plot to resize it when the plot is restored.

                <b>Timeline controls and layers</b>
                In the <b>View</b> menu, choose <b>Show Timelines</b> or <b>Hide Timelines</b>.
                Use <b>Zoom</b> to choose a preset duration, <b>Movie interval</b>, or <b>Maximum interval</b>.
                <b>Movie interval</b> follows the movie's time range while <b>Lock movie</b> is off.
                Pan or zoom the time axis to switch to a custom range.
                <b>Lock movie</b> — synchronize the image movie's time range with timeline range changes.
                <b>Stack</b> — give each layer its own plot and value scale; scroll the panel when plots do not fit.
                Select a layer to show its options in the <b>Inspector</b>. Use the Inspector title to switch between timeline layers.
                Use a row's visibility checkbox to show or hide the layer. Click its remove icon when available.
                For datasets with level colors, click the color swatch to switch between multicolor and single-color rendering.
                """;
    }

}
