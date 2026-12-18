package org.helioviewer.jhv.layers.swek;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.event.SWEKGroup;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.timelines.draw.DrawController;

// UI thread only
public final class SWEKIconImages {

    // Timeline marker and label sizes
    public static final int MARKER = 8;
    public static final int MARKER_HIGHLIGHTED = 12;
    public static final int TEXT = 16;

    // Top-to-bottom, premultiplied RGBA
    public record Pixels(int width, int height, byte[] rgba) {}

    private static Map<String, Pixels> icons = Map.of();

    public static void load(List<SWEKGroup> groups) {
        Task.submitBackground(() -> decode(groups), loaded -> {
            icons = loaded;
            DrawController.dataChanged();
            DisplayController.display();
        }, error -> Log.warn("Cannot load event icons", error));
    }

    private static Map<String, Pixels> decode(List<SWEKGroup> groups) throws IOException {
        Map<String, Pixels> result = new HashMap<>();
        for (SWEKGroup group : groups) {
            String name = group.getIconKey();
            if (!result.containsKey(name))
                result.put(name, SWEKIconBank.decode(name)[0]);
        }
        return result;
    }

    @Nullable
    public static Pixels full(String iconName) {
        return icons.get(iconName);
    }

    private SWEKIconImages() {}
}
