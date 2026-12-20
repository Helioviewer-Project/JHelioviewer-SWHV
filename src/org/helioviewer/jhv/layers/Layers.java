package org.helioviewer.jhv.layers;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.io.APIRequest;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeUtils;

@SuppressWarnings("unchecked")
public final class Layers {

    public interface Listener {
        default void layerAdded(Layer layer) {}

        default void layerRemoved(Layer layer) {}

        default void layersCleared() {}

        default void imageLayersReordered() {}

        default void nameUpdated(Layer layer) {}

        default void layerUpdated(Layer layer) {}

        // A layer's visibility or options changed; visibility also updates its row in the Layers list.
        default void layerOptionsChanged(Layer layer) {}

        default void downloadChanged(Layer layer) {}

        // Image layers were enabled, disabled, reordered, added or removed.
        default void imageLayersArranged() {}
    }

    private static final ArrayList<Listener> listeners = new ArrayList<>();
    // The Layers pane shows the timestamp of image and model layers.
    private static Consumer<Layer> timeListener = _ -> {};
    // Frames of the master arrived or settled; the slider's completion colors are stale.
    private static Runnable completionListener = () -> {};

    private static final ImageLayer nullImageLayer = new ImageLayer(placeholderFrames(ImageRequestSettings.instance()));
    private static ImageLayer activeLayer = nullImageLayer;

    static {
        ImageRequestSettings.instance().addListener(new ImageRequestSettings.Listener() {
            @Override
            public void intervalChanged(long start, long end) {
                requestSettingsChanged();
            }

            @Override
            public void samplingChanged(ImageRequestSettings.Sampling sampling) {
                requestSettingsChanged();
            }
        });
    }

    // The frames a request would bring, at most APIRequest.MAX_FRAMES; All uses the default cadence.
    private static Frames placeholderFrames(ImageRequestSettings settings) {
        long start = settings.start();
        long end = settings.requestEnd();
        int cadence = switch (settings.sampling()) {
            case ImageRequestSettings.TimeStep step -> step.seconds();
            case ImageRequestSettings.All ignored -> TimeUtils.defaultCadence(start, end);
            case ImageRequestSettings.FrameCount count -> (int) Math.ceilDiv(end - start, 1000L * Math.max(1, count.frames() - 1));
        };
        int minCadence = (int) Math.ceilDiv(end - start, 1000L * (APIRequest.MAX_FRAMES - 1));
        return Frames.synthetic(start, end, Math.max(cadence, minCadence));
    }

    private static void requestSettingsChanged() {
        nullImageLayer.setFrames(placeholderFrames(ImageRequestSettings.instance()));
        // Replacing the placeholder timeline also needs a full Movie resync when it is active.
        if (activeLayer == nullImageLayer)
            Player.resetToMaster();
    }

    @Nonnull
    public static ImageLayer getActiveImageLayer() {
        return activeLayer;
    }

    public static void setActiveImageLayer(@Nullable ImageLayer layer) {
        ImageLayer previous = activeLayer;
        activeLayer = layer == null ? nullImageLayer : layer;
        Player.resetToMaster();
        // The master is shown in the rows of both layers.
        if (previous != activeLayer) {
            fireLayerUpdated(previous);
            fireLayerUpdated(activeLayer);
        }
    }

    // A source replacement can preserve the current view and playback time.
    static void imageLayerLoaded(ImageLayer layer, boolean firstLoad, boolean preserveSettings) {
        if (firstLoad)
            layer.setEnabled(true);
        if (!preserveSettings)
            DisplayController.zoomMiniToFit();
        if (!preserveSettings && (firstLoad || activeLayer == layer)) {
            setActiveImageLayer(layer);
        } else if (activeLayer == layer) {
            Player.refreshMaster();
        } else {
            layer.frames().select(Player.getTime());
            DisplayController.render();
        }
        fireLayerUpdated(layer);
    }

    private static int imageLayersCount;
    private static final ArrayList<Layer> layers = new ArrayList<>();
    private static final List<Layer> layersView = Collections.unmodifiableList(layers);
    private static final ArrayList<Layer> newLayers = new ArrayList<>();
    private static final ArrayList<Layer> removedLayers = new ArrayList<>();

