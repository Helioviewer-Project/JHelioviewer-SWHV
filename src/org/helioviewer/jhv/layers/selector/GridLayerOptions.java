package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.GroupLayout;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;

import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.gui.component.FormPanel;
import org.helioviewer.jhv.gui.component.JHVSlider;
import org.helioviewer.jhv.layers.GridLayer;

@SuppressWarnings("serial")
final class GridLayerOptions extends FormPanel {

    GridLayerOptions(GridLayer layer) {
        super(GroupLayout.Alignment.LEADING);
        setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));

        JCheckBox radial = new JCheckBox("Radial", layer.isShowRadial());
        radial.addActionListener(e -> layer.setShowRadial(radial.isSelected()));
        JPanel typeHeading = new JPanel(new BorderLayout());
        typeHeading.add(new JLabel("Type"), BorderLayout.LINE_START);
        typeHeading.add(radial, BorderLayout.LINE_END);
        addWideRow("", typeHeading);
        addWideRow("", createGridTypeBox(layer));
        addGridSpacingSlider("Longitude spacing", layer.getLonStep(), layer::setLonStep);
        addGridSpacingSlider("Latitude spacing", layer.getLatStep(), layer::setLatStep);
        addWideRow("Color", createColorBox(layer));
        addWideSliderRow("Line width", createLineWidthSlider(layer), step -> String.format("%.1f×", step / 10.));
        addWideSliderRow("Line opacity", createOpacitySlider(layer.getGridAlpha(), layer::setGridAlpha), step -> step + "%");
        addWideSliderRow("Label opacity", createOpacitySlider(layer.getLabelAlpha(), layer::setLabelAlpha), step -> step + "%");
        addWideSliderRow("Label size", createLabelSizeSlider(layer), Integer::toString);
        addWideSliderRow("Ring label angle", createLabelAngleSlider(layer), step -> step + "°");
        JCheckBox axis = new JCheckBox("Solar axis", layer.isShowAxis());
        axis.addActionListener(e -> layer.setShowAxis(axis.isSelected()));
        JPanel axisRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        axisRow.add(axis);
        addWideRow("", axisRow);
    }

    private static JComboBox<Colors> createColorBox(GridLayer layer) {
        JComboBox<Colors> comboBox = new JComboBox<>(Colors.values());
        comboBox.setSelectedItem(layer.getGridColor());
        comboBox.setRenderer(new ColorRenderer());
        comboBox.addActionListener(e -> {
            Colors color = (Colors) Objects.requireNonNull(comboBox.getSelectedItem());
            layer.setGridColor(color);
        });
        return comboBox;
    }

    private static JHVSlider createOpacitySlider(double initialValue, DoubleConsumer valueSetter) {
        JHVSlider slider = new JHVSlider(0, 1, initialValue, 100);
        slider.addChangeListener(e -> valueSetter.accept(slider.getDoubleValue()));
        return slider;
    }

    private static JHVSlider createLineWidthSlider(GridLayer layer) {
        JHVSlider slider = new JHVSlider(GridLayer.GRID_LINE_SCALE_MIN, GridLayer.GRID_LINE_SCALE_MAX, layer.getGridLineScale(), 10);
        slider.addChangeListener(e -> layer.setGridLineScale(slider.getDoubleValue()));
        return slider;
    }

    private static JHVSlider createLabelSizeSlider(GridLayer layer) {
        JHVSlider slider = new JHVSlider(GridLayer.GRID_LABEL_SIZE_MIN, GridLayer.GRID_LABEL_SIZE_MAX, layer.getGridLabelSize(), 1);
        slider.addChangeListener(e -> layer.setGridLabelSize(slider.getDoubleValue()));
        return slider;
    }

    private static JHVSlider createLabelAngleSlider(GridLayer layer) {
        JHVSlider slider = new JHVSlider(GridLayer.GRID_LABEL_ANGLE_MIN, GridLayer.GRID_LABEL_ANGLE_MAX, layer.getGridLabelAngle(), 1);
        slider.addChangeListener(e -> layer.setGridLabelAngle(slider.getDoubleValue()));
        return slider;
    }

    private static JComboBox<GridType> createGridTypeBox(GridLayer layer) {
        JComboBox<GridType> comboBox = new JComboBox<>(GridType.values());
        comboBox.setSelectedItem(Display.gridType);
        comboBox.addActionListener(e -> {
            GridType gridType = (GridType) Objects.requireNonNull(comboBox.getSelectedItem());
            layer.setGridType(gridType);
        });
        return comboBox;
    }

    private void addGridSpacingSlider(String label, int initialValue, IntConsumer valueSetter) {
        int step = GridLayer.GRID_STEP;
        JHVSlider slider = new JHVSlider(GridLayer.GRID_STEP_MIN / step, GridLayer.GRID_STEP_MAX / step, initialValue / step);
        slider.addChangeListener(e -> valueSetter.accept(slider.getValue() * step));
        addWideSliderRow(label, slider, value -> value * step + "°");
    }

    private static final class ColorIcon implements Icon {

        private static final int WIDTH = 24;
        private static final int HEIGHT = 12;

        private final Colors color;

        private ColorIcon(Colors _color) {
            color = _color;
        }

        @Override
        public int getIconWidth() {
            return WIDTH;
        }

        @Override
        public int getIconHeight() {
            return HEIGHT;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            g.setColor(color.awtColor());
            g.fillRect(x, y, WIDTH, HEIGHT);
            g.setColor(Color.DARK_GRAY);
            g.drawRect(x, y, WIDTH - 1, HEIGHT - 1);
        }
    }

    private static final class ColorRenderer extends DefaultListCellRenderer {

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
            JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof Colors color) {
                label.setIcon(new ColorIcon(color));
                label.setText(color.toString());
            }
            return label;
        }
    }

}
