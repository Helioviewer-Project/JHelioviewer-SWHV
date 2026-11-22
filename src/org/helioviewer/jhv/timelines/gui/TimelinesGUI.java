package org.helioviewer.jhv.timelines.gui;

import org.helioviewer.jhv.gui.component.MainContentPanel;
import org.helioviewer.jhv.layers.selector.LayersPanel;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.band.BandReaderHapi;
import org.helioviewer.jhv.timelines.chart.PlotPanel;

public final class TimelinesGUI implements Timelines.Listener {

    private final TimelinePanel panel = new TimelinePanel();
    private final PlotPanel plot;

    private final LayersPanel layersPanel;
    private final MainContentPanel mainContentPanel;

    public TimelinesGUI(LayersPanel _layersPanel, MainContentPanel _mainContentPanel) {
        layersPanel = _layersPanel;
        mainContentPanel = _mainContentPanel;
        plot = new PlotPanel(size -> mainContentPanel.setTimelinesSize(size));
        Timelines.setListener(this);
    }

    public void install() {
        layersPanel.setTimelines(panel);
        mainContentPanel.setTimelinesPanel(plot);
        plot.applySize();
    }

    public void uninstall() {
        TimelineDialog.hideDialog();
        mainContentPanel.setTimelinesPanel(null);
        layersPanel.setTimelines(null);
    }

    @Override
    public void catalogLoaded(BandReaderHapi.CatalogData catalogData) {
        TimelineDialog.getInstance().setCatalogs(catalogData.datasets());
        panel.setPredefinedGroups(catalogData.predefinedGroups());
    }

}
