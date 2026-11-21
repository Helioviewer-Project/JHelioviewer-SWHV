package org.helioviewer.jhv.plugins.swek;

import java.util.Map;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import org.helioviewer.jhv.event.SWEKConfig;
import org.helioviewer.jhv.event.SWEKSession;
import org.helioviewer.jhv.event.sources.HEKHandler;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.selector.LayersPanel;
import org.helioviewer.jhv.plugins.Plugin;
import org.helioviewer.jhv.plugins.swek.swing.SWEKSwingUI;
import org.helioviewer.jhv.timelines.TimelineLayers;

import org.json.JSONObject;

public class SWEKPlugin extends Plugin implements Layers.Listener {

    private final Supplier<LayersPanel> sidebar;
    private SWEKLayer layer;
    private EventTimelineLayer etl;
    private SWEKSession session;
    private SWEKSwingUI ui;

    public SWEKPlugin(Supplier<LayersPanel> _sidebar) {
        super("events", "SWEKPlugin", "Events", "Visualize space weather relevant events");
        sidebar = _sidebar;
    }

    @Override
    protected void install() {
        session = new SWEKSession(SWEKConfig.load(Map.of("HEK", new HEKHandler())));
        SWEKIconImages.load(session.catalog().getGroups());
        layer = new SWEKLayer(session);
        layer.setEnabled(true);
        Layers.add(layer);
        Layers.addListener(this);
        etl = new EventTimelineLayer(session);
        TimelineLayers.add(etl);
    }

    @Override
    protected void uninstall() {
        Layers.removeListener(this);
        TimelineLayers.remove(etl);
        etl = null;
        if (layer != null) {
            layer.detach();
            Layers.remove(layer);
        }
        layer = null;
        if (session != null)
            session.close();
        session = null;
    }

    @Override
    protected void installGUI() {
        ui = new SWEKSwingUI(session, etl, sidebar.get());
        etl.setUi(ui);
        bindLayer();
        ui.install(layer);
    }

    @Override
    protected void uninstallGUI() {
        if (etl != null)
            etl.setUi(null);
        if (layer != null)
            layer.setUi(null);
        if (ui != null)
            ui.close();
        ui = null;
    }

    public SWEKLayer restoreLayer(JSONObject data) {
        if (session == null)
            throw new IllegalStateException("SWEK plugin is inactive");
        SWEKLayer restored = new SWEKLayer(session, data);
        if (layer != null)
            layer.detach();
        layer = restored;
        bindLayer();
        return restored;
    }

    @Nullable
    public EventTimelineLayer getTimelineLayer() {
        return etl;
    }

    @Override
    public void layersCleared() {
        if (layer != null && !Layers.getLayers().contains(layer))
            layer = null;
        if (ui != null)
            ui.setCanvas(layer);
    }

    @Override
    public void layerRemoved(int row, Layer removed) {
        if (removed == layer) {
            layer = null;
            if (ui != null)
                ui.setCanvas(null);
        }
    }

    private void bindLayer() {
        if (layer != null)
            layer.setUi(ui);
    }

}
