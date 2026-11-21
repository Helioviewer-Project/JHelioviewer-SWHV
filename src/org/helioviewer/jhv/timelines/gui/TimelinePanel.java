package org.helioviewer.jhv.timelines.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.event.TableModelEvent;

import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.component.TableValue;
import org.helioviewer.jhv.layers.selector.LayerTable;
import org.helioviewer.jhv.layers.selector.TimelinesSection;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.band.BandType;

@SuppressWarnings("serial")
public final class TimelinePanel extends JPanel implements TimelinesSection {

    private static final String PREDEFINED_PLACEHOLDER = "Predefined plots";

    private final TimelineDialog dialog;
    private final TimelineTable grid;
    private final TimelineOptions options = new TimelineOptions();
    private final DrawControllerOptions plotOptions;
    private final JComboBox<String> predefinedCombo;
    private Runnable changeListener = () -> {};
    private Map<String, List<BandType>> predefinedGroups = Map.of();
    private boolean updatingPredefinedGroup;

    private static class TimelineTable extends LayerTable.Deferred {

        TimelineTable(TimelineTableModel tm) {
            super(tm);
        }

        @Override
        public void changeSelection(int row, int col, boolean toggle, boolean extend) {
            if (col != TimelineTableModel.REMOVE_COLUMN && col != TimelineTableModel.APPEARANCE_COLUMN)
                super.changeSelection(row, col, toggle, extend);
            // otherwise prevent changing selection
        }

        @Override
        public void tableChanged(TableModelEvent e) {
            super.tableChanged(e);
            if (e.getType() == TableModelEvent.INSERT && isDisplayable()) {
                for (int index = e.getLastRow(); index >= e.getFirstRow(); index--) {
                    int row = convertRowIndexToView(index);
                    if (row >= 0) {
                        setRowSelectionInterval(row, row);
                        break;
                    }
                }
            }
        }

    }

    TimelinePanel(TimelineDialog _dialog) {
        dialog = _dialog;
        TimelineTableModel model = new TimelineTableModel();
        setLayout(new BorderLayout());

        grid = new TimelineTable(model);
        grid.filterRows(value -> value instanceof TimelineLayer layer && layer.isListedInTimelines());

        predefinedCombo = new JComboBox<>();
        predefinedCombo.setToolTipText("Replace the current timeline bands with a predefined plot");
        predefinedCombo.getAccessibleContext().setAccessibleName(PREDEFINED_PLACEHOLDER);
        predefinedCombo.setPrototypeDisplayValue(PREDEFINED_PLACEHOLDER);
        predefinedCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean isSelected, boolean cellHasFocus) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value == null) {
                    label.setText(PREDEFINED_PLACEHOLDER);
                    label.setForeground(Color.GRAY);
                }
                return label;
            }
        });
        predefinedCombo.addActionListener(e -> {
            if (updatingPredefinedGroup)
                return;
            Object selected = predefinedCombo.getSelectedItem();
            if (selected instanceof String groupName) {
                updatingPredefinedGroup = true;
                loadPredefinedGroup(groupName);
                updatingPredefinedGroup = false;
            }
        });
        grid.getRowSorter().addRowSorterListener(e -> {
            if (e.getPreviousRowCount() != grid.getRowCount() && !updatingPredefinedGroup)
                predefinedCombo.setSelectedItem(null);
            revalidate();
        });
        model.addTableModelListener(e -> {
            if (e.getLastRow() == Integer.MAX_VALUE && !updatingPredefinedGroup)
                predefinedCombo.setSelectedItem(null);
        });

        JPanel predefinedRow = new JPanel(new BorderLayout());
        predefinedRow.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        predefinedRow.add(predefinedCombo);
        add(predefinedRow, BorderLayout.PAGE_START);
        add(grid, BorderLayout.CENTER);
        plotOptions = new DrawControllerOptions();

        grid.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);

        grid.setColumn(TimelineTableModel.ENABLED_COLUMN,
                LayerTable.visibilityRenderer(value -> value instanceof TimelineLayer layer && layer.isEnabled()), LayerTable.CHECK_WIDTH);
        grid.setColumn(TimelineTableModel.TITLE_COLUMN, new CellRenderer.Name(), -1);
        grid.setColumn(TimelineTableModel.APPEARANCE_COLUMN, new CellRenderer.LineColor(), LayerTable.STATUS_WIDTH);
        grid.setColumn(TimelineTableModel.REMOVE_COLUMN, new CellRenderer.Remove(), LayerTable.REMOVE_WIDTH);

        grid.onSelectionChanged(() -> changeListener.run());

        grid.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                TableValue v = TableValue.tableValueAtPoint(grid, e.getPoint());
                if (v == null || !(v.value instanceof TimelineLayer timeline))
                    return;

                if (v.col == TimelineTableModel.ENABLED_COLUMN) {
                    TimelineLayers.setEnabled(timeline, !timeline.isEnabled());
                    if (grid.getSelectedRow() == v.row)
                        changeListener.run();
                } else if (v.col == TimelineTableModel.APPEARANCE_COLUMN && timeline instanceof Band band && band.hasLevelColors()) {
                    band.setMulticolor(!band.isMulticolor());
                } else if (v.col == TimelineTableModel.REMOVE_COLUMN && timeline.isDeletable()) {
                    boolean selected = grid.getSelectedRow() == v.row;
                    TimelineLayers.remove(timeline);
                    if (selected)
                        selectExistingRow(v.row);
                }
            }
        });
    }

    @Override
    public JComponent getList() {
        return this;
    }

    @Nullable
    @Override
    public Selection getSelection() {
        int row = grid.getSelectedRow();
        if (row < 0)
            return null;
        TimelineLayer layer = (TimelineLayer) grid.getValueAt(row, 0);
        JComponent layerOptions = options.getOptionsPanel(layer);
        if (layerOptions != null)
            ComponentUtils.setEnabled(layerOptions, layer.isEnabled());
        return new Selection(layer, layer.getName(), plotOptions, layerOptions);
    }

    @Override
    public void clearSelection() {
        grid.clearSelection();
    }

    @Override
    public void newLayer() {
        dialog.showDialog();
    }

    @Override
    public void setChangeListener(Runnable listener) {
        changeListener = listener;
    }

    private void selectExistingRow(int preferredRow) {
        int rowCount = grid.getRowCount();
        if (rowCount == 0) {
            changeListener.run();
            return;
        }
        int row = Math.min(preferredRow, rowCount - 1);
        grid.getSelectionModel().setSelectionInterval(row, row);
        changeListener.run();
    }

    private void loadPredefinedGroup(String groupName) {
        List<BandType> bandTypes = predefinedGroups.get(groupName);
        if (bandTypes == null)
            return;

        TimelineLayers.replaceBands(bandTypes);
        selectFirstBand();
    }

    private void selectFirstBand() {
        for (int row = 0; row < grid.getRowCount(); row++) {
            if (grid.getValueAt(row, 0) instanceof Band) {
                selectExistingRow(row);
                return;
            }
        }
        selectExistingRow(0);
    }

    public void setPredefinedGroups(Map<String, List<BandType>> groups) {
        predefinedGroups = groups;
        updatingPredefinedGroup = true;
        predefinedCombo.setModel(new DefaultComboBoxModel<>(groups.keySet().toArray(String[]::new)));
        predefinedCombo.setSelectedItem(null);
        updatingPredefinedGroup = false;
    }

}
