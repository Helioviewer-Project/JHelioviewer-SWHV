package org.helioviewer.jhv.io.samp;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Completion;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.app.state.State;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.display.Camera;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.MapMode;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.ModelLayer;
import org.helioviewer.jhv.movie.ExportFormat;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.thread.UiThread;

import org.astrogrid.samp.Message;
import org.json.JSONArray;
import org.json.JSONObject;

import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.SimpleFileServer;

public final class CommandStateTest {

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        System.setProperty("java.io.tmpdir", System.getProperty("user.home"));
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        List<String> warnings = new ArrayList<>();
        Handler handler = new Handler() {
            @Override
            public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.WARNING.intValue())
                    warnings.add(record.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        Logger.getLogger("").addHandler(handler);
        try {
            UiThread.postAndWait(() -> {
                DisplayController.setRenderRequestHandler(_ -> {});
                checkMode(warnings);
                checkPlayback(warnings);
                checkRecordingFailures();
                checkRecording(warnings);
                checkExportFormats();
            });
            checkProjectedStateRestore();
            checkRemoteModel();
        } finally {
            UiThread.postAndWait(() -> {
                ExportMovie.shutdown();
                Player.pause();
                ViewState.setRefresh(false);
            });
            Logger.getLogger("").removeHandler(handler);
        }
        System.out.println("CommandStateTest passed");
    }

