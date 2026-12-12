package org.helioviewer.jhv.timelines.gui;

import org.helioviewer.jhv.layers.selector.LayersPanel;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.band.BandReaderHapi;
import org.helioviewer.jhv.timelines.chart.PlotControls;

public final class TimelinesGUI implements Timelines.Listener {

    private final TimelinePanel panel = new TimelinePanel();

    private final LayersPanel layersPanel;
    private final PlotControls plot;

    public TimelinesGUI(LayersPanel _layersPanel, PlotControls _plot) {
        layersPanel = _layersPanel;
        plot = _plot;
        layersPanel.setTimelines(panel, new TimelineActions.NewLayer());
        Timelines.setListener(this);
    }

    public void setVisible(boolean visible) {
        if (!visible)
            TimelineDialog.hideDialog();
        plot.setVisible(visible);
        layersPanel.setTimelinesVisible(visible);
    }

    @Override
    public void catalogLoaded(BandReaderHapi.CatalogData catalogData) {
        TimelineDialog.getInstance().setCatalogs(catalogData.datasets());
        panel.setPredefinedGroups(catalogData.predefinedGroups());
    }

}
