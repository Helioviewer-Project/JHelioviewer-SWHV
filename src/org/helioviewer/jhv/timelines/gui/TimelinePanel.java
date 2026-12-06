package org.helioviewer.jhv.timelines.gui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.RowFilter;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableRowSorter;

import org.helioviewer.jhv.gui.component.TableValue;
import org.helioviewer.jhv.layers.selector.LayerTable;
import org.helioviewer.jhv.layers.selector.LayersSection;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.band.Band;
import org.helioviewer.jhv.timelines.band.BandType;

@SuppressWarnings("serial")
final class TimelinePanel extends JPanel implements LayersSection {

    private static final String PREDEFINED_PLACEHOLDER = "Predefined plots";
    private static final int SWATCH_WIDTH = 20;

    private final TimelineTable grid;
    private final TimelineOptions options = new TimelineOptions();
    private final JComboBox<String> predefinedCombo;
    private Runnable changeListener = () -> {};
    private Map<String, List<BandType>> predefinedGroups = Map.of();
    private boolean updatingPredefinedGroup;

    private final class TimelineTable extends LayerTable.Deferred {

        TimelineTable(TimelineTableModel tm) {
            super(tm);
        }

        @Override
        protected boolean isControl(int row, int col, Point p) {
            Object value = getValueAt(row, 0);
            return super.isControl(row, col, p)
                    || (col == TimelineTableModel.APPEARANCE_COLUMN && value instanceof Band band && band.hasLevelColors())
                    || (col == TimelineTableModel.REMOVE_COLUMN && value instanceof TimelineLayer layer && layer.isDeletable());
        }

        @Override
        public void tableChanged(TableModelEvent e) {
            super.tableChanged(e);
            if (e.getType() == TableModelEvent.INSERT && isDisplayable()) {
                for (int index = e.getLastRow(); index >= e.getFirstRow(); index--) {
                    int row = convertRowIndexToView(index);
                    if (row >= 0) {
                        setRowSelectionInterval(row, row);
                        return;
                    }
                }
            }
            if (e.getType() != TableModelEvent.UPDATE && getSelectedRow() >= 0)
                changeListener.run();
        }

    }

    TimelinePanel() {
        TimelineTableModel model = new TimelineTableModel();
        setLayout(new BorderLayout());

        grid = new TimelineTable(model);
        TableRowSorter<TimelineTableModel> sorter = new TableRowSorter<>(model);
        for (int col = 0; col < model.getColumnCount(); col++)
            sorter.setSortable(col, false);
        sorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends TimelineTableModel, ? extends Integer> entry) {
                return entry.getValue(0) instanceof TimelineLayer layer && layer.isListedInTimelines();
            }
        });
        grid.setRowSorter(sorter);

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

        add(new DrawControllerOptions(predefinedCombo), BorderLayout.PAGE_START);
        add(grid, BorderLayout.CENTER);

        grid.setAutoResizeMode(JTable.AUTO_RESIZE_ALL_COLUMNS);

        grid.setColumn(TimelineTableModel.ENABLED_COLUMN,
                LayerTable.visibilityRenderer(value -> value instanceof TimelineLayer layer && layer.isEnabled()), LayerTable.CHECK_WIDTH);
        grid.setColumn(TimelineTableModel.TITLE_COLUMN, new CellRenderer.Name(), -1);
        grid.setColumn(TimelineTableModel.APPEARANCE_COLUMN, new CellRenderer.LineColor(), SWATCH_WIDTH);
        grid.setColumn(TimelineTableModel.REMOVE_COLUMN,
                LayerTable.removeRenderer(value -> value instanceof TimelineLayer layer && layer.isDeletable()), LayerTable.REMOVE_WIDTH);

        grid.onSelectionChanged(() -> changeListener.run());

        grid.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                TableValue v = TableValue.tableValueAtPoint(grid, e.getPoint());
                if (v == null || !(v.value instanceof TimelineLayer timeline))
                    return;

                if (v.col == TimelineTableModel.ENABLED_COLUMN) {
                    setRowEnabled(timeline, !timeline.isEnabled());
                } else if (v.col == TimelineTableModel.APPEARANCE_COLUMN && timeline instanceof Band band && band.hasLevelColors()) {
                    band.setMulticolor(!band.isMulticolor());
                } else if (v.col == TimelineTableModel.REMOVE_COLUMN && timeline.isDeletable()) {
                    boolean selected = grid.getSelectedRow() == v.row;
                    TimelineLayers.remove(timeline);
                    if (selected)
                        grid.selectRowOrLast(v.row);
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
        TimelineLayer layer = selectedLayer();
        if (layer == null)
            return null;
        return new Selection(layer, layer.getName(), options.getOptionsPanel(layer), layer.isEnabled());
    }

    @Override
    public List<Item> getItems() {
        ArrayList<Item> items = new ArrayList<>(grid.getRowCount());
        for (int row = 0; row < grid.getRowCount(); row++) {
            TimelineLayer layer = (TimelineLayer) grid.getValueAt(row, 0);
            items.add(new Item(layer, layer.getName()));
        }
        return items;
    }

    @Override
    public void selectRow(Object row) {
        for (int index = 0; index < grid.getRowCount(); index++) {
            if (grid.getValueAt(index, 0) == row) {
                grid.setRowSelectionInterval(index, index);
                return;
            }
        }
    }

    @Override
    public void setRowEnabled(Object row, boolean enabled) {
        if (row instanceof TimelineLayer timeline && timeline.isEnabled() != enabled) {
            TimelineLayers.setEnabled(timeline, enabled);
            if (selectedLayer() == timeline)
                changeListener.run();
        }
    }

    @Nullable
    private TimelineLayer selectedLayer() {
        int row = grid.getSelectedRow();
        return row < 0 ? null : (TimelineLayer) grid.getValueAt(row, 0);
    }

    @Override
    public void clearSelection() {
        grid.clearSelection();
    }

    @Override
    public void setChangeListener(Runnable listener) {
        changeListener = listener;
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
                grid.selectRowOrLast(row);
                return;
            }
        }
        grid.selectRowOrLast(0);
    }

    void setPredefinedGroups(Map<String, List<BandType>> groups) {
        predefinedGroups = groups;
        updatingPredefinedGroup = true;
        predefinedCombo.setModel(new DefaultComboBoxModel<>(groups.keySet().toArray(String[]::new)));
        predefinedCombo.setSelectedItem(null);
        updatingPredefinedGroup = false;
    }

}
