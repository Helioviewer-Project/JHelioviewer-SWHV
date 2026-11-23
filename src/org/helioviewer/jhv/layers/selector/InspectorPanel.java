package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.HashSet;

import javax.annotation.Nullable;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.CollapsiblePane;
import org.helioviewer.jhv.gui.dialog.MetaDataDialog;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;

import com.jidesoft.swing.JideButton;

// Right pane content: one card with the options of the Layers pane's selection.
@SuppressWarnings("serial")
final class InspectorPanel extends JPanel implements Layers.Listener {

    private final JPanel body = new JPanel(new BorderLayout());
    private final CollapsiblePane card = new CollapsiblePane("", body, true, true);
    private final JideButton metaButton = new JideButton(Buttons.info);
    // Image, overlay and timeline layers whose card the user collapsed.
    private final HashSet<Object> collapsedLayers = new HashSet<>();
    @Nullable
    private Object shown;

    InspectorPanel() {
        super(new GridBagLayout());
        card.setVisible(false);
        metaButton.setToolTipText("Metadata");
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

    // A row without options has no card.
    void showSelection(@Nullable LayersSection.Selection selection) {
        Component panel = selection == null ? null : selection.options();
        if (panel != null) {
            ComponentUtils.setEnabled(panel, selection.enabled());
            card.setTitle(selection.title(), selection.row() instanceof TimelineLayer);
        }
        setContent(body, panel);
        shown = panel == null ? null : selection.row();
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
    }

    @Override
    public void nameUpdated(Layer layer) {
        if (layer == shown)
            card.setTitle(layer.getName());
    }

}
