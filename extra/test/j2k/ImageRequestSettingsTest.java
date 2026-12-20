package org.helioviewer.jhv.io;

import java.awt.EventQueue;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JComboBox;
import javax.swing.JSpinner;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.selector.SamplingPanel;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.TimeListener;
import org.helioviewer.jhv.time.TimeUtils;

// The request settings' normalization, notifications and sampling rules.
public final class ImageRequestSettingsTest {

    public static void main(String[] arguments) throws Exception {
        UiThread.install(new AwtUiThread());
        long start = 1_800_000_000_000L, end = start + 60 * TimeUtils.MINUTE_IN_MILLIS;
        ImageRequestSettings settings = new ImageRequestSettings(start, end);
        List<String> events = new ArrayList<>();
        settings.addListener(new ImageRequestSettings.Listener() {
            @Override public void intervalChanged(long s, long e) { events.add("interval " + s + " " + e); }
            @Override public void samplingChanged(ImageRequestSettings.Sampling sampling) { events.add("sampling " + sampling); }
        });

        settings.setInterval(start + 500, end + 999);
        if (settings.start() != start || settings.end() != end || !events.isEmpty())
            throw new AssertionError("Sub-second changes were not floored away without notice: " + events);
        settings.setInterval(start + 1500, end + 1999);
        if (settings.start() != start + 1000 || settings.end() != end + 1000 || !events.equals(List.of("interval " + (start + 1000) + " " + (end + 1000))))
            throw new AssertionError("Whole-second change not applied with one notification: " + events);
        events.clear();
        settings.setInterval(end + 1000, start);
        if (settings.start() != end + 1000 || settings.end() != end + 1000 || events.size() != 1)
            throw new AssertionError("End before start not clamped to the start: " + settings.end() + " " + events);
        events.clear();
        long outside = TimeUtils.MINIMAL_TIME.milli - TimeUtils.DAY_IN_MILLIS;
        settings.setInterval(outside, end + 2000);
        if (settings.start() != end + 1000 || settings.end() != end + 2000 || events.size() != 1)
            throw new AssertionError("A start outside the range was not kept while the end moved: " + events);
        events.clear();
        settings.setInterval(settings.start(), settings.end());
        if (!events.isEmpty())
            throw new AssertionError("Unchanged interval notified");
        System.out.println("PASS: interval floored to seconds, kept outside the range, end clamped to start, one notification per change");

        settings.setInterval(start, end);
        events.clear();
        if (!(settings.sampling() instanceof ImageRequestSettings.TimeStep step) || step.seconds() != APIRequest.CADENCE_DEFAULT
                || settings.cadence() != APIRequest.CADENCE_DEFAULT || settings.singleFrame() || settings.requestEnd() != end)
            throw new AssertionError("Default sampling is not the default time step");
        settings.setSampling(new ImageRequestSettings.TimeStep(APIRequest.CADENCE_DEFAULT));
        if (!events.isEmpty())
            throw new AssertionError("Unchanged sampling notified");
        settings.setSampling(new ImageRequestSettings.All());
        if (settings.cadence() != APIRequest.CADENCE_ALL || events.size() != 1)
            throw new AssertionError("Every-frame sampling: " + settings.cadence() + " " + events);
        settings.setSampling(new ImageRequestSettings.FrameCount(4));
        if (settings.cadence() != 900 || settings.singleFrame() || settings.requestEnd() != end)
            throw new AssertionError("Four frames over an hour: " + settings.cadence());
        settings.setSampling(new ImageRequestSettings.FrameCount(7));
        if (settings.cadence() != 514) // 3600 / 7 = 514.3
            throw new AssertionError("Seven frames over an hour did not round: " + settings.cadence());
        settings.setSampling(new ImageRequestSettings.FrameCount(1000));
        settings.setInterval(start, start + 1000);
        if (settings.cadence() != 1)
            throw new AssertionError("Cadence below one second: " + settings.cadence());
        settings.setInterval(start, end);
        settings.setSampling(new ImageRequestSettings.FrameCount(1));
        if (!settings.singleFrame() || settings.requestEnd() != start)
            throw new AssertionError("One frame is not a single image at the start");
        APIRequest single = settings.request("ROB", 10);
        if (single.startTime() != start || single.endTime() != start || single.cadence() != 3600)
            throw new AssertionError("Single-image request: " + single);
        settings.setSampling(new ImageRequestSettings.TimeStep(60));
        APIRequest movie = settings.request("ROB", 10);
        if (movie.startTime() != start || movie.endTime() != end || movie.cadence() != 60 || movie.sourceId() != 10)
            throw new AssertionError("Movie request: " + movie);
        try {
            settings.setSampling(new ImageRequestSettings.TimeStep(0));
            throw new AssertionError("Zero time step accepted");
        } catch (IllegalArgumentException expected) {
        }
        System.out.println("PASS: time step, every frame and frame count cadences, single image at the start, requests");

        long now = end + TimeUtils.DAY_IN_MILLIS;
        if (!movie.endingAt(now).equals(new APIRequest("ROB", 10, now - (end - start), now, 60))
                || !single.endingAt(now).equals(new APIRequest("ROB", 10, now, now, 3600)))
            throw new AssertionError("Latest interval changed duration, sampling or source");
        APIRequest expanded = new APIRequest("ROB", 10, start, start + TimeUtils.MINUTE_IN_MILLIS, APIRequest.CADENCE_ALL);
        APIRequest latest = expanded.endingAt(now);
        if (latest.startTime() != now - (expanded.endTime() - expanded.startTime()) || latest.endTime() != now
                || latest.cadence() != APIRequest.CADENCE_ALL || !latest.endingAt(now).equals(latest))
            throw new AssertionError("Latest interval expanded the normalized span again: " + latest);
        System.out.println("PASS: latest intervals preserve movie duration, single images and sampling");
        EventQueue.invokeAndWait(() -> {
            ImageRequestSettings shared = ImageRequestSettings.instance();
            ImageRequestSettings.Sampling original = shared.sampling();
            try {
                shared.setSampling(new ImageRequestSettings.TimeStep(1800));
                SamplingPanel panel = new SamplingPanel();
                JSpinner cadence = (JSpinner) panel.getComponent(0);
                JSpinner.DefaultEditor editor = (JSpinner.DefaultEditor) cadence.getEditor();
                editor.getTextField().setText("31");
                if (shared.cadence() != 1860)
                    throw new AssertionError("Typed cadence was not applied without Enter or a focus change");
                editor.getTextField().setText("10001");
                if (shared.cadence() != 1860)
                    throw new AssertionError("Out-of-range cadence changed the request");
                JComboBox<?> unit = (JComboBox<?>) panel.getComponent(1);
                editor.getTextField().setText("5000");
                select(unit, "frames");
                if (!shared.sampling().equals(new ImageRequestSettings.FrameCount(1000)))
                    throw new AssertionError("Switching to frames did not clamp the value to the frame count limit: " + shared.sampling());
                editor.getTextField().setText("123");
                if (!shared.sampling().equals(new ImageRequestSettings.FrameCount(123)))
                    throw new AssertionError("Typed frame count was not applied without Enter or a focus change");
                editor.getTextField().setText("1001");
                if (!shared.sampling().equals(new ImageRequestSettings.FrameCount(123)))
                    throw new AssertionError("Out-of-range frame count changed the request");
                select(unit, "all");
                if (!(shared.sampling() instanceof ImageRequestSettings.All) || cadence.isEnabled())
                    throw new AssertionError("All did not request every frame with the value disabled");
                shared.setSampling(new ImageRequestSettings.TimeStep(7200));
                if (!unit.getSelectedItem().toString().equals("hours") || !cadence.getValue().equals(2) || !cadence.isEnabled())
                    throw new AssertionError("A settings change did not show as 2 hours");
            } finally {
                shared.setSampling(original);
            }
        });
        System.out.println("PASS: typed sampling edits reach the request immediately, invalid edits keep the last valid value");

        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice(); // the placeholder frames carry an Earth viewpoint
        EventQueue.invokeAndWait(() -> {
            ImageRequestSettings shared = ImageRequestSettings.instance();
            long originalStart = shared.start(), originalEnd = shared.end();
            ImageRequestSettings.Sampling original = shared.sampling();
            int[] rangeEvents = {0};
            TimeListener.Range counter = (s, e) -> rangeEvents[0]++;
            Player.resetToMaster(); // as MainFrame does at startup
            try {
                long twoDays = 2 * TimeUtils.DAY_IN_MILLIS;
                shared.setInterval(start, start + twoDays);
                shared.setSampling(new ImageRequestSettings.TimeStep(APIRequest.CADENCE_DEFAULT));
                checkPlaceholder(97, start, start + twoDays, "default half-hour step over two days");
                shared.setSampling(new ImageRequestSettings.All());
                checkPlaceholder(97, start, start + twoDays, "all at the default cadence");
                shared.setSampling(new ImageRequestSettings.TimeStep(60));
                checkPlaceholder(2881, start, start + twoDays, "one-minute step");
                shared.setSampling(new ImageRequestSettings.FrameCount(100));
                checkPlaceholder(100, start, start + twoDays, "frame count");
                shared.setSampling(new ImageRequestSettings.FrameCount(1));
                checkPlaceholder(1, start, start, "single frame at the start");
                shared.setSampling(new ImageRequestSettings.TimeStep(1));
                checkPlaceholder(9601, start, start + twoDays, "one-second step widened to 18 s under the ceiling");
                shared.setInterval(start, start + 9999 * 1000L);
                checkPlaceholder(APIRequest.MAX_FRAMES, start, start + 9999 * 1000L, "one-second step at the ceiling");

                Frames frames = Layers.getActiveImageLayer().frames();
                shared.setSampling(new ImageRequestSettings.TimeStep(1));
                shared.setInterval(start, start + 9999 * 1000L);
                if (Layers.getActiveImageLayer().frames() != frames)
                    throw new AssertionError("Unchanged settings rebuilt the placeholder");

                Player.addTimeRangeListener(counter);
                rangeEvents[0] = 0;
                shared.setSampling(new ImageRequestSettings.TimeStep(2));
                shared.setSampling(new ImageRequestSettings.TimeStep(3));
                if (rangeEvents[0] != 0)
                    throw new AssertionError("A sampling change with the same range notified range listeners " + rangeEvents[0] + " times");
                shared.setInterval(start, start + twoDays);
                if (rangeEvents[0] != 1)
                    throw new AssertionError("An interval change notified range listeners " + rangeEvents[0] + " times");
            } finally {
                Player.removeTimeRangeListener(counter);
                shared.setSampling(original);
                shared.setInterval(originalStart, originalEnd);
            }
        });
        System.out.println("PASS: the placeholder movie follows interval and sampling under the frame ceiling, range listeners only on a range change");
    }

    private static void checkPlaceholder(int size, long first, long last, String what) {
        Frames frames = Layers.getActiveImageLayer().frames();
        if (frames.size() != size || frames.firstTime().milli != first || frames.lastTime().milli != last
                || Player.getStartTime() != first || Player.getEndTime() != last)
            throw new AssertionError("Placeholder for " + what + ": " + frames.size() + " frames " + frames.firstTime() + " " + frames.lastTime());
    }

    private static void select(JComboBox<?> combo, String label) {
        for (int index = 0; index < combo.getItemCount(); index++)
            if (combo.getItemAt(index).toString().equals(label))
                combo.setSelectedIndex(index);
    }

    private ImageRequestSettingsTest() {}
}