    private static void checkRemoteModel() throws Exception {
        HttpServer server = SimpleFileServer.createFileServer(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0),
                Path.of("extra/test/data").toAbsolutePath(), SimpleFileServer.OutputLevel.NONE);
        server.start();
        try {
            String uri = "http://127.0.0.1:" + server.getAddress().getPort() + "/coconut-corona-scene.glb.gz";
            for (boolean enabled : new boolean[]{true, false}) {
                JSONObject model = new JSONObject().put("type", "model").put("enabled", enabled).put("data", new JSONObject().put("uri", uri));
                UiThread.postAndWait(() -> State.load(Completion.NONE, new JSONObject().put("layers", new JSONArray().put(model))));

                List<ModelLayer> restored = new ArrayList<>();
                for (int i = 0; i < 1000 && restored.isEmpty(); i++) {
                    Thread.sleep(10);
                    UiThread.postAndWait(() -> Layers.getLayers().forEach(layer -> {
                        if (layer instanceof ModelLayer modelLayer)
                            restored.add(modelLayer);
                    }));
                }
                check(restored.size() == 1 && restored.getFirst().isEnabled() == enabled, "Remote model was not restored with enabled " + enabled);
            }
        } finally {
            server.stop(0);
        }
    }

    private static void checkExportFormats() {
        String original = Settings.getProperty("video.format");
        try {
            for (ExportFormat format : ExportFormat.values()) {
                Settings.setProperty("video.format", format.name());
                check(ExportFormat.fromSettings() == format, "Configured recording format changed");
            }
            Settings.setProperty("video.format", "invalid");
            check(ExportFormat.fromSettings() == ExportFormat.H264, "Invalid recording format did not default to H.264");
        } finally {
            Settings.setProperty("video.format", original);
        }
    }

    private static void checkMode(List<String> warnings) {
        ViewState.ModeData before = ViewState.modeData();
        check(ViewState.readModeJson(new JSONObject()).equals(before), "Empty state changed mode");
        JSONObject state = new JSONObject().put("projection", "HPC").put("warpLambda", 2).put("tracking", !before.tracking());
        ViewState.ModeData parsed = ViewState.readModeJson(state);
        check(parsed.projection() == MapMode.HPC && parsed.warpLambda() == 1 && parsed.tracking() != before.tracking(), "State mode parsing");
        state.put("projection", "invalid").put("tracking", "false");
        parsed = ViewState.readModeJson(state);
        check(parsed.projection() == before.projection() && parsed.tracking() == before.tracking(), "Invalid state values changed mode");
        checkWarning(warnings, "projection");
        checkWarning(warnings, "tracking");

        Message message = new Message("jhv.view.set").addParam("projection", "HPC").addParam("multiview", "TrUe")
                .addParam("tracking", "FALSE").addParam("warpLambda", "-1");
        JSONObject parameters = SampHandlers.parameters(message, "projection", "multiview", "tracking");
        message.addParam("projection", "Orthographic");
        ViewState.setViewState(parameters);
        check(ViewState.getProjection() == MapMode.HPC && ViewState.isMultiview() && !ViewState.isTracking(), "SAMP booleans or parameter snapshot");
        check(ViewState.getWarpLambda() == before.warpLambda(), "Unsupported SAMP parameter changed warp");
        ViewState.setViewState(new JSONObject().put("projection", "invalid").put("tracking", "invalid").put("showCorona", !before.showCorona()));
        check(ViewState.getProjection() == MapMode.HPC && !ViewState.isTracking() && ViewState.isShowCorona() != before.showCorona(), "Partial mode update");
        checkWarning(warnings, "projection");
        checkWarning(warnings, "tracking");
        ViewState.applyMode(before);
        System.out.println("PASS: shared mode parsing, strict state booleans, SAMP booleans, warnings and partial updates");
    }

    private static void checkPlayback(List<String> warnings) {
        ViewState.applyPlayback(new JSONObject().put("advanceMode", "Swing").put("speed", "35").put("firstFrame", "2").put("lastFrame", "7"));
        ViewState.PlaybackData before = ViewState.playbackData();
        check(before.advanceMode() == Player.AdvanceMode.Swing && before.speed() == 35 && before.firstFrame() == 2 && before.lastFrame() == 7, "Playback settings");
        ViewState.applyPlayback(new JSONObject());
        check(ViewState.playbackData().equals(before), "Empty playback update");
        for (String invalid : List.of("1.5", "2147483648", " 12 ", "invalid")) {
            ViewState.applyPlayback(new JSONObject().put("speed", invalid).put("firstFrame", invalid).put("lastFrame", invalid));
            check(ViewState.playbackData().equals(before), "Invalid integer accepted: " + invalid);
            checkWarning(warnings, "playback speed");
            checkWarning(warnings, "playback first frame");
            checkWarning(warnings, "playback last frame");
        }
        ViewState.applyPlayback(new JSONObject().put("advanceMode", "SwingDown").put("speedUnit", "invalid"));
        check(ViewState.playbackData().equals(before), "Internal or invalid playback enum accepted");
        checkWarning(warnings, "internal playback advance mode");
        checkWarning(warnings, "speedUnit");
        ViewState.applyPlayback(new JSONObject().put("speedUnit", "HOURS_PER_SECOND").put("firstFrame", "3"));
        check(ViewState.playbackData().speedUnit() == ViewState.PlaybackSpeedUnit.HOURS_PER_SECOND
                && ViewState.playbackData().speed() == 35 && Player.getPlaybackFirstFrame() == 3 && Player.getPlaybackLastFrame() == 7, "Partial playback update");
        ViewState.applyPlayback(new JSONObject().put("speed", "0"));
        check(ViewState.playbackData().speed() == 1, "Speed minimum");
        ViewState.applyPlayback(new JSONObject().put("speed", "121"));
        check(ViewState.playbackData().speed() == 120, "Speed maximum");
        System.out.println("PASS: strict integers, internal mode rejection, speed clamping and partial playback updates");
    }

    private static void checkRecordingFailures() {
        List<Boolean> states = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        ExportMovie.StatusListener listener = () -> states.add(ExportMovie.isRecording());
        Completion completion = (success, message, output) -> {
            check(!success && output == null && !ExportMovie.isRecording(), "Recording failure left an active session");
            failures.add(message);
        };
        ExportMovie.addStatusListener(listener);
        try {
            JSONObject shot = new JSONObject().put("mode", "SHOT");
            DisplayController.setRenderRequestHandler(_ -> { throw new IllegalStateException("Render request failed"); });
            ExportMovie.start(completion, shot);
            DisplayController.setRenderRequestHandler(_ -> {});
            ExportMovie.start(completion, shot);
            ExportMovie.setMainCanvasVisible(false);
            check(failures.equals(List.of("Render request failed", "The timeline is not available.")),
                    "Start and pending capture failures must each complete once");
            check(states.equals(List.of(false, true, false, true, false)), "Unexpected recording status changes");
        } finally {
            DisplayController.setRenderRequestHandler(_ -> {});
            ExportMovie.setMainCanvasVisible(true);
            ExportMovie.removeStatusListener(listener);
        }
    }

    private static void checkRecording(List<String> warnings) {
        ViewState.applyRecording(new JSONObject().put("mode", "FREE").put("size", "H1024"));
        ViewState.applyRecording(new JSONObject().put("mode", "invalid").put("size", "H2048"));
        check(ViewState.recordingData().mode() == ViewState.RecordingMode.FREE && ViewState.recordingData().size() == ViewState.RecordingSize.H2048, "Partial recording update");
        checkWarning(warnings, "mode");
        ViewState.applyRecording(new JSONObject().put("size", "invalid"));
        check(ViewState.recordingData().size() == ViewState.RecordingSize.H2048, "Invalid recording size accepted");
        checkWarning(warnings, "size");

        List<Boolean> outcomes = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        Completion completion = (success, message, output) -> {
            outcomes.add(success);
            messages.add(message);
            check(output == null, "Failed recording reported an output file");
        };
        List<Boolean> states = new ArrayList<>();
        ExportMovie.StatusListener listener = () -> states.add(ExportMovie.isRecording());
        ExportMovie.addStatusListener(listener);
        ExportMovie.setMainCanvasVisible(false);
        ExportMovie.start(completion, new JSONObject().put("mode", "FREE").put("size", "H1024").put("speed", "37"));
        ExportMovie.removeStatusListener(listener);
        check(states.equals(List.of(false, false)), "Failed recording start did not release the record button");
        check(!ExportMovie.isRecording() && outcomes.equals(List.of(false)), "Failed recording start did not report failure");
        check(messages.equals(List.of("The timeline is not available.")), "Failed recording start changed its completion message");
        check(ViewState.recordingData().size() == ViewState.RecordingSize.H1024 && ViewState.playbackData().speed() == 37, "Failed start discarded applied settings");
        ExportMovie.setMainCanvasVisible(true);

        Message message = new Message("jhv.record.start").addParam("mode", "FREE").addParam("size", "H2048")
                .addParam("advanceMode", "Stop").addParam("speed", "32").addParam("speedUnit", "FRAMES_PER_SECOND").addParam("firstFrame", "0");
        ExportMovie.start(completion, SampHandlers.parameters(message, "mode", "size", "advanceMode", "speed", "speedUnit"));
        check(ExportMovie.isRecording() && outcomes.size() == 1, "Recording did not start or completed prematurely");
        ViewState.PlaybackData playback = ViewState.playbackData();
        ViewState.RecordingData recording = ViewState.recordingData();
        check(playback.speed() == 32 && playback.advanceMode() == Player.AdvanceMode.Stop && playback.firstFrame() == 3
                && recording.size() == ViewState.RecordingSize.H2048, "Recording parameters or unsupported frame parameter");
        int count = warnings.size();
        ExportMovie.start(completion, new JSONObject().put("mode", "invalid").put("size", "H4096").put("speed", "120"));
        check(outcomes.equals(List.of(false, false)) && warnings.size() == count, "Already-recording request was parsed or not refused");
        check(ViewState.playbackData().equals(playback) && ViewState.recordingData().equals(recording), "Already-recording request changed settings");
        ExportMovie.start(completion, null);
        check(outcomes.equals(List.of(false, false, false)) && ExportMovie.isRecording(), "GUI start bypassed the recording guard");
        check(messages.equals(List.of("The timeline is not available.", "Recording already in progress.", "Recording already in progress.")), "Recording refusal changed its completion message");
        ExportMovie.start(Completion.NONE, null);
        check(ExportMovie.isRecording() && outcomes.size() == 3, "Unobserved recording refusal changed the active operation");
        System.out.println("PASS: recording partial updates, combined start settings, failure completion and already-recording guard");
    }

    private static void checkProjectedStateRestore() throws Exception {
        Path dir = Files.createTempDirectory("jhv-state");
        Path file = dir.resolve("projected.jhv");
        Path orthoFile = dir.resolve("ortho-zoom.jhv");
        try {
            double[] expectedProjectedWidth = {0};
            UiThread.postAndWait(() -> {
                ViewState.setProjection(MapMode.RadialWarp);
                DisplayController.setViewpointUpdate(_ -> new Position(Sun.StartEarth.time, 65, 0, 0),
                        DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
                DisplayController.cameraFromJson(new JSONObject().put("width", 0.42));
                DisplayController.zoom(Display.getActiveViewport(), Camera.zoomFactor(-120));
                expectedProjectedWidth[0] = 0.42 * Display.getActiveViewport().zoom;
                State.save(dir.toString(), file.getFileName().toString());
            });
            for (int i = 0; i < 200 && !Files.isRegularFile(file); i++)
                Thread.sleep(10);
            check(Files.isRegularFile(file), "State.save did not write projected.jhv");
            JSONObject saved = new JSONObject(Files.readString(file));
            CompletableFuture<Boolean> loaded = new CompletableFuture<>();
            UiThread.postAndWait(() -> {
                ViewState.setProjection(MapMode.Orthographic);
                DisplayController.setViewpointUpdate(_ -> Sun.StartEarth, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
                State.load((success, message, output) -> loaded.complete(success), saved.getJSONObject("org.helioviewer.jhv.state"));
            });
            check(Boolean.TRUE.equals(loaded.get(5, TimeUnit.SECONDS)), "State.load failed for projected state");
            UiThread.postAndWait(() -> {
                check(Display.getMapMode() == MapMode.RadialWarp, "State.load did not restore RadialWarp projection");
                double width = DisplayController.cameraToJson().getDouble("width");
                check(Math.abs(width - expectedProjectedWidth[0]) < 1e-9,
                        "State.load corrupted zoomed projected width across distances: " + width + " vs " + expectedProjectedWidth[0]);
                ViewState.setProjection(MapMode.Orthographic);
            });

            double[] expectedOrthoFov = {0};
            UiThread.postAndWait(() -> {
                ViewState.setProjection(MapMode.Orthographic);
                DisplayController.cameraFromJson(new JSONObject().put("fov", 0.03));
                DisplayController.zoom(Display.getActiveViewport(), Camera.zoomFactor(-120));
                expectedOrthoFov[0] = 2 * Math.atan(Display.getActiveViewport().zoom * Math.tan(0.015));
                State.save(dir.toString(), orthoFile.getFileName().toString());
            });
            for (int i = 0; i < 200 && !Files.isRegularFile(orthoFile); i++)
                Thread.sleep(10);
            check(Files.isRegularFile(orthoFile), "State.save did not write ortho-zoom.jhv");
            JSONObject savedOrtho = new JSONObject(Files.readString(orthoFile));
            CompletableFuture<Boolean> loadedOrtho = new CompletableFuture<>();
            UiThread.postAndWait(() -> {
                DisplayController.resetCamera();
                State.load((success, message, output) -> loadedOrtho.complete(success), savedOrtho.getJSONObject("org.helioviewer.jhv.state"));
            });
            check(Boolean.TRUE.equals(loadedOrtho.get(5, TimeUnit.SECONDS)), "State.load failed for zoomed orthographic state");
            UiThread.postAndWait(() -> {
                double fov = DisplayController.cameraToJson().getDouble("fov");
                check(Math.abs(fov - expectedOrthoFov[0]) < 1e-9,
                        "State.load lost orthographic viewport zoom: " + fov + " vs " + expectedOrthoFov[0]);
            });
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(orthoFile);
            Files.deleteIfExists(dir);
        }
        System.out.println("PASS: projected and orthographic camera zoom survives State.save/State.load across observer distances");
    }

    private static void checkWarning(List<String> warnings, String text) {
        for (int i = 0; i < warnings.size(); i++) {
            if (warnings.get(i).contains(text)) {
                warnings.remove(i);
                return;
            }
        }
        throw new AssertionError("Missing warning: " + text);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }
}
