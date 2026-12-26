package org.helioviewer.jhv.gui.time;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.ComponentOrientation;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.List;

import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JTextField;

import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.io.TimeSelector;
import org.helioviewer.jhv.time.TimeListener;

import com.jidesoft.swing.JideButton;
import com.jidesoft.swing.JideSplitButton;

@SuppressWarnings("serial")
public final class TimeSelectorPanel extends JPanel {

    // Shifts the interval by the step picked in its menu.
    @SuppressWarnings("serial")
    private final class ShiftButton extends JideSplitButton {

        private int unit;

        ShiftButton(String icon, int sign, String direction) {
            super(icon);
            setRequestFocusEnabled(true); // a click commits the typed time
            ButtonGroup group = new ButtonGroup();
            for (int i = 0; i < TimeSelector.SHIFT_UNITS.length; i++) {
                int index = i;
                String name = TimeSelector.SHIFT_UNITS[i];
                String tip = "Shift " + direction + " one " + name.toLowerCase();
                JRadioButtonMenuItem item = new JRadioButtonMenuItem(name, index == unit);
                item.addActionListener(e -> {
                    unit = index;
                    setToolTipText(tip);
                });
                if (index == unit)
                    setToolTipText(tip);
                group.add(item);
                add(item);
            }
            addActionListener(e -> {
                selector.shift(sign, unit);
                sync();
            });
        }

    }

    private final TimeSelector selector;
    private final ArrayList<TimeListener.Selection> listeners = new ArrayList<>();
    private final TimeField startField = new TimeField("Start", this::timeChanged);
    private final TimeField endField = new TimeField("End", this::timeChanged);
    private final JComboBox<String> modeCombo = new JComboBox<>(TimeSelector.MODES);
    private final JComboBox<TimeSelector.Range> rangeCombo = new JComboBox<>();
    private final JTextField rangeStart = new JTextField();
    private final JTextField rangeEnd = new JTextField();
    private final JideButton prevButton = new JideButton(Buttons.earlier);
    private final JideButton nextButton = new JideButton(Buttons.later);
    private final ShiftButton backButton = new ShiftButton(Buttons.earlier, -1, "back");
    private final ShiftButton foreButton = new ShiftButton(Buttons.later, 1, "forward");
    // One of the two shows; the hidden one adds no height.
    private final JPanel intervalPanel = new JPanel(new GridBagLayout());
    private final JPanel rangePanel = new JPanel(new GridBagLayout());
    private List<TimeSelector.Range> shownRanges = List.of();
    private boolean syncing;

    public TimeSelectorPanel() {
        selector = new TimeSelector(this::onTimeSelectionChanged, this::sync);
        build();
    }

    public TimeSelectorPanel(TimeSelector _selector) {
        selector = _selector;
        build();
    }

