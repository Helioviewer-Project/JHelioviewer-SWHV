package org.helioviewer.jhv.layers;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.io.APIRequest;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.math.Region;
import org.helioviewer.jhv.metadata.MetaData;
import org.helioviewer.jhv.movie.ExportMovie;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.thread.UiTimer;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.wcs.ImageBounds;
import org.helioviewer.jhv.wcs.ImageGeometry;

public final class ImageLayers {

    public static boolean decode(Position viewpoint) {
        boolean recording = ExportMovie.isRecording(); // the finest level, whatever the display needs
        boolean priority = !Player.isPlaying();
        boolean decoded = false;
        for (ImageLayer layer : Layers.getImageLayers()) {
            int idx = layer.isVisibleIdx();
            if (idx != -1) {
                MetaData metaData = layer.frames().valueAt(layer.frames().current()).metaData();
                double magnification = recording ? Double.POSITIVE_INFINITY : DisplayController.getMagnification(metaData, Display.getViewport(idx), viewpoint);
                layer.decode(viewpoint, magnification, priority);
                decoded = true;
            }
        }
        return decoded;
    }

    public static double getLargestPhysicalHeight() {
        double size = 0;
        for (ImageLayer layer : Layers.getImageLayers()) {
            if (!layer.isEnabled())
                continue;
            ImageGeometry geometry = layer.getMetaData().getGeometry();
            // Surface maps are rendered on the unit sphere, including partial maps.
            size = Math.max(size, geometry.wcs.projection.isSurfaceMap() ? 2 : geometry.bounds.height);
        }
        return size;
    }

    public static double getLargestRadialSize(Position viewpoint) {
        double size = 0;
        for (ImageLayer layer : Layers.getImageLayers()) {
            if (!layer.isEnabled())
                continue;
            MetaData metaData = layer.getMetaData();
            ImageGeometry geometry = metaData.getGeometry();
            double distance = geometry.tracingViewpoint(viewpoint, metaData.getViewpoint()).distance;
            size = Math.max(size, ImageBounds.radial(geometry, distance));
        }
        return size;
    }

    // Height in degrees of the HPC map, centered on the Sun and holding every image.
    public static double getHpcHeight(Position viewpoint, double aspect) {
        double halfHeight = 0;
        for (ImageLayer layer : Layers.getImageLayers()) {
            if (!layer.isEnabled())
                continue;
            Region bounds = getHpcBounds(layer.getMetaData(), viewpoint);
            double x = Math.max(Math.abs(bounds.llx), Math.abs(bounds.urx));
            double y = Math.max(Math.abs(bounds.lly), Math.abs(bounds.ury));
            halfHeight = Math.max(halfHeight, Math.max(y, x / aspect));
        }
        return halfHeight > 0 ? 2 * halfHeight : 10 * Math.max(1, 1 / aspect);
    }

    public static Region getHpcBounds(MetaData metaData, Position viewpoint) {
        ImageGeometry geometry = metaData.getGeometry();
        return ImageBounds.hpc(geometry, geometry.tracingViewpoint(viewpoint, metaData.getViewpoint()).distance);
    }

    static void displaySynced(Position viewpoint) { // coalesce layers
        if (isSynced(viewpoint))
            DisplayController.display(viewpoint);
    }

    // No visible layer shows an image of another viewpoint.
    public static boolean isSynced(Position viewpoint) {
        for (ImageLayer layer : Layers.getImageLayers()) {
            if (layer.isVisibleIdx() == -1)
                continue;
            ImageData data = layer.getImageData();
            if (data != null && viewpoint != data.viewpoint() /* deliberate on reference */)
                return false;
        }
        return true;
    }

    public static void arrangeMultiView() {
        int viewport = 0;
        for (ImageLayer layer : Layers.getImageLayers()) {
            if (layer.isEnabled())
                layer.setVisible(Display.multiview ? viewport++ : 0);
            else
                layer.setVisible(-1);
        }
        Display.reshapeAll();
        Display.syncScreenView();
        DisplayController.render();
        Layers.fireImageLayersArranged();
    }

    @Nullable
    static ImageLayer getImageLayerInViewport(int idx) {
        for (ImageLayer layer : Layers.getImageLayers()) {
            if (layer.isVisible(idx))
                return layer;
        }
        return null;
    }

    // Reloads every remote layer with the requested interval and sampling.
    public static void syncLayersSpan() {
        ImageRequestSettings settings = ImageRequestSettings.instance();
        for (ImageLayer layer : Layers.getImageLayers())
            layer.reload(settings.start(), settings.requestEnd(), settings.cadence());
    }

    // Takes the interval first: the timeline lock and a layer's own range sync through here.
    public static void syncLayersSpan(long start, long end) {
        ImageRequestSettings.instance().setInterval(start, end);
        syncLayersSpan();
    }

    private static boolean diffRotationMode;

    public static boolean getDiffRotationMode() {
        return diffRotationMode;
    }

    public static void setDiffRotationMode(boolean b) {
        diffRotationMode = b;
    }

    private static final UiTimer refreshTimer = new UiTimer(15 * (int) TimeUtils.MINUTE_IN_MILLIS, ImageLayers::refreshLayersSpan);

    public static boolean getRefreshMode() {
        return refreshTimer.isRunning();
    }

    public static void setRefreshMode(boolean b) {
        if (b)
            refreshTimer.start();
        else
            refreshTimer.stop();
    }

    public static void refreshLayersSpan() {
        long now = System.currentTimeMillis();
        for (ImageLayer layer : Layers.getImageLayers()) {
            APIRequest req = layer.getAPIRequest();
            if (req != null)
                layer.load(req.endingAt(now));
        }
    }

    private ImageLayers() {}
}
