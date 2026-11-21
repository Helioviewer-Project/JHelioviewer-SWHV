package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.HashSet;

import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.UIManager;
import javax.swing.border.Border;

import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.CollapsiblePane;
import org.helioviewer.jhv.gui.component.SamplingPanel;
import org.helioviewer.jhv.gui.dialog.MetaDataDialog;
import org.helioviewer.jhv.gui.dialog.TextDialog;
import org.helioviewer.jhv.gui.time.TimeSelectorPanel;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;

import com.jidesoft.swing.JideButton;

// Right pane content: the time and viewpoint card, then one card with the options of the Layers pane's selection.
@SuppressWarnings("serial")
final class InspectorPanel extends JPanel implements Layers.Listener {

    private static final String explanation = """
            <b>Observer</b>: view from the active image observer.
            <b>Observer at 1au</b>: view from the active observer, but at 1au fixed distance.
            <b>Location</b>: view from selected object.
            <b>Heliosphere</b>: view onto the solar equatorial plane.

            If "Follow movie time" is unchecked, the viewpoint time runs across the interval above while the movie plays.""";

    private final JPanel viewpointBody = new JPanel(new BorderLayout());
    private ViewpointLayerOptionsPanel viewpointOptions;
    private final JPanel plotBody = new JPanel(new BorderLayout());
    private final CollapsiblePane plotCard = new CollapsiblePane("Timelines", plotBody, true, true);
    private final JPanel body = new JPanel(new BorderLayout());
    private final CollapsiblePane card = new CollapsiblePane("", body, true, true);
    private final JideButton metaButton = new JideButton(Buttons.info);
    // Image, overlay and timeline layers whose card the user collapsed.
    private final HashSet<Object> collapsedLayers = new HashSet<>();
    @Nullable
    private Object shown;

    InspectorPanel() {
        super(new GridBagLayout());
        refreshViewpoint();
        Border separator = BorderFactory.createMatteBorder(1, 0, 0, 0, UIManager.getColor("Separator.foreground"));
        JPanel timeAndViewpoint = new JPanel(new BorderLayout());
        timeAndViewpoint.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        timeAndViewpoint.add(createTimeSelector(), BorderLayout.PAGE_START);
        timeAndViewpoint.add(viewpointBody, BorderLayout.CENTER);
        CollapsiblePane viewpointCard = new CollapsiblePane("Time & Viewpoint", timeAndViewpoint, true, true);
        JideButton info = new JideButton(Buttons.info);
        info.setToolTipText("Show viewpoint info");
        info.addActionListener(e -> new TextDialog("Viewpoint Options Information", explanation, false).showDialog());
        viewpointCard.addHeaderComponent(info);

        plotCard.setBorder(separator);
        plotCard.setVisible(false);
        card.setBorder(separator);
        card.setVisible(false);
        metaButton.setToolTipText("Show metadata of selected layer");
        metaButton.addActionListener(e -> {
            if (shown instanceof ImageLayer layer) {
                MetaDataDialog metaDialog = MetaDataDialog.getInstance();
                metaDialog.setMetaData(layer);
                metaDialog.showDialog();
            }
        });
        card.addHeaderComponent(metaButton);
        card.addPropertyChangeListener("expanded", e -> {
            if (shown == null)
                return;
            if (card.isExpanded())
                collapsedLayers.remove(shown);
            else
                collapsedLayers.add(shown);
        });
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridx = 0;
        c.weightx = 1;
        c.gridy = 0;
        add(viewpointCard, c);
        c.gridy = 1;
        add(plotCard, c);
        c.gridy = 2;
        add(card, c);
        Layers.addListener(this);
        TimelineLayers.addListener(new TimelineLayers.Listener() {
            @Override
            public void layerRemoved(int row, TimelineLayer layer) {
                collapsedLayers.remove(layer);
            }

            @Override
            public void layersReplaced() {
                collapsedLayers.removeIf(key -> key instanceof TimelineLayer layer && !TimelineLayers.get().contains(layer));
            }
        });
    }

    private static TimeSelectorPanel createTimeSelector() {
        // The selector edits the settings and shows what they accepted.
        ImageRequestSettings settings = ImageRequestSettings.instance();
        TimeSelectorPanel timeSelectorPanel = new TimeSelectorPanel();
        timeSelectorPanel.setTime(settings.start(), settings.end());
        timeSelectorPanel.addListener(settings::setInterval);
        settings.addListener(new ImageRequestSettings.Listener() {
            @Override
            public void intervalChanged(long start, long end) {
                timeSelectorPanel.setTime(start, end);
            }
        });
        GridBagConstraints samplingConstraints = new GridBagConstraints();
        samplingConstraints.gridy = 2;
        samplingConstraints.gridx = 0;
        samplingConstraints.fill = GridBagConstraints.HORIZONTAL;
        timeSelectorPanel.add(new SamplingPanel(), samplingConstraints);
        JButton syncButton = new JButton(Buttons.syncLayers);
        syncButton.setToolTipText("Apply the selected time range and sampling to all layers");
        syncButton.addActionListener(e -> ImageLayers.syncLayersSpan());
        samplingConstraints.gridy = 3;
        timeSelectorPanel.add(syncButton, samplingConstraints);
        return timeSelectorPanel;
    }

    private void refreshViewpoint() {
        viewpointBody.removeAll();
        viewpointOptions = new ViewpointLayerOptionsPanel(Layers.getViewpointLayer());
        viewpointBody.add(viewpointOptions, BorderLayout.CENTER);
        viewpointBody.revalidate();
        viewpointBody.repaint();
    }

    void showSelection(@Nullable LayersSection.Selection selection) {
        if (selection == null) {
            showPlot(null);
            showLayer(null, "", null);
        } else {
            showPlot(selection.plotOptions());
            showLayer(selection.row(), selection.title(), selection.options());
        }
    }

    private void showPlot(@Nullable JComponent plotOptions) {
        setContent(plotBody, plotOptions);
        plotCard.setVisible(plotOptions != null);
    }

    private void showLayer(@Nullable Object layer, String title, @Nullable Component panel) {
        if (panel != null)
            card.setTitle(title, layer instanceof TimelineLayer);
        setContent(body, panel);
        shown = panel == null ? null : layer;
        if (shown != null)
            card.setExpanded(!collapsedLayers.contains(shown));
        metaButton.setVisible(shown instanceof ImageLayer);
        card.setVisible(panel != null);
    }

    private static void setContent(JPanel host, @Nullable Component content) {
        Component current = host.getComponentCount() == 0 ? null : host.getComponent(0);
        if (current != content) {
            host.removeAll();
            if (content != null)
                host.add(content, BorderLayout.CENTER);
            host.revalidate();
            host.repaint();
        }
    }

    @Override
    public void layerRemoved(int index, Layer layer) {
        collapsedLayers.remove(layer);
    }

    @Override
    public void layersCleared() {
        collapsedLayers.clear();
        refreshViewpoint();
    }

    @Override
    public void layerUpdated(Layer layer) {
        if (layer == Layers.getViewpointLayer())
            viewpointOptions.refreshMode();
    }

    @Override
    public void nameUpdated(Layer layer) {
        if (layer == shown)
            card.setTitle(layer.getName());
    }

}
