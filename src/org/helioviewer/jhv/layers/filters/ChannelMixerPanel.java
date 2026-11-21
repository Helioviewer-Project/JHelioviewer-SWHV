package org.helioviewer.jhv.layers.filters;

import java.awt.FlowLayout;
import java.awt.event.ActionListener;

import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JPanel;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.image.ImageDisplaySettings;
import org.helioviewer.jhv.layers.ImageLayer;

public final class ChannelMixerPanel {

    private ChannelMixerPanel() {}

    // The red, green and blue toggles, a line under the color table they belong to.
    public static JPanel create(ImageLayer layer) {
        JPanel boxPanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        // The checkbox square sits 1 px further in than the color box border; this puts them on one line.
        boxPanel.setBorder(BorderFactory.createEmptyBorder(0, -1, 0, 0));
        ImageDisplaySettings settings = layer.getDisplaySettings();
        JCheckBox redCheckBox = new JCheckBox("Red", settings.getRed());
        redCheckBox.setToolTipText("Toggle red channel");
        boxPanel.add(redCheckBox);

        JCheckBox greenCheckBox = new JCheckBox("Green", settings.getGreen());
        greenCheckBox.setToolTipText("Toggle green channel");
        boxPanel.add(greenCheckBox);

        JCheckBox blueCheckBox = new JCheckBox("Blue", settings.getBlue());
        blueCheckBox.setToolTipText("Toggle blue channel");
        boxPanel.add(blueCheckBox);

        ActionListener listener = e -> {
            settings.setColor(redCheckBox.isSelected() ? 1 : 0,
                    greenCheckBox.isSelected() ? 1 : 0,
                    blueCheckBox.isSelected() ? 1 : 0);
            DisplayController.display();
        };
        redCheckBox.addActionListener(listener);
        greenCheckBox.addActionListener(listener);
        blueCheckBox.addActionListener(listener);
        return boxPanel;
    }

}
