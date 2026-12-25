package org.helioviewer.jhv.gui.dialog;

import java.awt.FileDialog;
import java.io.File;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.gui.MainFrame;
import org.helioviewer.jhv.io.ExtensionFileFilter;

public class LoadStateDialog {

    @Nullable
    public static File get() {
        FileDialog fileDialog = new FileDialog(MainFrame.get(), "Choose a file", FileDialog.LOAD);
        File[] fileNames;
        try {
            // does not work on Windows
            fileDialog.setFilenameFilter(ExtensionFileFilter.JHV);
            fileDialog.setDirectory(Settings.getProperty("path.state"));
            fileDialog.setVisible(true);
            fileNames = fileDialog.getFiles();
        } finally {
            fileDialog.dispose();
        }
        return fileNames.length > 0 && fileNames[0].isFile() ? fileNames[0] : null;
    }

}
