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

import org.helioviewer.jhv.astronomy.Carrington;
import org.helioviewer.jhv.gui.component.FormPanel;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.draw.TimeAxis;

@SuppressWarnings("serial")
final class DrawControllerOptions extends FormPanel implements DrawController.Listener {

    private final JComboBox<ZoomItem> zoomCombo;
    private final JCheckBox lockButton;
    private final JCheckBox stackedButton;

    private enum ZOOM {
        CUSTOM, All, Year, Month, Day, Hour, Carrington, Movie
    }

    DrawControllerOptions(JComboBox<?> predefinedCombo) {
        setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));

        ZoomItem[] items = {
                new ZoomItem(ZOOM.CUSTOM, 0),
                new ZoomItem(ZOOM.All, 0),
                new ZoomItem(ZOOM.Movie, 0),
                new ZoomItem(ZOOM.Year, 1),
                new ZoomItem(ZOOM.Month, 6),
                new ZoomItem(ZOOM.Month, 3),
                new ZoomItem(ZOOM.Carrington, 1),
                new ZoomItem(ZOOM.Day, 7),
                new ZoomItem(ZOOM.Day, 3),
                new ZoomItem(ZOOM.Hour, 12),
                new ZoomItem(ZOOM.Hour, 6),
                new ZoomItem(ZOOM.Hour, 1)
        };
        zoomCombo = new JComboBox<>(items);
        zoomCombo.setSelectedItem(new ZoomItem(ZOOM.Movie, 0)); // as DrawController starts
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
        zoomCombo.addActionListener(e -> {
            ZoomItem item = (ZoomItem) Objects.requireNonNull(zoomCombo.getSelectedItem());
            zoomTo(item.zoom, item.number);
            DrawController.setFollowMovie(item.zoom == ZOOM.Movie);
        });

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
        ZoomItem item = (ZoomItem) Objects.requireNonNull(zoomCombo.getSelectedItem());
        if (item.zoom == ZOOM.Movie && !DrawController.isFollowMovie()) // ended by an explicit interval
            zoomCombo.setSelectedIndex(0);
    }

    private record ZoomItem(ZOOM zoom, long number) {
        @Override
        public String toString() {
            String plural = number > 1 ? "s" : "";
            return switch (zoom) {
                case CUSTOM -> "Custom";
                case All -> "Maximum interval";
                case Year -> number + " year" + plural;
                case Month -> number + " month" + plural;
                case Day -> number + " day" + plural;
                case Hour -> number + " hour" + plural;
                case Carrington -> "Carrington rotation" + plural;
                case Movie -> "Movie interval";
            };
        }
    }

    private static void zoomTo(ZOOM zoom, long value) {
        TimeAxis availableInterval = DrawController.availableAxis;
        long end = DrawController.selectedAxis.end();

        switch (zoom) {
            case CUSTOM, Movie -> {}
            case All -> DrawController.setSelectedInterval(availableInterval.start(), availableInterval.end());
            case Year -> setZoom(end, (long) (365.25 * TimeUtils.DAY_IN_MILLIS * value));
            case Month -> setZoom(end, (long) (30.6001 * TimeUtils.DAY_IN_MILLIS * value));
            case Day -> setZoom(end, TimeUtils.DAY_IN_MILLIS * value);
            case Hour -> setZoom(end, 60 * 60 * 1000L * value);
            case Carrington -> setZoom(end, (long) (Carrington.CR_SYNODIC_MEAN * TimeUtils.DAY_IN_MILLIS * value));
        }
    }

    private static void setZoom(long end, long diff) {
        long now = System.currentTimeMillis();
        if (end > now)
            end = now;
        DrawController.setSelectedInterval(end - diff, end);
    }

}
