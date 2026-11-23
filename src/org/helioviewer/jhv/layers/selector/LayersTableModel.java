package org.helioviewer.jhv.layers.selector;

import java.util.ArrayList;

import javax.swing.table.AbstractTableModel;

import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;

// The rows of one Layers pane section.
@SuppressWarnings("serial")
final class LayersTableModel extends AbstractTableModel {

    static final int ENABLED_COL = 0;
    static final int NAME_COL = 1;
    static final int STATUS_COL = 2;
    static final int REMOVE_COL = 3;
    static final int NUMBER_COLUMNS = 4;

    private final Layer.Section section;
    // The section's layers, in the order of Layers.
    private final ArrayList<Layer> rows = new ArrayList<>();

    LayersTableModel(Layer.Section _section) {
        section = _section;
        load();
    }

    private void load() {
        rows.clear();
        for (Layer layer : Layers.getLayers()) {
            if (layer.section() == section)
                rows.add(layer);
        }
    }

    @Override
    public int getRowCount() {
        return rows.size();
    }

    @Override
    public int getColumnCount() {
        return NUMBER_COLUMNS;
    }

    @Override
    public Layer getValueAt(int row, int col) {
        return rows.get(row);
    }

    // -1 for a layer the section does not list.
    int rowOf(Layer layer) {
        return rows.indexOf(layer);
    }

    // Returns the row of the added layer.
    int add(Layer layer) {
        load();
        int row = rows.indexOf(layer);
        fireTableRowsInserted(row, row);
        return row;
    }

    void remove(Layer layer) {
        int row = rows.indexOf(layer);
        rows.remove(row);
        fireTableRowsDeleted(row, row);
    }

    void reload() {
        load();
        fireTableDataChanged();
    }

    // Image rows are the first layers of Layers, so the rows are its indices.
    void reorder(int fromRow, int toRow) {
        Layers.reorderImageLayer(fromRow, toRow);
        reload();
    }

}
