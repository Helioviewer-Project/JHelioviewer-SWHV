package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

import javax.annotation.Nullable;
import javax.swing.AbstractAction;
import javax.swing.DropMode;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.event.TableModelEvent;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.TransferAccess;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.TableValue;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;
import org.helioviewer.jhv.layers.ViewpointLayer;

@SuppressWarnings("serial")
final class LayerListPanel extends JPanel implements LayersSection {

    private final LayersTable grid;
    private final LayerOptions options;
    private Runnable changeListener = () -> {};
    // A double-click on an image row.
    private final Consumer<ImageLayer> changeDataset;
    // Image and model rows have a second line with the timestamp; image rows also with the master radio.
    private final boolean twoLine;
    private final int rowWidth;

    private final class LayersTable extends LayerTable.Deferred {

        private final int timeInset;

        LayersTable(TableModel tm) {
            super(tm);
            Border cellBorder = UIManager.getBorder("Table.cellNoFocusBorder");
            timeInset = cellBorder == null ? 1 : cellBorder.getBorderInsets(this).left;
        }

        // Where the table paints an image row's timestamp: its second line, above the grid line.
        private Rectangle timeArea(int row) {
            int height = getRowHeight();
            int x = getColumnModel().getColumn(LayersTableModel.ENABLED_COL).getWidth();
            return new Rectangle(x, row * height + height / 2, getWidth() - x, height - height / 2 - 1);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Rectangle clip = g.getClipBounds();
            int height = getRowHeight();
            if (twoLine && clip != null) {
                int row = clip.y / height;
                int top = row * height + height / 2;
                // A timestamp update dirties only a second line, which holds nothing else: skip the cell renderers.
                if (row < getRowCount() && clip.y >= top && clip.x >= getColumnModel().getColumn(LayersTableModel.ENABLED_COL).getWidth()
                        && clip.y + clip.height <= row * height + height - 1) {
                    g.setColor(isRowSelected(row) ? getSelectionBackground() : getBackground());
                    g.fillRect(clip.x, clip.y, clip.width, clip.height);
                    paintTime(g, row);
                    return;
                }
            }
            super.paintComponent(g);
            if (!twoLine || clip == null)
                return;
            int last = Math.min(getRowCount() - 1, (clip.y + clip.height - 1) / height);
            for (int row = Math.max(0, clip.y / height); row <= last; row++)
                paintTime(g, row);
        }

        private void paintTime(Graphics g, int row) {
            if (!(getValueAt(row, 0) instanceof Layer layer))
                return;
            String time = layer.getTimeString();
            if (time == null)
                return;
            g.setFont(UIGlobals.uiFontMonoSmall);
            FontMetrics metrics = g.getFontMetrics();
            int height = getRowHeight();
            int x = getColumnModel().getColumn(LayersTableModel.ENABLED_COL).getWidth() + timeInset;
            int top = row * height + height / 2;
            int lineHeight = height - height / 2 - 1;
            g.setColor(isRowSelected(row) ? getSelectionForeground() : getForeground());
            g.drawString(time, x, top + (lineHeight - metrics.getHeight()) / 2 + metrics.getAscent());
        }

        @Override
        protected boolean isControl(int row, int col, Point p) {
            return super.isControl(row, col, p)
                    || col == LayersTableModel.REMOVE_COL && !secondLine(row, p) && getValueAt(row, 0) instanceof Layer layer && layer.isDeletable();
        }

        // Image and model rows: whether p is on the timestamp line.
        boolean secondLine(int row, Point p) {
            return twoLine && p.y - getCellRect(row, 0, true).y >= getRowHeight() / 2;
        }

        @Override
        public void tableChanged(TableModelEvent e) {
            if (e.getType() == TableModelEvent.UPDATE && e.getColumn() == LayersTableModel.TIME_COL) {
                // Overlays show their time only in the name tooltip.
                if (!twoLine)
                    return;
                Rectangle visible = getVisibleRect();
                int lastRow = Math.min(e.getLastRow(), getModel().getRowCount() - 1);
                for (int modelRow = e.getFirstRow(); modelRow <= lastRow; modelRow++) {
                    int row = convertRowIndexToView(modelRow);
                    if (row >= 0) {
                        Rectangle area = timeArea(row).intersection(visible);
                        if (!area.isEmpty())
                            repaint(area.x, area.y, area.width, area.height);
                    }
                }
                return;
            }

            super.tableChanged(e);
            if (e.getType() != TableModelEvent.UPDATE || e.getLastRow() == Integer.MAX_VALUE)
                LayerListPanel.this.revalidate();
            if (e.getType() == TableModelEvent.INSERT) {
                int row = convertRowIndexToView(e.getLastRow());
                if (row >= 0 && getValueAt(row, 0) instanceof ImageLayer)
                    setRowSelectionInterval(row, row);
            }
            if (e.getType() == TableModelEvent.UPDATE && e.getColumn() != LayersTableModel.NAME_COL && e.getColumn() != LayersTableModel.TIME_COL) {
                int row = getSelectedRow();
                if (row >= 0) {
                    int modelRow = convertRowIndexToModel(row);
                    if (e.getFirstRow() <= modelRow && modelRow <= e.getLastRow())
                        changeListener.run();
                }
            }
        }

    }

