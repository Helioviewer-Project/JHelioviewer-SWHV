package org.helioviewer.jhv.plugins.pfss;

import java.awt.BorderLayout;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.component.FormPanel;
import org.helioviewer.jhv.gui.component.JHVSlider;

@SuppressWarnings("serial")
class PfssLayerOptions extends FormPanel {

    PfssLayerOptions(PfssLayer layer) {
        setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));

        JHVSlider detail = new JHVSlider(0, PfssSettings.MAX_DETAIL, layer.getDetail());
        detail.addChangeListener(e -> layer.setDetail(detail.getValue()));
        addWideSliderRow("Detail", detail, Integer::toString);

        JHVSlider radius = new JHVSlider(1.1, PfssSettings.MAX_RADIUS, layer.getRadius(), 10);
        radius.addChangeListener(e -> layer.setRadius(radius.getDoubleValue()));
        addWideSliderRow("Radius", radius, step -> String.format("%.1f R☉", step / 10.));

        JCheckBox fixedColors = new JCheckBox("Fixed colors", layer.getFixedColor());
        fixedColors.addActionListener(e -> layer.setFixedColor(fixedColors.isSelected()));
        addWideRow("", fixedColors);

        JButton availabilityButton = new JButton("Available data");
        availabilityButton.setToolTipText("Click here to check the PFSS data availability");
        availabilityButton.addActionListener(e -> DesktopIntegration.openURL(PfssSettings.AVAILABILITY_URL));

        JPanel availability = new JPanel(new BorderLayout());
        availability.add(availabilityButton, BorderLayout.LINE_END);
        addWideRow("", availability);
    }

}
