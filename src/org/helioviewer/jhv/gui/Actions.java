package org.helioviewer.jhv.gui;

import java.awt.FileDialog;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.FilenameFilter;
import java.net.URI;
import java.util.ArrayList;

import javax.swing.AbstractAction;
import javax.swing.JFrame;
import javax.swing.JOptionPane;
import javax.swing.KeyStroke;

import org.helioviewer.jhv.annotation.Annotations;
import org.helioviewer.jhv.app.CompletionNotifications;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.Load;
import org.helioviewer.jhv.app.state.SDOCutout;
import org.helioviewer.jhv.app.state.State;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.dialog.LoadStateDialog;
import org.helioviewer.jhv.gui.dialog.NewVersionDialog;
import org.helioviewer.jhv.gui.dialog.PunchDialog;
import org.helioviewer.jhv.gui.dialog.SoarDialog;
import org.helioviewer.jhv.gui.dialog.SynopticDialog;
import org.helioviewer.jhv.io.DataSources;
import org.helioviewer.jhv.io.ExtensionFileFilter;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.Timelines;

@SuppressWarnings({"serial", "this-escape"})
public final class Actions {

    public static final AbstractAction PLAY_PAUSE = new PlayPauseAction();
    public static final AbstractAction PREVIOUS_FRAME = new PreviousFrameAction();
    public static final AbstractAction NEXT_FRAME = new NextFrameAction();
    public static final AbstractAction RECORD = new RecordAction();

    public abstract static class AbstractKeyAction extends AbstractAction {
        public AbstractKeyAction(String name, KeyStroke key) {
            super(name);
            putValue(ACCELERATOR_KEY, key);
        }
    }

    public static class ClearAnnotations extends AbstractAction {
        public ClearAnnotations() {
            super("Clear Annotations");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            Annotations.clear();
            DisplayController.display();
        }
    }

