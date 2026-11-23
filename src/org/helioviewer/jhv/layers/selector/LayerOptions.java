package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.util.IdentityHashMap;

import javax.annotation.Nullable;

import org.helioviewer.jhv.layers.ConnectionLayer;
import org.helioviewer.jhv.layers.FOVLayer;
import org.helioviewer.jhv.layers.GridLayer;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.MiniviewLayer;
import org.helioviewer.jhv.layers.PfssLayer;
import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.layers.TimestampLayer;
import org.helioviewer.jhv.layers.swek.swing.SWEKLayerOptions;

// Options panels per layer, created on demand and dropped with the layer.
final class LayerOptions {

    private final IdentityHashMap<Layer, Component> panels = new IdentityHashMap<>();

    @Nullable
    Component getOptionsPanel(Layer layer) {
        return panels.computeIfAbsent(layer, LayerOptions::createOptionsPanel);
    }

    @Nullable
    private static Component createOptionsPanel(Layer layer) {
        return switch (layer) {
            case ConnectionLayer connection -> new ConnectionLayerOptions(connection);
            case FOVLayer fov -> new FOVLayerOptions(fov);
            case GridLayer grid -> new GridLayerOptions(grid);
            case ImageLayer image -> new ImageLayerOptions(image);
            case MiniviewLayer miniview -> new MiniviewLayerOptions(miniview);
            case PfssLayer pfss -> new PfssLayerOptions(pfss);
            case SWEKLayer swek -> new SWEKLayerOptions(swek);
            case TimestampLayer timestamp -> new TimestampLayerOptions(timestamp);
            default -> null;
        };
    }

    void layerRemoved(Layer layer) {
        panels.remove(layer);
    }

    void layersCleared() {
        panels.clear();
    }

    void layerUpdated(Layer layer) {
        if (layer instanceof ImageLayer imageLayer && panels.get(layer) instanceof ImageLayerOptions panel)
            panel.refresh(imageLayer);
    }

}
