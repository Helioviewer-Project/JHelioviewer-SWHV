package org.helioviewer.jhv.layers.swek.swing;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JPanel;

import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.timelines.EventTimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;

// Inspector card of the Events overlay.
@SuppressWarnings("serial")
public final class SWEKLayerOptions extends JPanel {

    public SWEKLayerOptions(SWEKLayer layer) {
        super(new BorderLayout());
        JCheckBox images = new JCheckBox("Images", layer.isImages());
        images.addActionListener(e -> layer.setImages(images.isSelected()));
        JCheckBox icons = new JCheckBox("Icons", layer.isIcons());
        icons.addActionListener(e -> layer.setIcons(icons.isSelected()));
        JCheckBox timelines = new JCheckBox("Timelines", EventTimelineLayer.INSTANCE.isEnabled());
        timelines.addActionListener(e -> TimelineLayers.setEnabled(EventTimelineLayer.INSTANCE, timelines.isSelected()));

        JPanel imagesRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        imagesRow.add(images);
        imagesRow.add(icons);
        JPanel checks = new JPanel(new GridLayout(0, 1));
        checks.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        checks.add(imagesRow);
        checks.add(timelines);
        setBorder(BorderFactory.createEmptyBorder(0, 0, 1, 0));
        add(checks, BorderLayout.PAGE_START);
        add(new SWEKTreePane(), BorderLayout.CENTER);
    }

}
