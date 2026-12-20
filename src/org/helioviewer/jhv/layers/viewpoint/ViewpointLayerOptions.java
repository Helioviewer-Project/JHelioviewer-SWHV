package org.helioviewer.jhv.layers.viewpoint;

import org.helioviewer.jhv.astronomy.Frame;
import org.helioviewer.jhv.astronomy.UpdateViewpoint;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.time.TimeListener;

import org.json.JSONObject;

public final class ViewpointLayerOptions implements TimeListener.Range, ImageRequestSettings.Listener {

    public static final String EXPLANATION = """
            <b>Observer</b>: view from the active image observer.
            <b>Observer at 1au</b>: view from the active observer, but at 1au fixed distance.
            <b>Location</b>: view from selected object.
            <b>Heliosphere</b>: view onto the solar equatorial plane.

            <b>Follow movie time</b>: the viewpoint follows the movie; otherwise it runs across the interval above while the movie plays.""";

    public enum CameraMode {
        Observer("Observer"),
        ObserverAt1au("Observer at 1au"),
        Location("Location"),
        Heliosphere("Heliosphere");

        final String label;

        CameraMode(String _label) {
            label = _label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final ViewpointSky sky;

    private final ViewpointLayerOptionsExpert locationOptions;
    private final ViewpointLayerOptionsExpert equatorialOptions;
    private final Runnable onOptionsChanged;

    private CameraMode cameraMode;
    private boolean active;

    public ViewpointLayerOptions(JSONObject jo, Runnable _onOptionsChanged) {
        onOptionsChanged = _onOptionsChanged;
        JSONObject joLocation = null;
        JSONObject joEquatorial = null;
        if (jo != null) {
            joLocation = jo.optJSONObject("location");
            joEquatorial = jo.optJSONObject("equatorial");
        }
        locationOptions = new ViewpointLayerOptionsExpert(joLocation, Frame.SOLO_IAU_SUN_2009, true, onOptionsChanged);
        equatorialOptions = new ViewpointLayerOptionsExpert(joEquatorial, Frame.SOLO_HEEQ, false, onOptionsChanged);
        sky = new ViewpointSky(locationOptions);
        locationOptions.setSkyChangeListener(sky::reload);
        locationOptions.setChangeListener(() -> optionStateChanged(CameraMode.Location));
        equatorialOptions.setChangeListener(() -> optionStateChanged(CameraMode.Heliosphere));

        cameraMode = jo == null ? CameraMode.Observer : CameraMode.Location;
        if (jo != null) {
            try {
                cameraMode = CameraMode.valueOf(jo.optString("mode"));
            } catch (Exception ignore) {}
            JSONObject jc = jo.optJSONObject("camera");
            if (jc != null)
                DisplayController.cameraFromJson(jc);
        }
    }

    public void serialize(JSONObject jo) {
        jo.put("mode", cameraMode.name());
        jo.put("camera", DisplayController.cameraToJson());
        jo.put("location", locationOptions.toJson());
        jo.put("equatorial", equatorialOptions.toJson());
    }

    public ViewpointSky getSky() {
        return sky;
    }

    public CameraMode getCameraMode() {
        return cameraMode;
    }

    public void setCameraMode(CameraMode _cameraMode, DisplayController.ViewpointApplyMode mode) {
        cameraMode = _cameraMode;
        updateSky();
        if (active)
            applyCurrentViewpoint(mode);
        onOptionsChanged.run();
    }

    public ViewpointLayerOptionsExpert getLocationOptions() {
        return locationOptions;
    }

    public ViewpointLayerOptionsExpert getEquatorialOptions() {
        return equatorialOptions;
    }

    public void applyCurrentViewpoint(DisplayController.ViewpointApplyMode mode) {
        DisplayController.setViewpointUpdate(createViewpointUpdate(), mode);
    }

    private UpdateViewpoint createViewpointUpdate() {
        long start = Player.getStartTime();
        long end = Player.getEndTime();
        return switch (cameraMode) {
            case Observer -> DisplayController.observer;
            case ObserverAt1au -> DisplayController.observerAt1au;
            case Location -> new UpdateViewpoint.Location(locationOptions.getHighlightedLoad(), start, end);
            case Heliosphere ->
                    new UpdateViewpoint.Equatorial(equatorialOptions.getHighlightedLoad(), equatorialOptions.getFrame(), equatorialOptions.isRelative(),
                            start, end);
        };
    }

    private void optionStateChanged(CameraMode mode) {
        if (active && cameraMode == mode) {
            applyCurrentViewpoint(DisplayController.ViewpointApplyMode.KEEP_TRANSFORM);
            DisplayController.render();
        }
    }

    public void activate() {
        ImageRequestSettings.instance().addListener(this);
        Player.addTimeRangeListener(this);
        active = true;
        updateSky();
    }

    public void deactivate() {
        Player.removeTimeRangeListener(this);
        ImageRequestSettings.instance().removeListener(this);
        active = false;
        updateSky();
    }

    private void updateSky() {
        sky.setActive(active && cameraMode == CameraMode.Location);
    }

    @Override
    public void timeRangeChanged(long start, long end) {
        locationOptions.updateInterval();
        equatorialOptions.updateInterval();
        optionStateChanged(cameraMode);
    }

    @Override
    public void intervalChanged(long start, long end) {
        locationOptions.updateInterval();
        equatorialOptions.updateInterval();
    }

    public boolean isLocation() {
        return cameraMode == CameraMode.Location;
    }

    public boolean isHeliospheric() {
        return cameraMode == CameraMode.Heliosphere;
    }

}
