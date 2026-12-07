package org.helioviewer.jhv.gui;

import java.io.File;
import java.util.function.Consumer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.gui.dialog.TextDialog;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.thread.UiThread;

public final class CompletionNotifications {

    private static volatile Consumer<String> presenter = text -> new TextDialog("Ready", text, false).showDialog();

    // The native frontend shows notifications in its own windows.
    public static void setPresenter(Consumer<String> _presenter) {
        presenter = _presenter;
    }

    public static void recordingFinished(boolean success, String message, @Nullable String output) {
        if (success)
            UiThread.post(() -> showRecordingFinished(output));
    }

    public static void fileReady(String path) {
        UiThread.post(() -> show("File " + urify(path) + " is ready."));
    }

    private static String urify(String uri) {
        String openURI = new File(uri).toURI().toString();
        return "<a href=\"" + openURI + "\">" + uri + "</a>";
    }

    private static void show(String text) {
        presenter.accept(text);
    }

    private static void showRecordingFinished(@Nullable String output) {
        String ready = " is ready in " + urify(Directories.EXPORTS.getPath()) + '.';
        String recording = output == null || output.contains("%") ? "Recording" : "Recording " + urify(output);
        show(recording + ready);
    }

    private CompletionNotifications() {}
}
