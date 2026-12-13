package org.helioviewer.jhv.layers.selector;

import java.awt.Color;
import java.awt.Dimension;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.GroupLayout;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.FormPanel;
import org.helioviewer.jhv.gui.component.JHVSpinner;
import org.helioviewer.jhv.gui.component.TerminatedFormatterFactory;
import org.helioviewer.jhv.layers.FOVLayer;
import org.helioviewer.jhv.layers.fov.FOVInstrument;
import org.helioviewer.jhv.layers.fov.FOVPlatform;

// One group per platform: its name, the offset that moves all its instruments, then the instruments.
@SuppressWarnings("serial")
final class FOVLayerOptions extends FormPanel {

    FOVLayerOptions(FOVLayer layer) {
        setBorder(BorderFactory.createEmptyBorder(2, 2, 1, 2));
        int gap = 0;
        for (FOVPlatform platform : layer.getCatalog().platforms()) {
            addWideRow("", createPlatformGroup(platform, gap));
            gap = 4;
        }
    }

    // Two columns, each an offset above half of the instruments; the right column ends at the right edge.
    private static JComponent createPlatformGroup(FOVPlatform platform, int gap) {
        JLabel name = new JLabel(platform.toString());
        name.setFont(UIGlobals.uiFontBold);
        // Letter stems on the box edges below.
        name.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        JLabel labelX = new JLabel("δx");
        JLabel labelY = new JLabel("δy");

        JHVSpinner spinnerX = createSpinner(platform.getCenterX());
        spinnerX.addChangeListener(e -> platform.setCenterX((Double) spinnerX.getValue()));
        JHVSpinner spinnerY = createSpinner(platform.getCenterY());
        spinnerY.addChangeListener(e -> platform.setCenterY((Double) spinnerY.getValue()));

        JPanel group = new JPanel();
        GroupLayout layout = new GroupLayout(group);
        group.setLayout(layout);

        GroupLayout.ParallelGroup left = layout.createParallelGroup(GroupLayout.Alignment.CENTER)
                .addComponent(labelX)
                .addComponent(spinnerX, GroupLayout.DEFAULT_SIZE, GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE);
        GroupLayout.ParallelGroup right = layout.createParallelGroup(GroupLayout.Alignment.CENTER)
                .addComponent(labelY)
                .addComponent(spinnerY, GroupLayout.DEFAULT_SIZE, GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE);
        GroupLayout.SequentialGroup rows = layout.createSequentialGroup()
                .addComponent(name)
                .addGroup(layout.createParallelGroup().addComponent(labelX).addComponent(labelY))
                .addGroup(layout.createParallelGroup().addComponent(spinnerX).addComponent(spinnerY));

        List<FOVInstrument> instruments = platform.instruments();
        for (int i = 0; i < instruments.size(); i += 2) {
            GroupLayout.ParallelGroup row = layout.createParallelGroup();
            JCheckBox leftBox = createInstrumentBox(platform, instruments.get(i));
            left.addComponent(leftBox, GroupLayout.DEFAULT_SIZE, GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE);
            row.addComponent(leftBox);
            if (i + 1 < instruments.size()) {
                JCheckBox rightBox = createInstrumentBox(platform, instruments.get(i + 1));
                right.addComponent(rightBox, GroupLayout.DEFAULT_SIZE, GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE);
                row.addComponent(rightBox);
            }
            rows.addGroup(row);
        }

        layout.setHorizontalGroup(layout.createParallelGroup()
                .addComponent(name)
                .addGroup(layout.createSequentialGroup().addGroup(left).addGap(2).addGroup(right)));
        layout.setVerticalGroup(rows);

        // The bar has the color the platform's outlines are drawn with.
        byte[] c = platform.getColor();
        group.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createEmptyBorder(gap, 0, 0, 0),
                BorderFactory.createCompoundBorder(
                        BorderFactory.createMatteBorder(0, 3, 0, 0, new Color(c[0] & 0xff, c[1] & 0xff, c[2] & 0xff)),
                        BorderFactory.createEmptyBorder(0, 4, 0, 0))));
        return group;
    }

    private static JCheckBox createInstrumentBox(FOVPlatform platform, FOVInstrument instrument) {
        JCheckBox checkBox = new JCheckBox(instrument.toString(), platform.isEnabled(instrument));
        checkBox.addActionListener(e -> platform.setEnabled(instrument, checkBox.isSelected()));
        return checkBox;
    }

    private static JHVSpinner createSpinner(double value) {
        JHVSpinner spinner = new JHVSpinner(value, FOVPlatform.MIN_CENTER_ARCMIN, FOVPlatform.MAX_CENTER_ARCMIN, 0.1);
        JFormattedTextField field = ((JHVSpinner.DefaultEditor) spinner.getEditor()).getTextField();
        String format = "%.2f";
        String unit = "′";
        field.setFormatterFactory(new TerminatedFormatterFactory(format, unit, FOVPlatform.MIN_CENTER_ARCMIN, FOVPlatform.MAX_CENTER_ARCMIN));
        String minText = String.format(format, FOVPlatform.MIN_CENTER_ARCMIN) + unit;
        Dimension size = field.getPreferredSize();
        size.width = field.getFontMetrics(field.getFont()).stringWidth(minText) + 1;
        field.setColumns(0);
        field.setPreferredSize(size);
        return spinner;
    }

}
