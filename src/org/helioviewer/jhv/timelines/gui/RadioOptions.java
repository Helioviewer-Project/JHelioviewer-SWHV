package org.helioviewer.jhv.timelines.gui;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.component.LUTComboBox;
import org.helioviewer.jhv.io.APIRequest;
import org.helioviewer.jhv.io.DataSources;
import org.helioviewer.jhv.timelines.radio.RadioData;

@SuppressWarnings("serial")
final class RadioOptions extends JPanel {

    RadioOptions(RadioData radio) {
        LUTComboBox lutCombo = new LUTComboBox();
        lutCombo.setSelectedItem(radio.getLUT().name());
        lutCombo.addActionListener(e -> radio.setLUT(lutCombo.getLUT()));

        JButton availabilityBtn = new JButton("Available data");
        availabilityBtn.addActionListener(e -> DesktopIntegration.openURL(DataSources.getServer("ROB").availabilityURL() +
                "ID=" + APIRequest.CallistoID));

        // The Color box at full width, the button below it at the right.
        setLayout(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1;
        c.weighty = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        add(lutCombo, c);
        c.gridy = 1;
        c.fill = GridBagConstraints.NONE;
        c.anchor = GridBagConstraints.LINE_END;
        add(availabilityBtn, c);
    }

}
