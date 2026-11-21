package org.helioviewer.jhv.layers.selector;

import javax.swing.BorderFactory;
import javax.swing.GroupLayout;

import org.helioviewer.jhv.gui.component.FormPanel;
import org.helioviewer.jhv.gui.component.JHVSlider;
import org.helioviewer.jhv.layers.MiniviewLayer;

@SuppressWarnings("serial")
final class MiniviewLayerOptions extends FormPanel {

    MiniviewLayerOptions(MiniviewLayer layer) {
        super(GroupLayout.Alignment.LEADING);
        setBorder(BorderFactory.createEmptyBorder(2, 2, 0, 2));

        JHVSlider slider = new JHVSlider(MiniviewLayer.MIN_SCALE, MiniviewLayer.MAX_SCALE, layer.getScale());
        slider.addChangeListener(e -> layer.setScale(slider.getValue()));
        addWideSliderRow("Size", slider, step -> step + "%");
    }

}
