package org.helioviewer.jhv.gui.component;

import java.awt.Dimension;
import java.util.function.IntFunction;

import javax.swing.JLabel;
import javax.swing.JSlider;

// Reserve the widest readout over the slider's complete discrete range.
@SuppressWarnings("serial")
public final class SliderValueLabel extends JLabel {

    public SliderValueLabel(String text, JSlider slider, IntFunction<String> formatter) {
        super(text, JLabel.RIGHT);
        JLabel measure = new JLabel();
        measure.setFont(getFont());
        int width = 0;
        for (int step = slider.getMinimum(); step <= slider.getMaximum(); step++) {
            measure.setText(formatter.apply(step));
            width = Math.max(width, measure.getPreferredSize().width);
        }
        Dimension size = new Dimension(width, getPreferredSize().height);
        setPreferredSize(size);
        setMinimumSize(size);
    }

}
