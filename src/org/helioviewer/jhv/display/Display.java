package org.helioviewer.jhv.display;

import java.util.Arrays;

import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.layers.Layers;

public final class Display {

    private static MapMode mode = MapMode.Orthographic;
    public static boolean multiview = false;
    public static boolean whiteBackground = false;

    public static MapMode getMapMode() {
        return mode;
    }

    public static void setMapMode(MapMode _mode) {
        mode = _mode;
        camera = Camera.forMode(_mode);
        DisplayController.resetCamera();
    }

    private static GridType gridType = GridType.Viewpoint;

    public static GridType getGridType() {
        return gridType;
    }

    public static void setGridType(GridType _gridType) {
        gridType = _gridType;
    }

    private static double warpLambda = 0.0;

    public static double getWarpLambda() {
        return warpLambda;
    }

    public static void setWarpLambda(double lambda) {
        warpLambda = Math.clamp(lambda, -1, 1);
    }

    private static float renderPixelsPerPoint = 1;
    public static final double[] pixelScale = {1, 1};

    public static float getRenderPixelsPerPoint() {
        return renderPixelsPerPoint;
    }

    public static void setGLSize(int w, int h, float pixelsPerPoint) {
        renderPixelsPerPoint = pixelsPerPoint;
        fullViewport = new Viewport(-1, 0, 0, w, h, h);
        reshapeAll();
    }

    private static Camera camera = Camera.orthographic();

    public static Camera getCamera() {
        return camera;
    }

    private static Viewport[] viewports = {new Viewport(0, 0, 0, 100, 100, 100)};
    private static int activeViewport = 0;

    public static Viewport fullViewport = new Viewport(-1, 0, 0, 100, 100, 100);

    // Keeps the active viewport for a point outside all of them.
    public static Viewport setActiveViewport(int x, int y) {
        for (Viewport viewport : viewports) {
            if (viewport.contains(x, y)) {
                activeViewport = viewport.idx;
                break;
            }
        }
        return viewports[activeViewport];
    }

    public static Viewport getActiveViewport() {
        return viewports[activeViewport];
    }

    public static Viewport getViewport(int idx) {
        return viewports[idx];
    }

    public static Viewport[] getViewports() {
        return viewports;
    }

    public static void resetViewportZoom() {
        for (Viewport viewport : viewports)
            viewport.zoom = 1;
    }

    private static int countEnabledLayers() {
        int ct = 0;
        if (multiview) {
            for (ImageLayer layer : Layers.getImageLayers()) {
                if (layer.isEnabled()) {
                    ct++;
                    if (ct == DisplayLayout.MAX_VIEWPORTS)
                        break;
                }
            }
        }
        return ct;
    }

    public static void reshapeAll() {
        Viewport[] oldViewports = viewports;
        viewports = DisplayLayout.viewports(fullViewport.width, fullViewport.height, countEnabledLayers());
        activeViewport = Math.min(activeViewport, viewports.length - 1);
        if (separateViewportZoom) {
            int count = Math.min(oldViewports.length, viewports.length);
            for (int i = 0; i < count; i++)
                viewports[i].zoom = oldViewports[i].zoom;
        } else {
            double zoom = oldViewports[0].zoom;
            for (Viewport viewport : viewports)
                viewport.zoom = zoom;
        }
    }

    private static boolean separateViewportZoom = false;

    public static boolean getSeparateViewportZoom() {
        return separateViewportZoom;
    }

    public static void setSeparateViewportZoom(boolean separate) {
        separateViewportZoom = separate;
        if (!separateViewportZoom)
            resetViewportZoom();
    }

    private static boolean showCorona = true;

    public static void setShowCorona(boolean _showCorona) {
        showCorona = _showCorona;
    }

    public static boolean getShowCorona() {
        return showCorona;
    }

    // The view on screen; its scales are indexed by viewport. Must be initialized after the fields it reads.
    private static MapView screenView = createMapView(Sun.StartEarth);

    public static MapView getMapView() {
        return screenView;
    }

    public static Position getDisplayedViewpoint() {
        return screenView.viewpoint();
    }

    public static MapView setDisplayedViewpoint(Position viewpoint) {
        screenView = createMapView(viewpoint);
        return screenView;
    }

    public static void syncScreenView() {
        setDisplayedViewpoint(screenView.viewpoint());
    }

    // A view of the current state; does not replace the one on screen.
    public static MapView createMapView(Position viewpoint) {
        return MapView.create(camera, viewpoint, mode, gridType, createScales(viewpoint));
    }

    private static final Position MINI_VIEWPOINT = Position.toFixedDistance(Sun.StartEarth, Sun.MeanEarthDistance);
    private static final MapScale[] MINI_SCALES = {MapScale.ortho};

    // As wide as the tallest enabled image. The fixed distance keeps the field-of-view limit from reducing it for near observers.
    public static MapView createMiniView(Position viewpoint) {
        Camera miniCamera = Camera.orthographic();
        miniCamera.fit(ImageLayers.getLargestPhysicalHeight(), MINI_VIEWPOINT);
        return MapView.create(miniCamera, viewpoint, MapMode.Orthographic, GridType.Viewpoint, MINI_SCALES);
    }

    private static MapScale[] createScales(Position viewpoint) {
        return switch (mode) {
            case Orthographic -> createConstantScales(MapScale.ortho);
            case HPC -> createHpcScales(viewpoint);
            case Latitudinal -> createConstantScales(MapScale.lati);
            case RadialWarp, RectWarp ->
                    createConstantScales(MapScale.boxCoxRadial(ImageLayers.getLargestRadialSize(viewpoint), warpLambda));
        };
    }

    private static MapScale[] createHpcScales(Position viewpoint) {
        MapScale[] scales = new MapScale[viewports.length];
        for (Viewport vp : viewports) {
            double halfHeight = 0.5 * ImageLayers.getHpcHeight(viewpoint, vp.aspect);
            scales[vp.idx] = MapScale.hpc(halfHeight * vp.aspect, halfHeight);
        }
        return scales;
    }

    private static MapScale[] createConstantScales(MapScale scale) {
        MapScale[] scales = new MapScale[viewports.length];
        Arrays.fill(scales, scale);
        return scales;
    }

    private Display() {}
}
