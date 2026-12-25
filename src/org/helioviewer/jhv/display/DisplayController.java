package org.helioviewer.jhv.display;

import java.util.function.Consumer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.astronomy.UpdateViewpoint;
import org.helioviewer.jhv.layers.ImageData;
import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.metadata.MetaData;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.opengl.GLRenderer;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.wcs.ImageGeometry;

import org.json.JSONObject;

public final class DisplayController {

    public enum ViewpointApplyMode {
        RESET,
        KEEP_TRANSFORM
    }

    public static final UpdateViewpoint observer = time -> Layers.getActiveImageLayer().frames().metaData(time).getViewpoint();
    public static final UpdateViewpoint observerAt1au = time -> Position.toFixedDistance(observer.update(time), Sun.MeanEarthDistance);

    private static UpdateViewpoint viewpointUpdate = observer;
    private static Position mainViewpoint = Sun.StartEarth;
    private static boolean tracking;
    private static final Position miniViewpoint = Position.toFixedDistance(Sun.StartEarth, Sun.MeanEarthDistance);

    @Nullable
    private static Consumer<Position> renderRequestHandler;
    // Latest request made before a handler was installed; replayed on installation.
    @Nullable
    private static Position pendingViewpoint;

    public static void render() {
        Position viewpoint = mainViewpoint;
        if (!ImageLayers.decode(viewpoint)) // just display() if none enabled
            display(viewpoint);
    }

    // Viewport pixels per image pixel.
    public static double getMagnification(MetaData metaData, Viewport vp, Position viewpoint) {
        return ViewportMath.getImagePixelFactor(Display.getCamera(), vp) * imagePixelSize(metaData, vp, viewpoint);
    }

    public static void display() {
        display(mainViewpoint);
    }

    public static void display(Position viewpoint) {
        if (renderRequestHandler == null)
            pendingViewpoint = viewpoint;
        else
            renderRequestHandler.accept(viewpoint);
    }

    public static void setRenderRequestHandler(Consumer<Position> _renderRequestHandler) {
        renderRequestHandler = _renderRequestHandler;
        Position viewpoint = pendingViewpoint;
        if (viewpoint != null) {
            pendingViewpoint = null;
            renderRequestHandler.accept(viewpoint);
        }
    }

    public static UpdateViewpoint getViewpointUpdate() {
        return viewpointUpdate;
    }

    public static boolean getTrackingMode() {
        return tracking;
    }

    public static void setViewpointUpdate(UpdateViewpoint updateViewpoint, ViewpointApplyMode mode) {
        viewpointUpdate = updateViewpoint;
        switch (mode) {
            case RESET -> resetCamera();
            case KEEP_TRANSFORM -> updateViewpoint(Player.getTime());
        }
    }

    public static void setTrackingMode(boolean _tracking) {
        if (tracking == _tracking)
            return;
        tracking = _tracking;
        refreshCamera();
    }

    public static void timeChanged(JHVTime time) {
        Position previous = mainViewpoint;
        if (!tracking)
            updateViewpoint(time);
        // ImageLayers.displaySynced coalesces by viewpoint identity, so each time step needs a fresh reference.
        if (mainViewpoint == previous)
            mainViewpoint = new Position(mainViewpoint.time, mainViewpoint.distance, mainViewpoint.lon, mainViewpoint.lat);
    }

    public static void refreshCamera() {
        updateViewpoint(Player.getTime());
        render();
    }

    private static void updateViewpoint(JHVTime time) {
        mainViewpoint = viewpointUpdate.update(time);
        Display.getCamera().updateViewpoint(mainViewpoint);
    }

    public static void resetCamera() {
        Display.resetViewportZoom();
        mainViewpoint = viewpointUpdate.update(Player.getTime());
        Camera camera = Display.getCamera();
        camera.reset();
        camera.fit(ImageLayers.getLargestPhysicalHeight(), mainViewpoint);
        render();
    }

    public static void zoomFit() {
        Display.resetViewportZoom();
        Display.getCamera().fit(ImageLayers.getLargestPhysicalHeight(), GLRenderer.getDisplayedViewpoint());
        render();
    }

    public static void zoomMiniToFit() {
        Display.getMiniCamera().fit(ImageLayers.getLargestPhysicalHeight(), miniViewpoint);
    }

    public static void zoomToFovAnnotation(double centerX, double centerY, double halfSize) {
        Display.resetViewportZoom();
        Camera camera = Display.getCamera();
        camera.setTranslation(-centerX, -centerY);
        camera.resetDragRotation();
        camera.setWidth(2 * halfSize, GLRenderer.getDisplayedViewpoint());
    }

