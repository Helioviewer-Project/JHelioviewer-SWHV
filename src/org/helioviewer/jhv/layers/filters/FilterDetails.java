package org.helioviewer.jhv.layers.filters;

import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.Insets;

import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

public interface FilterDetails {

    Component getFirst();

    Component getSecond();

    @Nullable
    Component getThird();

    // A control line at full width without a name line of its own.
    static void addControlLine(JPanel panel, GridBagConstraints c, Component control) {
        c.gridx = 0;
        c.gridwidth = 2;
        c.anchor = GridBagConstraints.CENTER;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(control, c);
        c.gridy++;
    }

    static void addRow(JPanel panel, GridBagConstraints c, FilterDetails details) {
        addRow(panel, c, details.getFirst(), details.getSecond(), details.getThird());
    }

    // The name and optional value on one line, then the full-width control.
    static void addRow(JPanel panel, GridBagConstraints c, Component name, Component control, @Nullable Component value) {
        int nameLine = c.gridy;
        c.weighty = 1;

        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 1;
        c.anchor = GridBagConstraints.LINE_START;
        c.fill = GridBagConstraints.NONE;
        // Letter stems on the box edges below.
        if (name instanceof JLabel label)
            label.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        panel.add(name, c);

        c.gridy = nameLine + 1;
        addControlLine(panel, c, control);

        if (value != null) {
            c.gridy = nameLine;
            c.gridx = 1;
            c.gridwidth = 1;
            c.weightx = 0;
            c.anchor = GridBagConstraints.LINE_END;
            c.fill = GridBagConstraints.NONE;
            // Readouts, not buttons, end at the box edges below.
            Insets insets = c.insets;
            if (value instanceof JLabel || value instanceof JPanel)
                c.insets = new Insets(0, 0, 0, 2);
            panel.add(value, c);
            c.insets = insets;
        }
        c.gridy = nameLine + 2;
    }

}