    private void build() {
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.gridx = 0;
        c.gridy = 0;
        intervalPanel.add(startField, c);
        c.gridy = 1;
        intervalPanel.add(endField, c);

        rangeCombo.setPrototypeDisplayValue(new TimeSelector.Range("9999", 0, 0));
        rangeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof TimeSelector.Range range)
                    label.setToolTipText(range.tooltip());
                return label;
            }
        });
        rangeCombo.addActionListener(e -> {
            if (!syncing) {
                selector.selectRange(rangeCombo.getSelectedIndex());
                sync();
            }
        });

        prevButton.addActionListener(e -> stepRange(-1));
        nextButton.addActionListener(e -> stepRange(1));

        JPanel stepper = new JPanel(new BorderLayout());
        stepper.add(prevButton, BorderLayout.LINE_START);
        stepper.add(rangeCombo, BorderLayout.CENTER);
        stepper.add(nextButton, BorderLayout.LINE_END);

        // Start above end, read-only, as the interval's two date fields.
        rangeStart.setEditable(false);
        rangeEnd.setEditable(false);

        c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.gridx = 0;
        c.gridy = 0;
        rangePanel.add(stepper, c);
        c.gridy = 1;
        rangePanel.add(rangeStart, c);
        c.gridy = 2;
        rangePanel.add(rangeEnd, c);

        modeCombo.addActionListener(e -> {
            if (!syncing) {
                selector.mode(modeCombo.getSelectedIndex());
                sync();
            }
        });
        // The row gives the box its width; the open list still shows every mode in full.
        modeCombo.setPreferredSize(new Dimension(0, modeCombo.getPreferredSize().height));
        modeCombo.setMinimumSize(modeCombo.getPreferredSize());

        // The interval shift buttons sit beside the mode box and show only for an interval.
        JPanel modeRow = new JPanel(new GridBagLayout());
        c = new GridBagConstraints();
        // Each menu arrow on the outer side of its button.
        backButton.setComponentOrientation(ComponentOrientation.RIGHT_TO_LEFT);
        modeRow.add(backButton, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        modeRow.add(modeCombo, c);
        c.gridx = 2;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        modeRow.add(foreButton, c);

        setLayout(new GridBagLayout());
        c = new GridBagConstraints();
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.gridx = 0;
        c.gridy = 0;
        add(modeRow, c);
        c.gridy = 1;
        add(intervalPanel, c);
        add(rangePanel, c);

        sync();
    }

    // The mode menu's baseline, so that a form label lines up with it.
    @Override
    public int getBaseline(int width, int height) {
        Dimension size = modeCombo.getPreferredSize();
        int baseline = modeCombo.getBaseline(size.width, size.height);
        // The box is centered in its row beside the taller shift buttons.
        int offset = (getComponent(0).getPreferredSize().height - size.height) / 2;
        return baseline < 0 ? -1 : getInsets().top + offset + baseline;
    }

    @Override
    public BaselineResizeBehavior getBaselineResizeBehavior() {
        return BaselineResizeBehavior.CONSTANT_ASCENT;
    }

    public void sync() {
        syncing = true;
        try {
            startField.setTime(selector.start());
            endField.setTime(selector.end());
            int mode = selector.mode();
            if (modeCombo.getSelectedIndex() != mode)
                modeCombo.setSelectedIndex(mode);
            boolean interval = mode == TimeSelector.INTERVAL;
            intervalPanel.setVisible(interval);
            rangePanel.setVisible(!interval);
            backButton.setVisible(interval);
            foreButton.setVisible(interval);
            if (!interval) {
                String modeName = TimeSelector.MODES[mode];
                rangeCombo.setToolTipText("Select " + modeName);
                prevButton.setToolTipText("Previous " + modeName);
                nextButton.setToolTipText("Next " + modeName);
                List<TimeSelector.Range> current = selector.ranges();
                if (current != shownRanges) {
                    shownRanges = current;
                    rangeCombo.setModel(new DefaultComboBoxModel<>(current.toArray(TimeSelector.Range[]::new)));
                }
                int selected = selector.range();
                if (selected >= 0 && selected < rangeCombo.getItemCount())
                    rangeCombo.setSelectedIndex(selected);
                else
                    rangeCombo.setSelectedItem(null);
                rangeStart.setText(selector.rangeStartText());
                rangeEnd.setText(selector.rangeEndText());
            }
        } finally {
            syncing = false;
        }
    }

    private void onTimeSelectionChanged(long start, long end) {
        sync();
        listeners.forEach(listener -> listener.timeSelectionChanged(start, end));
    }

    private void stepRange(int later) {
        selector.stepRange(later);
        sync();
    }

    private void timeChanged() {
        if (!syncing) {
            selector.setTime(startField.getTime(), endField.getTime());
            sync();
        }
    }

    public void setTime(long start, long end) {
        selector.setTime(start, end);
        sync();
    }

    public long getStartTime() {
        return selector.start();
    }

    public long getEndTime() {
        return selector.end();
    }

    public void addListener(TimeListener.Selection listener) {
        if (!listeners.contains(listener))
            listeners.add(listener);
    }

}
