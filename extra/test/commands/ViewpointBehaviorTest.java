package org.helioviewer.jhv.layers;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Completion;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.state.State;
import org.helioviewer.jhv.app.state.ViewState;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.astronomy.UpdateViewpoint;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.display.ViewportMath;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.input.InputController;
import org.helioviewer.jhv.input.PointerEvent;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptions;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptionsExpert;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONObject;

public final class ViewpointBehaviorTest {

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        System.setProperty("java.io.tmpdir", System.getProperty("user.home"));
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        try {
            UiThread.postAndWait(() -> {
                DisplayController.setRenderRequestHandler(_ -> {});
                Layers.restore(Map.of());
                check(Layers.getViewpointLayer().getCameraMode() == ViewpointLayerOptions.CameraMode.Observer, "New session mode");
                check(DisplayController.getViewpointUpdate() == DisplayController.observer, "New session strategy");
            });
            for (String mode : List.of("ObserverAt1au", "Location", "Heliosphere")) {
                for (boolean enabled : new boolean[]{false, true})
                    roundTrip(mode, enabled);
            }
            UiThread.postAndWait(ViewpointBehaviorTest::checkModeSwitching);
            UiThread.postAndWait(ViewpointBehaviorTest::checkIntervalSources);
            UiThread.postAndWait(ViewpointBehaviorTest::checkTracking);
            UiThread.postAndWait(ViewpointBehaviorTest::checkTrackball);
            UiThread.postAndWait(ViewpointBehaviorTest::checkSkyAndSpiralSettings);
        } finally {
            UiThread.postAndWait(() -> {
                Layers.getViewpointLayer().setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
                Player.pause();
                ViewState.setRefresh(false);
            });
        }
        System.out.println("ViewpointBehaviorTest passed");
    }

    private static void roundTrip(String mode, boolean enabled) throws Exception {
        JSONObject custom = new JSONObject().put("objects", new JSONArray()).put("syncInterval", false)
                .put("planets", false).put("stars", false);
        JSONObject legacy = new JSONObject().put("mode", mode).put("location", custom)
                .put("equatorial", new JSONObject(custom.toString()).put("relativeLongitude", true));
        UiThread.postAndWait(() -> {
            ViewpointLayer layer = new ViewpointLayer(legacy);
            layer.getOptions().getEquatorialOptions().setSpiral(!enabled);
            layer.getOptions().getEquatorialOptions().setSpiralSpeed(enabled ? 1300 : 850);
            Layers.restore(Map.of(layer, enabled));
            Display.getCamera().setTranslation(0.25, -0.5);
            DisplayController.rotateView90("Z");
        });
        JSONObject saved = UiThread.postAndWait(ViewpointBehaviorTest::sessionJson);
        JSONObject before = viewpointEntry(saved);
        check(before.getBoolean("enabled") == enabled, "Saved enabled flag");
        check(before.getJSONObject("data").getString("mode").equals(mode), "Saved legacy mode");
        JSONObject spiral = before.getJSONObject("data").getJSONObject("equatorial");
        check(spiral.getBoolean("spiral") == !enabled && spiral.getInt("spiralSpeed") == (enabled ? 1300 : 850), "Spiral settings not saved");
        check(!spiral.getBoolean("syncInterval") && !spiral.has("startTime") && !spiral.has("endTime"), "Viewpoint interval saved beside the requested interval");
        CompletableFuture<Boolean> completion = new CompletableFuture<>();
        UiThread.postAndWait(() -> State.load((success, message, output) ->
                completion.complete(success && message.equals("State loaded.") && output == null), saved));
        // State applies playback after its asynchronous layer-load completion callback.
        UiThread.postAndWait(() -> {});
        check(completion.get(5, TimeUnit.SECONDS), "State restoration changed its completion payload");
        JSONObject after = UiThread.postAndWait(() -> {
            ViewpointLayer layer = Layers.getViewpointLayer();
            ViewpointLayerOptions.CameraMode expected = enabled ? ViewpointLayerOptions.CameraMode.valueOf(mode) : ViewpointLayerOptions.CameraMode.Observer;
            check(layer.getCameraMode() == expected, "Restored effective mode: " + mode + "/" + enabled);
            check(layer.isEnabled() == enabled, "Restored enabled flag");
            ViewpointLayerOptionsExpert equatorial = layer.getOptions().getEquatorialOptions();
            check(equatorial.isSpiral() == !enabled && equatorial.getSpiralSpeedValue() == (enabled ? 1300 : 850), "Spiral settings not restored");
            if (!enabled)
                check(DisplayController.getViewpointUpdate() == DisplayController.observer, "Disabled legacy mode changed observer");
            return viewpointEntry(sessionJson());
        });
        check(before.similar(after), "Camera or per-mode settings did not round-trip: " + mode + "/" + enabled + "\n" + before + "\n" + after);
    }

    // Checked follows the movie, unchecked the requested interval.
    private static void checkIntervalSources() {
        ImageRequestSettings settings = ImageRequestSettings.instance();
        long originalStart = settings.start(), originalEnd = settings.end();
        ImageRequestSettings.Sampling originalSampling = settings.sampling();
        ViewpointLayer layer = Layers.getViewpointLayer();
        ViewpointLayerOptionsExpert movie = layer.getOptions().getLocationOptions();
        ViewpointLayerOptionsExpert card = layer.getOptions().getEquatorialOptions();
        long start = 1735689600000L, end = start + TimeUtils.DAY_IN_MILLIS, day = TimeUtils.DAY_IN_MILLIS;
        try {
            layer.setCameraMode(ViewpointLayerOptions.CameraMode.Location);
            card.setSyncInterval(false);
            // A single frame makes the placeholder movie one instant at the start of the card's interval.
            settings.setSampling(new ImageRequestSettings.FrameCount(1));
            settings.setInterval(start, end);
            checkInterval(movie, start, start, "Checked box did not follow the movie");
            checkInterval(card, start, end, "Unchecked box did not follow the requested interval");
            settings.setInterval(start + day, end + day);
            checkInterval(movie, start + day, start + day, "Checked box did not follow a movie change");
            checkInterval(card, start + day, end + day, "Unchecked box did not follow a change of the requested interval");
            layer.setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
            settings.setInterval(start, end);
            layer.setCameraMode(ViewpointLayerOptions.CameraMode.Location);
            checkInterval(card, start, end, "Activation did not pick up the requested interval");
            card.setSyncInterval(true);
            checkInterval(card, start, start, "Checking the box did not return to the movie interval");
        } finally {
            layer.setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
            card.setSyncInterval(true);
            settings.setSampling(originalSampling);
            settings.setInterval(originalStart, originalEnd);
        }
    }

    private static void checkInterval(ViewpointLayerOptionsExpert options, long start, long end, String message) {
        check(options.getStartTime() == start && options.getEndTime() == end, message + ": " + options.getStartTime() + " " + options.getEndTime());
    }

    private static void checkTracking() {
        UpdateViewpoint originalUpdate = DisplayController.getViewpointUpdate();
        boolean originalTracking = DisplayController.getTrackingMode();
        JSONObject originalCamera = DisplayController.cameraToJson();
        AtomicInteger updates = new AtomicInteger();
        AtomicReference<Position> result = new AtomicReference<>();
        AtomicReference<Position> rendered = new AtomicReference<>();
        try {
            DisplayController.setTrackingMode(false);
            DisplayController.setRenderRequestHandler(rendered::set);
            DisplayController.setViewpointUpdate(time -> {
                updates.incrementAndGet();
                Position position = new Position(time, Sun.MeanEarthDistance, 0, 0);
                result.set(position);
                return position;
            }, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
            check(updates.get() == 1, "Installing a strategy must evaluate it once");
            JHVTime next = new JHVTime(Player.getTime().milli + 1000);
            DisplayController.timeChanged(next);
            check(updates.get() == 2 && result.get().time == next, "Untracked time change did not reach the strategy");
            DisplayController.setTrackingMode(true);
            check(updates.get() == 3, "Enabling tracking did not refresh the viewpoint");
            Position frozen = result.get();
            DisplayController.timeChanged(next);
            DisplayController.display();
            check(updates.get() == 3 && rendered.get().equals(frozen) && rendered.get() != frozen,
                    "Tracking must freeze viewpoint coordinates while minting a fresh identity");
            DisplayController.setTrackingMode(true);
            check(updates.get() == 3, "Unchanged tracking mode refreshed the viewpoint");
            DisplayController.refreshCamera();
            check(updates.get() == 4 && rendered.get() == result.get(), "Explicit refresh must update while tracking");
            Display.createMiniView(frozen);
            check(updates.get() == 4, "Mini fitting evaluated the main viewpoint strategy");
            DisplayController.display(frozen);
            check(rendered.get() == frozen, "Explicit display lost the supplied viewpoint");
            DisplayController.display();
            check(rendered.get() == result.get(), "Explicit display replaced the logical viewpoint");
            DisplayController.resetCamera();
            check(updates.get() == 5, "Camera reset must evaluate the strategy once");
            DisplayController.setTrackingMode(false);
            check(updates.get() == 6, "Disabling tracking did not refresh the viewpoint");
            DisplayController.setTrackingMode(false);
            check(updates.get() == 6, "Unchanged untracked mode refreshed the viewpoint");
            Position repeated = new Position(next, Sun.MeanEarthDistance, 0.2, 0.1);
            DisplayController.setViewpointUpdate(_ -> repeated, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
            DisplayController.timeChanged(next);
            DisplayController.display();
            check(rendered.get().equals(repeated) && rendered.get() != repeated,
                    "Repeated untracked viewpoint must mint a fresh identity on timeChanged");
        } finally {
            DisplayController.setViewpointUpdate(originalUpdate, DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
            DisplayController.setTrackingMode(originalTracking);
            DisplayController.cameraFromJson(originalCamera);
            DisplayController.setRenderRequestHandler(_ -> {});
        }
    }

    // Dragging right by a tenth of the view, centered at x solar radii from disk center.
    private static void checkTrackball() {
        JSONObject originalCamera = DisplayController.cameraToJson();
        Viewport originalSize = Display.fullViewport;
        float originalPixelsPerPoint = Display.getRenderPixelsPerPoint();
        try {
            Display.setGLSize(1000, 1000, 1);
            for (double x : new double[]{.9, 1.1}) {
                for (double fov : new double[]{.0005, .0015, .005, .01, .02}) { // about 0.1 to 4 solar radii high
                    DisplayController.cameraFromJson(new JSONObject().put("dragRotation", Quat.ZERO.toJson())
                            .put("translation", new Vec2(-x, 0).toJson()).put("fov", fov));
                    double height = 1000 / ViewportMath.getImagePixelFactor(Display.getCamera(), Display.getViewport(0));
                    double x0 = x - .05 * height, x1 = x + .05 * height;
                    InputController.mousePressed(new PointerEvent(450, 500, 1, 1, false, false, false, false, false));
                    InputController.mouseDragged(new PointerEvent(550, 500, 1, 1, false, false, false, false, false));
                    InputController.mouseReleased(new PointerEvent(550, 500, 1, 1, false, false, false, false, false));
                    // The trackball has the Sun's radius, or half the view height when that is larger and the drag
                    // starts beyond 1 / sqrt(2) solar radii. It is a sphere of radius r out to r / sqrt(2), then the sheet z = r * r / (2 * x).
                    double r = x0 * x0 > .5 ? Math.max(1, .5 * height) : 1;
                    double expected = trackballAngle(x1, r) - trackballAngle(x0, r);
                    double actual = 2 * Math.asin(DisplayController.cameraToJson().getJSONArray("dragRotation").getDouble(2)); // about Y
                    check(Math.abs(actual - expected) < 1e-3 * expected, "Trackball at " + x + ", view height " + height + ": " + actual + " vs " + expected);
                }
            }
        } finally {
            Display.setGLSize(originalSize.width, originalSize.height, originalPixelsPerPoint);
            DisplayController.cameraFromJson(originalCamera);
        }
    }

    private static double trackballAngle(double x, double r) {
        return x <= r / Math.sqrt(2) ? Math.asin(x / r) : Math.atan(2 * x * x / (r * r));
    }

    private static void checkSkyAndSpiralSettings() {
        for (boolean planets : new boolean[]{false, true}) {
            for (boolean stars : new boolean[]{false, true}) {
                JSONObject empty = new JSONObject().put("objects", new JSONArray());
                ViewpointLayerOptions options = new ViewpointLayerOptions(new JSONObject().put("location", empty).put("equatorial", empty), () -> {});
                options.getLocationOptions().setPlanets(planets);
                options.getLocationOptions().setStars(stars);
                JSONObject saved = new JSONObject();
                options.serialize(saved);
                ViewpointLayerOptions restored = new ViewpointLayerOptions(saved, () -> {});
                check(restored.getLocationOptions().isPlanets() == planets && restored.getLocationOptions().isStars() == stars,
                        "Planets/Stars settings did not round-trip");
            }
        }
        JSONObject empty = new JSONObject().put("objects", new JSONArray());
        ViewpointLayerOptions defaults = new ViewpointLayerOptions(new JSONObject().put("location", empty).put("equatorial", empty), () -> {});
        check(defaults.getLocationOptions().isPlanets() && defaults.getLocationOptions().isStars(), "Missing sky settings changed defaults");
        check(!defaults.getEquatorialOptions().isSpiral() && defaults.getEquatorialOptions().getSpiralSpeedValue() == 500, "Missing Spiral settings changed defaults");
        for (int speed : new int[]{-1, 100000}) {
            JSONObject equatorial = new JSONObject().put("objects", new JSONArray()).put("spiralSpeed", speed);
            ViewpointLayerOptions bounded = new ViewpointLayerOptions(new JSONObject().put("location", empty).put("equatorial", equatorial), () -> {});
            check(bounded.getEquatorialOptions().getSpiralSpeedValue() == Math.clamp(speed, ViewpointLayerOptionsExpert.MIN_SPEED_SPIRAL, ViewpointLayerOptionsExpert.MAX_SPEED_SPIRAL),
                    "Restored Spiral speed outside slider range");
        }
    }

    private static void checkModeSwitching() {
        ViewpointLayer layer = Layers.getViewpointLayer();
        layer.setCameraMode(ViewpointLayerOptions.CameraMode.ObserverAt1au);
        check(DisplayController.getViewpointUpdate() == DisplayController.observerAt1au, "Observer at 1au strategy");
        JSONObject camera = DisplayController.cameraToJson();
        layer.setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
        check(!layer.isEnabled() && DisplayController.getViewpointUpdate() == DisplayController.observer, "Observer is not equivalent to off");
        check(camera.similar(DisplayController.cameraToJson()), "Observer reset camera transform");
        layer.getOptions().setCameraMode(ViewpointLayerOptions.CameraMode.Location, DisplayController.ViewpointApplyMode.RESET);
        layer.getOptions().getLocationOptions().setSyncInterval(false);
        check(DisplayController.getViewpointUpdate() == DisplayController.observer, "Inactive options changed viewpoint");
        layer.getOptions().getLocationOptions().setSyncInterval(true);
        layer.setCameraMode(ViewpointLayerOptions.CameraMode.Location);
        check(layer.isEnabled() && DisplayController.getViewpointUpdate() instanceof UpdateViewpoint.Location, "Location activation");
        layer.setCameraMode(ViewpointLayerOptions.CameraMode.Observer);
        JSONObject saved = sessionJson();
        State.load(Completion.NONE, saved);
        check(Layers.getViewpointLayer().getCameraMode() == ViewpointLayerOptions.CameraMode.Observer, "Explicit Observer restore");
        layer = Layers.getViewpointLayer();
        layer.setCameraMode(ViewpointLayerOptions.CameraMode.ObserverAt1au);
        Layers.restore(Map.of());
        Player.resetToMaster();
        check(DisplayController.getViewpointUpdate() == DisplayController.observer, "Missing viewpoint retained previous strategy");
        ViewpointLayer oldWithoutMode = new ViewpointLayer(new JSONObject().put("location", new JSONObject().put("objects", new JSONArray())));
        oldWithoutMode.setEnabled(true);
        check(oldWithoutMode.getCameraMode() == ViewpointLayerOptions.CameraMode.Location, "Legacy enabled state missing mode changed its default");
        oldWithoutMode.setEnabled(false);
    }

    private static JSONObject sessionJson() {
        try {
            Method method = State.class.getDeclaredMethod("toJson");
            method.setAccessible(true);
            return ((JSONObject) method.invoke(null)).getJSONObject("org.helioviewer.jhv.state");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static JSONObject viewpointEntry(JSONObject session) {
        for (Object entry : session.getJSONArray("layers")) {
            JSONObject layer = (JSONObject) entry;
            if (layer.getString("type").equals("viewpoint"))
                return layer;
        }
        throw new AssertionError("Missing saved viewpoint");
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