    private static ViewpointLayer viewpointLayer;
    private static MiniviewLayer miniviewLayer;
    private static ConnectionLayer connectionLayer;

    // Layer constructors have side effects, so keep constructors here and build layers only when used.
    private static final LinkedHashMap<Class<? extends Layer>, Supplier<? extends Layer>> DEFAULT_LAYERS = new LinkedHashMap<>();

    static {
        DEFAULT_LAYERS.put(ViewpointLayer.class, () -> new ViewpointLayer(null));
        DEFAULT_LAYERS.put(ConnectionLayer.class, ConnectionLayer::new);
        DEFAULT_LAYERS.put(GridLayer.class, () -> new GridLayer(null));
        DEFAULT_LAYERS.put(FOVLayer.class, () -> new FOVLayer(null));
        DEFAULT_LAYERS.put(TimestampLayer.class, () -> new TimestampLayer(null));
        DEFAULT_LAYERS.put(MiniviewLayer.class, () -> new MiniviewLayer(null));
        DEFAULT_LAYERS.put(SWEKLayer.class, () -> new SWEKLayer(null));
        DEFAULT_LAYERS.put(PfssLayer.class, () -> new PfssLayer(null));

        DEFAULT_LAYERS.values().forEach(supplier -> add(supplier.get()));
    }

    public static ViewpointLayer getViewpointLayer() {
        return viewpointLayer;
    }

    public static MiniviewLayer getMiniviewLayer() {
        return miniviewLayer;
    }

    public static ConnectionLayer getConnectionLayer() {
        return connectionLayer;
    }

    public static void add(Layer layer) {
        if (layer instanceof ImageLayer) {
            layers.add(imageLayersCount++, layer);
        } else {
            layers.add(layer);
        }
        newLayers.add(layer);
        cacheLayer(layer);

        listeners.forEach(listener -> listener.layerAdded(layer));
        DisplayController.display(); // e.g., a loaded model
    }

    private static void cacheLayer(Layer layer) {
        if (layer instanceof ViewpointLayer vl)
            viewpointLayer = vl;
        else if (layer instanceof MiniviewLayer ml)
            miniviewLayer = ml;
        else if (layer instanceof ConnectionLayer cl)
            connectionLayer = cl;
    }

    public static void remove(Layer layer) {
        int row = layers.indexOf(layer);
        if (row < 0)
            return;

        layers.remove(row);
        if (layer instanceof ImageLayer) {
            imageLayersCount--;
            ImageLayers.arrangeMultiView();
            DisplayController.zoomMiniToFit();
        }
        detach(layer);

        listeners.forEach(listener -> listener.layerRemoved(layer));
        // After the removal is known, so the promotion's update refers to the remaining rows.
        if (layer == activeLayer) {
            setActiveImageLayer(imageLayersCount == 0 ? null : (ImageLayer) layers.get(imageLayersCount - 1));
        }
        DisplayController.display();
    }

    private static void detach(Layer layer) {
        layer.detach();
        if (!newLayers.remove(layer))
            removedLayers.add(layer);
    }

    public static void prerender() {
        disposeRemovedLayers();
        initLayers();
        forEachImageLayer(ImageLayer::prerender);
    }

    public static void render(MapView mv, Viewport vp) {
        layers.forEach(layer -> layer.render(mv, vp));
    }

    public static void renderScale(MapView mv, Viewport vp) {
        layers.forEach(layer -> layer.renderScale(mv, vp));
    }

    public static void renderFloat(MapView mv, Viewport vp) {
        layers.forEach(layer -> layer.renderFloat(mv, vp));
    }

    public static void renderFullFloat(Viewport vp) {
        layers.forEach(layer -> layer.renderFullFloat(vp));
    }

    private static void initLayers() {
        newLayers.forEach(Layer::init);
        newLayers.clear();
    }

    private static void disposeRemovedLayers() {
        removedLayers.forEach(Layer::dispose);
        removedLayers.clear();
    }

    public static void reorderImageLayer(int fromIndex, int toIndex) {
        if (toIndex > layers.size()) {
            return;
        }
        Layer toMove = layers.get(fromIndex);
        if (!(toMove instanceof ImageLayer)) {
            return;
        }

        int target = Math.clamp(toIndex, 0, imageLayersCount);
        if (fromIndex < target)
            target--; // adjust insertion index after removal
        if (fromIndex == target)
            return;

        layers.remove(fromIndex);
        layers.add(target, toMove);
        ImageLayers.arrangeMultiView();
        listeners.forEach(Listener::imageLayersReordered);
    }

