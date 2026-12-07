package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.Insets;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.SamplingPanel;
import org.helioviewer.jhv.gui.dialog.TextDialog;
import org.helioviewer.jhv.gui.time.TimeSelectorPanel;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptions;

import com.jidesoft.swing.JideButton;

// Top of the Layers pane: the request time and sampling, then the viewpoint options.
@SuppressWarnings("serial")
final class TimeViewpointPanel extends JPanel implements Layers.Listener {

    private final JPanel viewpointBody = new JPanel(new BorderLayout());
    private ViewpointLayerOptionsPanel viewpointOptions;

    TimeViewpointPanel() {
        super(new BorderLayout());
        JPanel time = new JPanel(new BorderLayout());
        time.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        time.add(createTimeSelector(), BorderLayout.CENTER);

        viewpointBody.setBorder(BorderFactory.createEmptyBorder(0, 2, 2, 2));
        refreshViewpoint();
        JideButton info = new JideButton(Buttons.sectionInfo);
        info.setToolTipText("Show viewpoint info");
        // The glyph over the section + buttons.
        info.setMargin(new Insets(0, 0, 0, 0));
        info.addActionListener(e -> new TextDialog("Viewpoint Options Information", ViewpointLayerOptions.EXPLANATION, false).showDialog());
        // Labeled like Sampling.
        JLabel label = new JLabel("Viewpoint");
        label.setBorder(BorderFactory.createEmptyBorder(0, 3, 0, 0));
        JPanel viewpointHeader = new JPanel(new BorderLayout());
        viewpointHeader.add(label, BorderLayout.CENTER);
        viewpointHeader.add(info, BorderLayout.LINE_END);
        JPanel viewpoint = new JPanel(new BorderLayout());
        viewpoint.add(viewpointHeader, BorderLayout.PAGE_START);
        viewpoint.add(viewpointBody, BorderLayout.CENTER);

        add(time, BorderLayout.PAGE_START);
        add(viewpoint, BorderLayout.CENTER);
        Layers.addListener(this);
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

    @Override
    public void layersCleared() {
        refreshViewpoint();
    }

    @Override
    public void layerUpdated(Layer layer) {
        if (layer == Layers.getViewpointLayer())
            viewpointOptions.refreshMode();
    }

}
