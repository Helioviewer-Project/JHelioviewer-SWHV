package org.helioviewer.jhv.gui.component;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.function.IntFunction;

import javax.swing.GroupLayout;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.LayoutStyle;

// Labels beside their controls, rows stacked without gaps: right-aligned in dialogs, left-aligned in Inspector cards.
@SuppressWarnings({"serial", "this-escape"})
public class FormPanel extends JPanel {

    private final GroupLayout layout = new GroupLayout(this);
    private final GroupLayout.ParallelGroup labels;
    private final GroupLayout.ParallelGroup controls = layout.createParallelGroup(GroupLayout.Alignment.LEADING);
    private final GroupLayout.SequentialGroup rows = layout.createSequentialGroup();
    private final GroupLayout.ParallelGroup wide = layout.createParallelGroup(GroupLayout.Alignment.LEADING);

    public FormPanel() {
        this(GroupLayout.Alignment.TRAILING);
    }

    public FormPanel(GroupLayout.Alignment labelAlignment) {
        labels = layout.createParallelGroup(labelAlignment);
        setLayout(layout);
        layout.setHorizontalGroup(wide.addGroup(layout.createSequentialGroup()
                .addGroup(labels)
                .addPreferredGap(LayoutStyle.ComponentPlacement.RELATED)
                .addGroup(controls)));
        layout.setVerticalGroup(rows);
    }

    // The controls of a row share its width up to the right edge.
    public final void addRow(String label, JComponent... row) {
        GroupLayout.ParallelGroup line = layout.createParallelGroup(GroupLayout.Alignment.BASELINE);
        if (!label.isEmpty()) {
            JLabel name = new JLabel(label);
            labels.addComponent(name);
            line.addComponent(name);
        }
        if (row.length == 1)
            controls.addComponent(row[0], GroupLayout.DEFAULT_SIZE, GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE);
        else {
            GroupLayout.SequentialGroup across = layout.createSequentialGroup();
            for (int i = 0; i < row.length; i++) {
                if (i > 0)
                    across.addPreferredGap(LayoutStyle.ComponentPlacement.RELATED);
                across.addComponent(row[i]);
            }
            controls.addGroup(across);
        }
        for (JComponent control : row)
            line.addComponent(control);
        rows.addGroup(line);
    }

    // A row too wide for the columns: the name on its own line, the control below it at full width.
    public final void addWideRow(String label, JComponent control) {
        if (!label.isEmpty()) {
            JLabel name = new JLabel(label);
            wide.addComponent(name);
            rows.addComponent(name);
        }
        wide.addComponent(control, GroupLayout.DEFAULT_SIZE, GroupLayout.DEFAULT_SIZE, Short.MAX_VALUE);
        rows.addComponent(control);
    }

    public final void addWideSliderRow(String label, JHVSlider slider, IntFunction<String> formatter) {
        slider.setPreferredSize(new Dimension(100, slider.getPreferredSize().height));
        SliderValueLabel value = new SliderValueLabel(formatter.apply(slider.getValue()), slider, formatter);
        slider.addChangeListener(e -> value.setText(formatter.apply(slider.getValue())));
        JPanel heading = new JPanel(new BorderLayout());
        heading.add(new JLabel(label), BorderLayout.LINE_START);
        heading.add(value, BorderLayout.LINE_END);
        addWideRow("", heading);
        addWideRow("", slider);
    }

}