    public static class ExitProgram extends AbstractKeyAction {
        public ExitProgram() {
            super("Quit", KeyStroke.getKeyStroke(KeyEvent.VK_Q, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            System.exit(0);
        }
    }

    public static class LoadState extends AbstractAction {
        public LoadState() {
            super("Load State…");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            File state = LoadStateDialog.get();
            if (state != null)
                Load.state(state.toURI());
        }
    }

    public static class NewLayer extends AbstractKeyAction {
        public NewLayer() {
            super("New Image Layer…", KeyStroke.getKeyStroke(KeyEvent.VK_N, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            MainFrame.getLayersPanel().getImageDialog().showNewLayerSelector();
        }
    }

    public static class NewSoarLayer extends AbstractAction {
        public NewSoarLayer() {
            super("New SOAR Layer…");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            SoarDialog.getInstance().showDialog();
        }
    }

    public static class NewSynopticLayer extends AbstractAction {
        public NewSynopticLayer() {
            super("New Synoptic Layer…");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            SynopticDialog.getInstance().showDialog();
        }
    }

    public static class NewPunchLayer extends AbstractAction {
        public NewPunchLayer() {
            super("New PUNCH Layer…");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            PunchDialog.getInstance().showDialog();
        }
    }

    public static File[] chooseFiles(FilenameFilter filter) {
        FileDialog fileDialog = new FileDialog(MainFrame.get(), "Choose a file", FileDialog.LOAD);
        String directory;
        File[] files;
        try {
            // does not work on Windows
            fileDialog.setFilenameFilter(filter);
            fileDialog.setMultipleMode(true);
            fileDialog.setDirectory(Settings.getProperty("path.local"));
            fileDialog.setVisible(true);
            directory = fileDialog.getDirectory();
            files = fileDialog.getFiles();
        } finally {
            fileDialog.dispose();
        }
        if (files.length > 0 && directory != null) {
            Settings.setProperty("path.local", directory); // remember the current directory for future
            return files;
        }
        return new File[0];
    }

    public static class OpenLocalFile extends AbstractKeyAction {
        public OpenLocalFile() {
            super("Open Image Layer…", KeyStroke.getKeyStroke(KeyEvent.VK_O, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            File[] fileNames = chooseFiles(ExtensionFileFilter.Image);
            if (fileNames.length > 0) {
                ArrayList<URI> uris = new ArrayList<>(fileNames.length);
                for (File f : fileNames) {
                    if (f.isFile() && f.canRead()) // cannot select directories anyway
                        uris.add(f.toURI());
                }
                Load.image(uris);
            }
        }
    }

    public static class OpenModel extends AbstractAction {
        public OpenModel() {
            super("Open Model Layer…");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            FileDialog fileDialog = new FileDialog(MainFrame.get(), "Choose a 3D model", FileDialog.LOAD);
            String directory;
            String fileName;
            try {
                fileDialog.setFilenameFilter(ExtensionFileFilter.Model);
                fileDialog.setDirectory(Settings.getProperty("path.local"));
                fileDialog.setVisible(true);
                directory = fileDialog.getDirectory();
                fileName = fileDialog.getFile();
            } finally {
                fileDialog.dispose();
            }
            if (directory == null || fileName == null)
                return;

            Settings.setProperty("path.local", directory);
            File file = new File(directory, fileName);
            if (!file.isFile() || !file.canRead())
                return;

            URI uri = file.toURI();
            Load.model(uri);
        }
    }

    public static class OpenURLinBrowser extends AbstractAction {
        private final String urlToOpen;

        public OpenURLinBrowser(String name, String url) {
            super(name);
            urlToOpen = url;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DesktopIntegration.openURL(urlToOpen);
        }
    }

    public static class Paste extends AbstractKeyAction {
        public Paste() {
            super("Paste", KeyStroke.getKeyStroke(KeyEvent.VK_V, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            TransferAccess.readClipboard();
        }
    }

    public static class ResetCamera extends AbstractAction {
        public ResetCamera() {
            super("Reset Camera");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DisplayController.resetCamera();
        }
    }

    public static class ReloadSources extends AbstractKeyAction {
        public ReloadSources() {
            super("Reload Datasets Listings",
                    KeyStroke.getKeyStroke(KeyEvent.VK_R, DesktopIntegration.menuShortcutMask | InputEvent.SHIFT_DOWN_MASK));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DataSources.loadSources(null);
            Timelines.requestCatalog();
        }
    }

    public static class ResetCameraAxis extends AbstractAction {
        public ResetCameraAxis() {
            super("Reset Camera Axis");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DisplayController.resetViewAxis();
        }
    }

    public static class SeparateMultiviewZoom extends AbstractAction {
        public SeparateMultiviewZoom() {
            super(Display.getSeparateViewportZoom() ? "Link Multiview Zoom" : "Separate Multiview Zoom");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            Display.setSeparateViewportZoom(!Display.getSeparateViewportZoom());
            putValue(NAME, Display.getSeparateViewportZoom() ? "Link Multiview Zoom" : "Separate Multiview Zoom");
            DisplayController.render();
        }
    }

    public static class Rotate90Camera extends AbstractAction {
        private final String axis;

        public Rotate90Camera(String name, String _axis) {
            super(name);
            axis = _axis;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DisplayController.rotateView90(axis);
        }
    }

    private static class PlayPauseAction extends AbstractKeyAction {
        PlayPauseAction() {
            super("Play/Pause Movie", KeyStroke.getKeyStroke(KeyEvent.VK_P, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            Player.toggle();
        }
    }

    private static class PreviousFrameAction extends AbstractKeyAction {
        PreviousFrameAction() {
            super("Step to Previous Frame", KeyStroke.getKeyStroke(KeyEvent.VK_LEFT, DesktopIntegration.menuShortcutMask | InputEvent.ALT_DOWN_MASK));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if (Player.isPlaying())
                Player.pause();
            Player.previousFrame();
        }
    }

    private static class NextFrameAction extends AbstractKeyAction {
        NextFrameAction() {
            super("Step to Next Frame", KeyStroke.getKeyStroke(KeyEvent.VK_RIGHT, DesktopIntegration.menuShortcutMask | InputEvent.ALT_DOWN_MASK));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if (Player.isPlaying())
                Player.pause();
            Player.nextFrame();
        }
    }

    private static class RecordAction extends AbstractKeyAction {
        RecordAction() {
            super("Start/Stop Recording", KeyStroke.getKeyStroke(KeyEvent.VK_R, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            if (ExportMovie.isRecording())
                ExportMovie.shallStop();
            else
                ExportMovie.start(CompletionNotifications::recordingFinished, null);
        }
    }

    public static class SaveState extends AbstractKeyAction {
        public SaveState() {
            super("Save State", KeyStroke.getKeyStroke(KeyEvent.VK_S, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            State.save(Settings.getProperty("path.state"), "state__" + TimeUtils.formatFilename(System.currentTimeMillis()) + ".jhv");
        }
    }

    public static class SaveStateAs extends AbstractKeyAction {
        public SaveStateAs() {
            super("Save State As…", KeyStroke.getKeyStroke(KeyEvent.VK_S, DesktopIntegration.menuShortcutMask | InputEvent.ALT_DOWN_MASK));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            FileDialog fileDialog = new FileDialog(MainFrame.get(), "Save as…", FileDialog.SAVE);
            String directory;
            String file;
            try {
                // does not work on Windows
                fileDialog.setFilenameFilter(ExtensionFileFilter.JHV);
                fileDialog.setMultipleMode(false);
                fileDialog.setDirectory(Settings.getProperty("path.state"));
                fileDialog.setFile("state__" + TimeUtils.formatFilename(System.currentTimeMillis()) + ".jhv");
                fileDialog.setVisible(true);
                directory = fileDialog.getDirectory();
                file = fileDialog.getFile();
            } finally {
                fileDialog.dispose();
            }
            if (directory != null && file != null) {
                if (!file.toLowerCase().endsWith(".jhv")) {
                    file += ".jhv";
                    File target = new File(directory, file);
                    if (target.exists() && JOptionPane.showOptionDialog(MainFrame.get(), "Replace " + target + "?",
                            "Save as…", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null,
                            new String[]{"Replace", "Cancel"}, "Cancel") != 0)
                        return;
                }
                Settings.setProperty("path.state", directory);
                State.save(directory, file);
            }
        }
    }

    public static class SDOCutOut extends AbstractAction {
        public SDOCutOut() {
            super("Request SDO/AIA Cut-out…");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DesktopIntegration.openURL(SDOCutout.url());
        }
    }

    public static class ShowDialog extends AbstractAction {
        private final Runnable showDialog;

        public ShowDialog(String name, Runnable _showDialog) {
            super(name);
            showDialog = _showDialog;
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            showDialog.run();
        }
    }

    public static class CheckForUpdates extends AbstractAction {
        public CheckForUpdates() {
            super("Check for Updates…");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            NewVersionDialog.check();
        }
    }

    public static class WindowMinimize extends AbstractKeyAction {
        public WindowMinimize() {
            super("Minimize", KeyStroke.getKeyStroke(KeyEvent.VK_M, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            int state = MainFrame.get().getExtendedState();
            state ^= JFrame.ICONIFIED;
            MainFrame.get().setExtendedState(state);
        }
    }

    public static class WindowZoom extends AbstractAction {
        public WindowZoom() {
            super("Zoom");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            int state = MainFrame.get().getExtendedState();
            state ^= JFrame.MAXIMIZED_BOTH;
            MainFrame.get().setExtendedState(state);
        }
    }

    public static class ZoomFit extends AbstractKeyAction {
        public ZoomFit() {
            super("Zoom to Fit", KeyStroke.getKeyStroke(KeyEvent.VK_9, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DisplayController.zoomFit();
        }
    }

    public static class ZoomFOVAnnotation extends AbstractAction {
        public ZoomFOVAnnotation() {
            super("Fit FOV Annotation");
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            Annotations.zoom();
            DisplayController.render();
        }
    }

    public static class ZoomIn extends AbstractKeyAction {
        public ZoomIn() {
            super("Zoom In", KeyStroke.getKeyStroke(KeyEvent.VK_EQUALS, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DisplayController.zoomIn();
        }
    }

    public static class ZoomOneToOne extends AbstractKeyAction {
        public ZoomOneToOne() {
            super("Actual Size", KeyStroke.getKeyStroke(KeyEvent.VK_0, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DisplayController.zoomOneToOne();
        }
    }

    public static class ZoomOut extends AbstractKeyAction {
        public ZoomOut() {
            super("Zoom Out", KeyStroke.getKeyStroke(KeyEvent.VK_MINUS, DesktopIntegration.menuShortcutMask));
        }

        @Override
        public void actionPerformed(ActionEvent e) {
            DisplayController.zoomOut();
        }
    }

    private Actions() {}
}