    LayerListPanel(Layer.Section section, LayerOptions _options, Consumer<ImageLayer> _changeDataset) {
        options = _options;
        changeDataset = _changeDataset;
        boolean images = section == Layer.Section.Images;
        twoLine = section != Layer.Section.Overlays;
        setLayout(new BorderLayout());
        LayersTableModel model = new LayersTableModel();

        grid = new LayersTable(model);
        grid.filterRows(value -> value instanceof Layer layer && !(layer instanceof ViewpointLayer) && layer.section() == section);

        // Two-line rows need the full timestamp on their second line; names in every section are cut to the width left.
        rowWidth = twoLine ? LayerTable.CHECK_WIDTH + 2 * grid.timeInset + grid.getFontMetrics(UIGlobals.uiFontMonoSmall).stringWidth("2000-01-01T12:00:00.000") : 0;
        add(grid, BorderLayout.CENTER);

        if (twoLine)
            grid.setRowHeight(2 * grid.getRowHeight());
        TableCellRenderer visibility = LayerTable.visibilityRenderer(value -> value instanceof Layer layer && layer.isEnabled());
        grid.setColumn(LayersTableModel.ENABLED_COL, images ? new CellRenderer.EnabledMaster() : firstLine(visibility, twoLine), LayerTable.CHECK_WIDTH);
        grid.setColumn(LayersTableModel.NAME_COL, firstLine(new CellRenderer.Name(), twoLine), -1);
        grid.setColumn(LayersTableModel.STATUS_COL, firstLine(new CellRenderer.Status(), twoLine), LayerTable.STATUS_WIDTH);
        grid.setColumn(LayersTableModel.REMOVE_COL, firstLine(new CellRenderer.Remove(), twoLine), LayerTable.REMOVE_WIDTH);

        grid.onSelectionChanged(() -> changeListener.run());

        grid.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                TableValue v = TableValue.tableValueAtPoint(grid, e.getPoint());
                if (v == null || !(v.value instanceof Layer layer))
                    return;
                boolean secondLine = grid.secondLine(v.row, e.getPoint());
                boolean body = v.col == LayersTableModel.NAME_COL || v.col == LayersTableModel.STATUS_COL || (v.col == LayersTableModel.REMOVE_COL && secondLine);

                if (body && layer instanceof ImageLayer il && e.getClickCount() == 2) {
                    changeDataset.accept(il);
                    return;
                }

                if (v.col == LayersTableModel.ENABLED_COL && secondLine) {
                    if (layer instanceof ImageLayer il)
                        Layers.setActiveImageLayer(il);
                } else if (v.col == LayersTableModel.ENABLED_COL) {
                    layer.setEnabled(!layer.isEnabled());
                    model.updateCell(grid.convertRowIndexToModel(v.row), v.col);
                    DisplayController.render();
                } else if (v.col == LayersTableModel.REMOVE_COL && !secondLine && layer.isDeletable()) {
                    boolean selected = selectedLayer() == layer;
                    Layers.remove(layer);
                    if (selected)
                        selectExistingRow(v.row);
                }
            }
        });
        grid.addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int row = grid.rowAtPoint(e.getPoint());
                if (row >= 0 && grid.getValueAt(row, 0) instanceof ImageLayer) {
                    grid.setCursor(UIGlobals.openHandCursor);
                } else {
                    grid.setCursor(Cursor.getDefaultCursor());
                }
            }
        });

        grid.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_C, DesktopIntegration.menuShortcutMask, false), "copy_time");
        grid.getActionMap().put("copy_time", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                Layer layer = selectedLayer();
                if (layer != null) {
                    String timeString = layer.getTimeString();
                    if (timeString != null)
                        TransferAccess.writeClipboard(timeString);
                }
            }
        });

        if (images) {
            grid.setDragEnabled(true);
            grid.setDropMode(DropMode.INSERT_ROWS);
            grid.setTransferHandler(new TableRowTransferHandler(grid));
        }
    }

    // Cut off the last row's grid line; the next section header draws the line there.
    @Override
    public Dimension getPreferredSize() {
        return new Dimension(rowWidth, grid.getPreferredSize().height);
    }

    int getGridRowHeight() {
        return grid.getRowHeight();
    }

    private static TableCellRenderer firstLine(TableCellRenderer renderer, boolean twoLine) {
        return twoLine ? new CellRenderer.FirstLine(renderer) : renderer;
    }

    @Override
    public JComponent getList() {
        return this;
    }

    @Override
    public void setChangeListener(Runnable listener) {
        changeListener = listener;
    }

    @Override
    public void clearSelection() {
        grid.clearSelection();
    }

    @Nullable
    @Override
    public Selection getSelection() {
        Layer layer = selectedLayer();
        if (layer == null)
            return null;
        Component panel = options.getOptionsPanel(layer);
        if (panel != null)
            ComponentUtils.setEnabled(panel, layer.isEnabled());
        return new Selection(layer, layer.getName(), panel);
    }

    @Nullable
    private Layer selectedLayer() {
        int row = grid.getSelectedRow();
        if (row < 0)
            return null;
        return grid.getValueAt(row, 0) instanceof Layer layer ? layer : null;
    }

    void selectExistingRow(int preferredRow) {
        int rowCount = grid.getRowCount();
        if (rowCount == 0) {
            changeListener.run();
            return;
        }
        int row = Math.min(preferredRow, rowCount - 1);
        grid.getSelectionModel().setSelectionInterval(row, row);
    }

}