    static void fireTimeUpdated(Layer layer) {
        timeListener.accept(layer);
    }

    static void fireNameUpdated(Layer layer) {
        listeners.forEach(listener -> listener.nameUpdated(layer));
    }

    static void fireLayerUpdated(Layer layer) {
        listeners.forEach(listener -> listener.layerUpdated(layer));
    }

    static void fireOptionsChanged(Layer layer) {
        listeners.forEach(listener -> listener.layerOptionsChanged(layer));
    }

    static void fireDownloadChanged(Layer layer) {
        listeners.forEach(listener -> listener.downloadChanged(layer));
    }

    static void fireCompletionUpdated(ImageLayer layer) {
        if (layer == activeLayer)
            completionListener.run();
    }

    static void fireImageLayersArranged() {
        listeners.forEach(Listener::imageLayersArranged);
    }

    public static void addListener(Listener listener) {
        if (!listeners.contains(listener))
            listeners.add(listener);
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public static void setTimeListener(Consumer<Layer> listener) {
        timeListener = listener;
    }

    public static void setCompletionListener(Runnable listener) {
        completionListener = listener;
    }

    public static void dispose() {
        disposeRemovedLayers();
        for (Layer layer : layers) {
            if (!newLayers.contains(layer))
                layer.dispose();
        }
        newLayers.clear();
        newLayers.addAll(layers);
    }

    public static void forEachImageLayer(Consumer<? super ImageLayer> action) {
        for (int i = 0; i < imageLayersCount; i++)
            action.accept((ImageLayer) layers.get(i));
    }

    public static void setImageLayersNearestFrame(JHVTime dateTime) {
        if (activeLayer == nullImageLayer)
            nullImageLayer.frames().select(dateTime);
        forEachImageLayer(layer -> layer.frames().select(dateTime));
    }

    public static List<ImageLayer> getImageLayers() {
        return Collections.unmodifiableList((List<ImageLayer>) (Object) layers.subList(0, imageLayersCount));
    }

    public static List<Layer> getLayers() {
        return layersView;
    }

    private static ArrayList<Layer> normalizeRestoreList(Collection<Layer> restoredLayers) {
        Map<Class<? extends Layer>, Layer> restoredDefaults = new HashMap<>();
        ArrayList<Layer> normalized = new ArrayList<>();
        ArrayList<Layer> restoredOtherLayers = new ArrayList<>();

        for (Layer layer : restoredLayers) {
            if (layer instanceof ImageLayer) {
                normalized.add(layer);
            } else if (DEFAULT_LAYERS.containsKey(layer.getClass())) {
                restoredDefaults.putIfAbsent(layer.getClass(), layer);
            } else {
                restoredOtherLayers.add(layer);
            }
        }

        for (Map.Entry<Class<? extends Layer>, Supplier<? extends Layer>> entry : DEFAULT_LAYERS.entrySet()) {
            Layer layer = restoredDefaults.get(entry.getKey());
            normalized.add(layer == null ? entry.getValue().get() : layer);
        }
        normalized.addAll(restoredOtherLayers);
        return normalized;
    }

    public static void restore(Map<Layer, Boolean> restoredLayers) {
        imageLayersCount = 0;
        layers.forEach(Layers::detach);
        layers.clear();
        setActiveImageLayer(null);

        ArrayList<Layer> normalizedLayers = normalizeRestoreList(restoredLayers.keySet());

        newLayers.addAll(normalizedLayers);
        layers.addAll(normalizedLayers);

        for (Layer layer : normalizedLayers) {
            if (layer instanceof ImageLayer)
                imageLayersCount++;
            cacheLayer(layer);
        }
        for (Layer layer : normalizedLayers) {
            Boolean enabled = restoredLayers.get(layer);
            if (enabled != null)
                layer.setEnabled(enabled);
        }

        listeners.forEach(Listener::layersCleared);
        ImageLayers.arrangeMultiView();
        DisplayController.zoomMiniToFit();
    }

    private Layers() {}
}
