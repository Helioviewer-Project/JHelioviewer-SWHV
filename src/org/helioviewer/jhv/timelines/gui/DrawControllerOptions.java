package org.helioviewer.jhv.timelines.gui;

import java.awt.Component;
import java.awt.FlowLayout;
import java.util.Objects;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.component.FormPanel;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.TimelineZoom;

@SuppressWarnings("serial")
final class DrawControllerOptions extends FormPanel implements DrawController.Listener {

    private final JComboBox<TimelineZoom> zoomCombo;
    private final JCheckBox lockButton;
    private final JCheckBox stackedButton;

    DrawControllerOptions(JComboBox<?> predefinedCombo) {
        setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));

        zoomCombo = new JComboBox<>(TimelineZoom.values());
        zoomCombo.setSelectedItem(TimelineZoom.Movie); // as DrawController starts
        // The closed box names the setting; the list shows the intervals.
        zoomCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (index < 0)
                    setText("Zoom: " + value);
                return this;
            }
        });
        zoomCombo.addActionListener(e -> ((TimelineZoom) Objects.requireNonNull(zoomCombo.getSelectedItem())).apply());

        lockButton = new JCheckBox("Lock movie");
        lockButton.setToolTipText("Synchronize movie with time series");
        lockButton.addActionListener(e -> DrawController.setLocked(lockButton.isSelected()));

        stackedButton = new JCheckBox("Stack");
        stackedButton.setToolTipText("Stack layers vertically");
        stackedButton.addActionListener(e -> DrawController.setStacked(stackedButton.isSelected()));

        JPanel toggles = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        toggles.add(stackedButton);
        toggles.add(lockButton);

        addWideRow("", predefinedCombo);
        addWideRow("", zoomCombo);
        addWideRow("", toggles);

        optionsChanged();
        DrawController.addDrawListener(this);
    }

    @Override
    public void optionsChanged() {
        lockButton.setSelected(DrawController.isLocked());
        stackedButton.setSelected(DrawController.getGeometry().isStacked());
        if (zoomCombo.getSelectedItem() == TimelineZoom.Movie && !DrawController.isFollowMovie()) // ended by an explicit interval
            zoomCombo.setSelectedItem(TimelineZoom.Custom);
    }

}
