package org.helioviewer.jhv.display;

import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.math.Vec3;

import org.json.JSONArray;
import org.json.JSONObject;

public abstract sealed class Camera permits Camera.Orthographic, Camera.Projected {

    static final double ZOOM_MULTIPLIER_BUTTON = 1;
    private static final double ZOOM_STEP = 0.005;

    private Vec2 translation = Vec2.ZERO;
    protected double cameraWidth = 1;

    private Camera() {}

    static Camera forMode(MapMode mode) {
        return mode == MapMode.Orthographic ? new Orthographic() : new Projected(mode == MapMode.RadialWarp ? 1.1 : 1);
    }

    static Camera orthographic() {
        return new Orthographic();
    }

    void updateViewpoint(Position viewpoint) {}

    void reset() {
        translation = Vec2.ZERO;
        resetDragRotation();
    }

    public double getTranslationX() {
        return translation.x;
    }

    public double getTranslationY() {
        return translation.y;
    }

    public void setTranslation(double x, double y) {
        translation = new Vec2(x, y);
    }

    public boolean supportsRotation() {
        return false;
    }

    Quat getDragRotation() {
        return Quat.ZERO;
    }

    public boolean rotateDragRotation(Quat _dragRotation) {
        return false;
    }

    void resetDragRotation() {}

    boolean resetDragRotationAxis(Vec3 dragAxis) {
        return false;
    }

    abstract void fit(double layerHeight, Position viewpoint);

    abstract void setWidth(double width, Position viewpoint);

    double baseCameraWidth() {
        return cameraWidth;
    }

    // viewport zoom keeping the effective field of view or projected map width within camera limits
    abstract double clampZoom(double zoom);

    public static double zoomFactor(double steps) {
        return Math.exp(ZOOM_STEP * steps); // smoother, direction-symmetric zooming via exponential scaling
    }

    JSONObject toJson(double zoom) {
        JSONObject jo = new JSONObject();
        jo.put("translation", translation.toJson());
        return jo;
    }

    void fromJson(JSONObject jo, Position viewpoint) {
        JSONArray ja = jo.optJSONArray("translation");
        if (ja != null)
            translation = Vec2.fromJson(ja);
    }

    static final class Orthographic extends Camera {

        private static final double INITFOV = Math.PI / 180.;
        private static final double MIN_FOV = INITFOV / 360;
        private static final double MAX_FOV = INITFOV * 120;

        private double fov = INITFOV;
        private Quat dragRotation = Quat.ZERO;

        private Orthographic() {
            cameraWidth = 2 * Sun.MeanEarthDistance * Math.tan(0.5 * INITFOV);
        }

        @Override
        void updateViewpoint(Position viewpoint) {
            cameraWidth = 2 * viewpoint.distance * Math.tan(0.5 * fov);
        }

        @Override
        public boolean supportsRotation() {
            return true;
        }

        @Override
        Quat getDragRotation() {
            return dragRotation;
        }

        @Override
        public boolean rotateDragRotation(Quat _dragRotation) {
            dragRotation = Quat.rotate(dragRotation, _dragRotation);
            return true;
        }

        @Override
        void resetDragRotation() {
            dragRotation = Quat.ZERO;
        }

        @Override
        boolean resetDragRotationAxis(Vec3 dragAxis) {
            dragRotation = dragRotation.twist(dragAxis);
            return true;
        }

        private void setFOV(double _fov, Position viewpoint) {
            if (Double.isFinite(_fov))
                fov = Math.clamp(_fov, MIN_FOV, MAX_FOV);
            updateViewpoint(viewpoint);
        }

        @Override
        void fit(double layerHeight, Position viewpoint) {
            if (layerHeight != 0)
                setWidth(layerHeight, viewpoint);
            else
                setFOV(INITFOV, viewpoint);
        }

        @Override
        void setWidth(double width, Position viewpoint) {
            setFOV(2 * Math.atan2(0.5 * width, viewpoint.distance), viewpoint);
        }

        @Override
        double clampZoom(double zoom) {
            double t = Math.tan(0.5 * fov);
            return Math.clamp(zoom, Math.tan(0.5 * MIN_FOV) / t, Math.tan(0.5 * MAX_FOV) / t);
        }

        @Override
        JSONObject toJson(double zoom) {
            JSONObject jo = super.toJson(zoom);
            jo.put("dragRotation", dragRotation.toJson());
            jo.put("fov", zoom == 1 ? fov : 2 * Math.atan(zoom * Math.tan(0.5 * fov)));
            return jo;
        }

        @Override
        void fromJson(JSONObject jo, Position viewpoint) {
            super.fromJson(jo, viewpoint);
            JSONArray ja = jo.optJSONArray("dragRotation");
            if (ja != null)
                dragRotation = Quat.fromJson(ja);
            setFOV(jo.optDouble("fov", fov), viewpoint);
        }

    }

    static final class Projected extends Camera {

        private static final double MIN_PROJECTED_WIDTH = 1e-3;
        private static final double MAX_PROJECTED_WIDTH = 100;

        private final double fitWidth;

        private Projected(double _fitWidth) {
            fitWidth = _fitWidth;
            cameraWidth = _fitWidth;
        }

        @Override
        void fit(double layerHeight, Position viewpoint) {
            cameraWidth = fitWidth;
        }

        @Override
        void setWidth(double width, Position viewpoint) {
            if (Double.isFinite(width))
                cameraWidth = Math.clamp(width, MIN_PROJECTED_WIDTH, MAX_PROJECTED_WIDTH);
        }

        @Override
        double clampZoom(double zoom) {
            return Math.clamp(zoom, MIN_PROJECTED_WIDTH / cameraWidth, MAX_PROJECTED_WIDTH / cameraWidth);
        }

        @Override
        JSONObject toJson(double zoom) {
            JSONObject jo = super.toJson(zoom);
            jo.put("width", cameraWidth * zoom);
            return jo;
        }

        @Override
        void fromJson(JSONObject jo, Position viewpoint) {
            super.fromJson(jo, viewpoint);
            setWidth(jo.optDouble("width", cameraWidth), viewpoint);
        }

    }

}
