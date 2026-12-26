package org.helioviewer.jhv.app;

import java.io.File;

import javax.annotation.Nullable;

import org.helioviewer.jhv.io.Directories;

public final class CompletionNotifications {

    public static void recordingFinished(boolean success, String message, @Nullable String output) {
        if (success)
            showRecordingFinished(output);
        else
            Message.err("Recording failed", message);
    }

    public static void fileReady(String path) {
        Message.ready("File " + urify(path) + " is ready.");
    }

    private static String urify(String uri) {
        String openURI = new File(uri).toURI().toString();
        return "<a href=\"" + openURI + "\">" + uri + "</a>";
    }

    private static void showRecordingFinished(@Nullable String output) {
        String ready = " is ready in " + urify(Directories.EXPORTS.getPath()) + '.';
        String recording = output == null || output.contains("%") ? "Recording" : "Recording " + urify(output);
        Message.ready(recording + ready);
    }

    private CompletionNotifications() {}
}