    public static void zoomIn() {
        zoomViewports(-Camera.ZOOM_MULTIPLIER_BUTTON);
        render();
    }

    public static void zoomOut() {
        zoomViewports(+Camera.ZOOM_MULTIPLIER_BUTTON);
        display();
    }

    public static void zoomViewports(double wr) {
        for (Viewport viewport : Display.getViewports())
            zoomViewport(viewport, wr);
    }

    public static void zoomViewport(Viewport vp, double wr) {
        vp.zoom = Display.getCamera().clampZoom(vp.zoom * Camera.zoomFactor(wr));
    }

    public static void zoomOneToOne() {
        if (!Display.getMapMode().supportsOneToOne())
            return;
        ImageData imageData = Layers.getActiveImageLayer().getImageData();
        if (imageData != null) {
            Viewport vp = Display.getActiveViewport();
            Position viewpoint = GLRenderer.getDisplayedViewpoint();
            double cameraWidth = vp.height * imagePixelSize(imageData.metaData(), vp, viewpoint);
            Display.resetViewportZoom();
            Display.getCamera().setWidth(cameraWidth, viewpoint);
        }
        render();
    }

    // Image pixel size in camera-width units (solar radii in Orthographic, map-height fraction in projected modes).
    private static double imagePixelSize(MetaData metaData, Viewport vp, Position viewpoint) {
        ImageGeometry geometry = metaData.getGeometry();
        return switch (Display.getMapMode()) {
            case Orthographic -> geometry.pixelSizeY;
            case HPC -> ImageLayers.getHpcBounds(metaData, viewpoint).height
                    / (geometry.grid.height() * ImageLayers.getHpcHeight(viewpoint, vp.aspect));
            case Latitudinal -> {
                double scale = geometry.wcs.projection.isSurfaceMap() ? 1 : 2;
                yield scale * Math.max(geometry.pixelSizeY / Math.PI, geometry.pixelSizeX * vp.aspect / (2 * Math.PI));
            }
            case RadialWarp -> Math.max(geometry.pixelSizeX, geometry.pixelSizeY) * 0.5
                    * MapScale.maxBoxCoxRadialSlope(ImageLayers.getLargestRadialSize(viewpoint), Display.getWarpLambda());
            case RectWarp -> Math.max(geometry.pixelSizeX, geometry.pixelSizeY)
                    * Math.max(MapScale.maxBoxCoxRadialSlope(ImageLayers.getLargestRadialSize(viewpoint), Display.getWarpLambda()),
                            vp.aspect / (2 * Math.PI));
        };
    }

    public static void resetViewAxis() {
        if (Display.getCamera().resetDragRotationAxis(getViewpointUpdate().dragAxis()))
            display();
    }

    public static void rotateView90(String axis) {
        if (axis == null)
            return;

        switch (axis.toUpperCase()) {
            case "X" -> rotateView(Quat.X90);
            case "Y" -> rotateView(Quat.Y90);
            case "Z" -> rotateView(Quat.Z90);
            default -> Log.warn("Ignoring invalid rotate view axis value: " + axis);
        }
    }

    private static void rotateView(Quat rotation) {
        if (Display.getCamera().rotateDragRotation(rotation))
            display();
    }

    // A magnification greater than one enlarges the scene, independently of wheel acceleration.
    public static void magnifyView(int x, int y, double magnification) {
        if (!Double.isFinite(magnification) || magnification <= 0 || magnification == 1)
            return;

        Viewport vp = Display.setActiveViewport(x, y);
        Camera camera = Display.getCamera();
        if (Display.getSeparateViewportZoom()) {
            vp.zoom = camera.clampZoom(vp.zoom / magnification);
        } else {
            for (Viewport viewport : Display.getViewports())
                viewport.zoom = camera.clampZoom(viewport.zoom / magnification);
        }
        if (magnification > 1)
            render();
        else
            display();
    }

    // Rolls the view by an angle in radians, counterclockwise positive.
    public static void rollView(double angle) {
        if (!Double.isFinite(angle) || angle == 0)
            return;
        rotateView(Quat.createAxisZ(angle));
    }

    public static JSONObject cameraToJson() {
        return Display.getCamera().toJson(Display.getActiveViewport().zoom);
    }

    public static void cameraFromJson(JSONObject json) {
        Display.resetViewportZoom();
        Display.getCamera().fromJson(json, mainViewpoint);
    }

    private DisplayController() {}
}
