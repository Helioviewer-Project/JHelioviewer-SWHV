package org.helioviewer.jhv.layers.filters;

import java.awt.FlowLayout;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.image.ImageDisplaySettings;
import org.helioviewer.jhv.layers.ImageLayer;

public final class DifferencePanel {

    private DifferencePanel() {}

    public static FilterDetails create(ImageLayer layer) {
        JPanel modePanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        // The gap a slider leaves below itself, so the next row starts as the others do.
        modePanel.setBorder(BorderFactory.createEmptyBorder(0, 0, 6, 0));
        ImageDisplaySettings settings = layer.getDisplaySettings();
        ButtonGroup modeGroup = new ButtonGroup();
        for (ImageDisplaySettings.DifferenceMode mode : ImageDisplaySettings.DifferenceMode.values()) {
            JRadioButton item = new JRadioButton(mode.toString());
            if (mode == settings.getDifferenceMode())
                item.setSelected(true);
            item.addActionListener(e -> {
                settings.setDifferenceMode(mode);
                DisplayController.display();
            });
            modeGroup.add(item);
            modePanel.add(item);
        }

        return new FilterRow(new JLabel("Difference"), modePanel, null);
    }

}
