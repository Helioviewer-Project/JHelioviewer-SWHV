package org.helioviewer.jhv.layers.filters;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.function.BiConsumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.DoubleSupplier;

import javax.swing.JLabel;
import javax.swing.JPanel;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.component.JHVSlider;
import org.helioviewer.jhv.gui.component.PositionAngleKnob;
import org.helioviewer.jhv.gui.component.SliderValueLabel;
import org.helioviewer.jhv.image.ImageDisplaySettings;
import org.helioviewer.jhv.layers.ImageLayer;

public final class SliderFilterPanel {

    private SliderFilterPanel() {
    }

    public static FilterDetails blend(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return create("Blend ", 0, 1, settings.getBlend(), 100, SliderFilterPanel::formatPercent, settings::setBlend);
    }

    public static FilterDetails deltaCROTA(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return create("δCROTA", ImageDisplaySettings.MIN_DCROTA, ImageDisplaySettings.MAX_DCROTA, settings.getDeltaCROTA(), 10,
                SliderFilterPanel::formatDegree, settings::setDeltaCROTA);
    }

    public static FilterDetails deltaCRVAL1(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return create("δCRVAL1", ImageDisplaySettings.MIN_DCRVAL, ImageDisplaySettings.MAX_DCRVAL, settings.getDeltaCRVAL1(), 1,
                SliderFilterPanel::formatArcsec, settings::setDeltaCRVAL1);
    }

    public static FilterDetails deltaCRVAL2(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return create("δCRVAL2", ImageDisplaySettings.MIN_DCRVAL, ImageDisplaySettings.MAX_DCRVAL, settings.getDeltaCRVAL2(), 1,
                SliderFilterPanel::formatArcsec, settings::setDeltaCRVAL2);
    }

    public static FilterDetails opacity(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return create("Opacity ", 0, 1, settings.getOpacity(), 100, SliderFilterPanel::formatPercent, settings::setOpacity);
    }

    public static FilterDetails sharpen(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return create("Sharpen ", -1, 1, settings.getSharpen(), 100, SliderFilterPanel::formatPercent, settings::setSharpen);
    }

    public static FilterDetails sector(ImageLayer layer) {
        ImageDisplaySettings settings = layer.getDisplaySettings();
        return sector(settings::getSectorPositionAngle, settings::getSectorWidth, (positionAngle, width) -> {
            settings.setSector(positionAngle, width);
            DisplayController.display();
        });
    }

    // A position angle knob and a width slider over one sector.
    public static FilterDetails sector(DoubleSupplier positionAngle, DoubleSupplier width, BiConsumer<Double, Double> setSector) {
        PositionAngleKnob knob = new PositionAngleKnob(positionAngle.getAsDouble(), value -> setSector.accept(value, width.getAsDouble()));
        JHVSlider slider = new JHVSlider(0, 360, width.getAsDouble(), 1);
        // The row gives the width, as for the FITS sliders.
        slider.setPreferredSize(new Dimension(100, slider.getPreferredSize().height));
        slider.setToolTipText("Width");
        JLabel label = new SliderValueLabel(formatWholeDegree(slider.getDoubleValue()), slider, SliderFilterPanel::formatWholeDegree);
        slider.addChangeListener(e -> {
            double value = slider.getDoubleValue();
            setSector.accept(positionAngle.getAsDouble(), value);
            label.setText(formatWholeDegree(value));
        });
        JPanel widthPanel = new JPanel(new BorderLayout());
        widthPanel.add(slider, BorderLayout.PAGE_START);
        JPanel row = new JPanel(new BorderLayout(4, 0));
        row.add(knob, BorderLayout.LINE_START);
        row.add(widthPanel, BorderLayout.CENTER);
        // The readout keeps its widest width, so the caption before it stays put.
        JPanel value = new JPanel(new BorderLayout());
        value.add(new JLabel("Width "), BorderLayout.LINE_START);
        value.add(label, BorderLayout.LINE_END);
        return new FilterRow(new JLabel("Sector"), row, value);
    }

    private static String formatWholeDegree(double value) {
        return String.format("%.0f°", value);
    }

    private static String formatDegree(double value) {
        return String.format("%.1f°", value);
    }

    private static String formatArcsec(double value) {
        return String.format("%.0f″", value);
    }

    private static String formatPercent(double value) {
        return String.format("%.0f%%", value * 100);
    }

    // value changes in steps of 1/scale
    private static FilterDetails create(
            String titleText,
            double min, double max, double initial, int scale,
            DoubleFunction<String> formatter,
            DoubleConsumer onValueChange) {
        JLabel title = new JLabel(titleText, JLabel.RIGHT);
        JHVSlider slider = new JHVSlider(min, max, initial, scale);
        slider.setPreferredSize(new Dimension(100, slider.getPreferredSize().height));
        JLabel label = new SliderValueLabel(formatter.apply(slider.getDoubleValue()), slider, step -> formatter.apply(step / (double) scale));
        slider.addChangeListener(e -> {
            double value = slider.getDoubleValue();
            onValueChange.accept(value);
            label.setText(formatter.apply(value));
            DisplayController.display();
        });
        return new FilterRow(title, slider, label);
    }

}
