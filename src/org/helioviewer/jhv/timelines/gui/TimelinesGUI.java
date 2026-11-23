package org.helioviewer.jhv.timelines.gui;

import org.helioviewer.jhv.gui.component.MainContentPanel;
import org.helioviewer.jhv.layers.selector.LayersPanel;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.band.BandReaderHapi;
import org.helioviewer.jhv.timelines.chart.PlotPanel;

public final class TimelinesGUI implements Timelines.Listener {

    private final TimelinePanel panel = new TimelinePanel();

    private final LayersPanel layersPanel;
    private final MainContentPanel mainContentPanel;

    public TimelinesGUI(LayersPanel _layersPanel, MainContentPanel _mainContentPanel) {
        layersPanel = _layersPanel;
        mainContentPanel = _mainContentPanel;
        layersPanel.setTimelines(panel, new TimelineActions.NewLayer());
        mainContentPanel.setTimelinesPanel(new PlotPanel(mainContentPanel::setTimelinesSize));
        Timelines.setListener(this);
    }

    public void setVisible(boolean visible) {
        if (!visible)
            TimelineDialog.hideDialog();
        mainContentPanel.setTimelinesVisible(visible);
        layersPanel.setTimelinesVisible(visible);
    }

    @Override
    public void catalogLoaded(BandReaderHapi.CatalogData catalogData) {
        TimelineDialog.getInstance().setCatalogs(catalogData.datasets());
        panel.setPredefinedGroups(catalogData.predefinedGroups());
    }

}
