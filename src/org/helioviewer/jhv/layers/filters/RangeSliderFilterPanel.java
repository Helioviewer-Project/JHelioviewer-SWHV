package org.helioviewer.jhv.layers.filters;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.function.DoubleFunction;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.component.JHVRangeSlider;
import org.helioviewer.jhv.gui.component.SliderValueLabel;
import org.helioviewer.jhv.image.ImageDisplaySettings;
import org.helioviewer.jhv.layers.ImageLayer;

public final class RangeSliderFilterPanel {

    private RangeSliderFilterPanel() {
    }

    public static FilterDetails levels(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        double offset = settings.getBrightOffset();
        double scale = settings.getBrightScale();
        return create("Levels ", true, -1, 2, offset, offset + scale, 100,
                RangeSliderFilterPanel::formatPercent, RangeSliderFilterPanel::formatPercent,
                (low, high) -> settings.setBrightness(low, high - low));
    }

    public static FilterDetails mask(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        double maximum = ImageDisplaySettings.MAX_MASK; // top of the range means unbounded
        double outer = Double.isFinite(settings.getOuterMask()) ? settings.getOuterMask() : maximum;
        return create("Mask ", false, 0, maximum, settings.getInnerMask(), outer, 100,
                low -> String.format("%.2f", low), high -> high == maximum ? "∞ R☉" : formatRadius(high),
                (low, high) -> settings.setMask(low, high == maximum ? Double.POSITIVE_INFINITY : high));
    }

    public static FilterDetails slit(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return create("Slit ", false, 0, 1, settings.getSlitLeft(), settings.getSlitRight(), 100,
                RangeSliderFilterPanel::formatPercent, RangeSliderFilterPanel::formatPercent,
                settings::setSlit);
    }

    // values change in steps of 1/scale
    private static FilterDetails create(
            String titleText, boolean alignHighRight,
            double min, double max, double initialLow, double initialHigh, int scale,
            DoubleFunction<String> formatLow, DoubleFunction<String> formatHigh,
            RangeConsumer onValueChange) {
        JLabel title = new JLabel(titleText, JLabel.RIGHT);
        JHVRangeSlider slider = new JHVRangeSlider(min, max, initialLow, initialHigh, scale);
        // The row gives the width, as for the FITS sliders.
        slider.setPreferredSize(new Dimension(100, slider.getPreferredSize().height));
        // Fixed widths on both sides keep the dash in place as the values change.
        JLabel lowLabel = new SliderValueLabel(formatLow.apply(slider.getLowDouble()), slider, step -> formatLow.apply(step / (double) scale));
        JLabel highLabel = new SliderValueLabel(formatHigh.apply(slider.getHighDouble()), slider, step -> formatHigh.apply(step / (double) scale));
        highLabel.setHorizontalAlignment(alignHighRight ? JLabel.RIGHT : JLabel.LEFT);
        JLabel dash = new JLabel("–");
        if (alignHighRight)
            dash.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
        JPanel values = new JPanel(new BorderLayout(alignHighRight ? 0 : 4, 0));
        values.add(lowLabel, BorderLayout.LINE_START);
        values.add(dash, BorderLayout.CENTER);
        values.add(highLabel, BorderLayout.LINE_END);
        slider.addChangeListener(e -> {
            double low = slider.getLowDouble();
            double high = slider.getHighDouble();
            onValueChange.accept(low, high);
            lowLabel.setText(formatLow.apply(low));
            highLabel.setText(formatHigh.apply(high));
            DisplayController.display();
        });
        return new FilterRow(title, slider, values);
    }

    private static String formatPercent(double value) {
        return String.format("%.0f%%", value * 100);
    }

    private static String formatRadius(double value) {
        return String.format("%.2f R☉", value);
    }

    @FunctionalInterface
    private interface RangeConsumer {
        void accept(double low, double high);
    }

}
