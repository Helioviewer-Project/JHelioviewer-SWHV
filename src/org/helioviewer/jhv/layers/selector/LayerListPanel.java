package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nullable;
import javax.swing.AbstractAction;
import javax.swing.DropMode;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableModel;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.gui.CompletionNotifications;
import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.TransferAccess;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.TableValue;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;

@SuppressWarnings("serial")
final class LayerListPanel extends JPanel implements LayersSection {

    private static final String TIMESTAMP_SAMPLE = "2000-01-01T12:00:00.000";

    private final LayersTableModel model;
    private final LayersTable grid;
    private final LayerOptions options;
    // A double-click on an image row.
    private final Consumer<ImageLayer> changeDataset;
    // The selected row or its state changed.
    private Runnable changeListener = () -> {};
    // Image and model rows have a second line with the timestamp; image rows also with the master clock.
    private final boolean twoLine;
    private final int rowWidth;
    private int hoveredRow = -1;

    private final class LayersTable extends LayerTable.Deferred {

        private final int timeInset;

        LayersTable(TableModel tm) {
            super(tm);
            Border cellBorder = UIManager.getBorder("Table.cellNoFocusBorder");
            timeInset = cellBorder == null ? 1 : cellBorder.getBorderInsets(this).left;
        }

        // The timestamp occupies the second line, left of the status slot and above the grid line.
        private Rectangle timeArea(int row) {
            Rectangle area = getCellRect(row, LayersTableModel.NAME_COL, true);
            int firstLine = area.height / 2;
            area.y += firstLine;
            area.height -= firstLine + 1;
            return area;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Rectangle clip = g.getClipBounds();
            if (!twoLine || clip == null) {
                super.paintComponent(g);
                return;
            }
            int height = getRowHeight();
            int first = Math.max(0, clip.y / height);
            Rectangle area = timeArea(first);
            if (first < getRowCount() && area.contains(clip)) {
                g.setColor(isRowSelected(first) ? getSelectionBackground() : getBackground());
                g.fillRect(clip.x, clip.y, clip.width, clip.height);
                paintTime(g, first, area);
                return;
            }
            super.paintComponent(g);
            int last = Math.min(getRowCount() - 1, (clip.y + clip.height - 1) / height);
            for (int row = first; row <= last; row++) {
                paintTime(g, row, area);
                area.y += height;
            }
        }

        private void paintTime(Graphics g, int row, Rectangle area) {
            if (!(getValueAt(row, 0) instanceof Layer layer))
                return;
            String time = layer.getTimeString();
            if (time == null)
                return;
            g.setFont(UIGlobals.uiFontMonoSmall);
            FontMetrics metrics = g.getFontMetrics();
            int x = area.x + timeInset;
            int baseline = area.y + (area.height - metrics.getHeight()) / 2 + metrics.getAscent();
            g.setColor(isRowSelected(row) ? getSelectionForeground() : getForeground());
            int room = area.width - timeInset;
            if (room <= 0)
                return;
            if (room < rowWidth - x || time.length() != TIMESTAMP_SAMPLE.length()) {
                int width = metrics.stringWidth(time);
                if (width > room) {
                    Graphics2D text = (Graphics2D) g.create();
                    text.clipRect(x, area.y, room, area.height);
                    text.translate(x, baseline);
                    text.scale((double) room / width, 1);
                    text.drawString(time, 0, 0);
                    text.dispose();
                    return;
                }
            }
            g.drawString(time, x, baseline);
        }

        @Override
        protected boolean isControl(int row, int col, Point p) {
            return super.isControl(row, col, p)
                    || (col == LayersTableModel.REMOVE_COL && getValueAt(row, 0) instanceof Layer layer
                            && (secondLine(row, p) ? remoteImage(layer) != null : layer.isDeletable()));
        }

        // Image and model rows: whether p is on the timestamp line.
        boolean secondLine(int row, Point p) {
            return twoLine && p.y - getCellRect(row, 0, true).y >= getRowHeight() / 2;
        }

        void repaintTime(int row) {
            Rectangle area = timeArea(row).intersection(getVisibleRect());
            if (!area.isEmpty())
                repaint(area.x, area.y, area.width, area.height);
        }

    }

    LayerListPanel(Layer.Section section, LayerOptions _options, Consumer<ImageLayer> _changeDataset) {
        options = _options;
        changeDataset = _changeDataset;
        boolean images = section == Layer.Section.Images;
        twoLine = section != Layer.Section.Overlays;
        setLayout(new BorderLayout());
        model = new LayersTableModel(section);
        grid = new LayersTable(model);

        // Two-line rows need the full timestamp on their second line; names in every section are cut to the width left.
        rowWidth = twoLine ? LayerTable.CHECK_WIDTH + 2 * grid.timeInset + grid.getFontMetrics(UIGlobals.uiFontMonoSmall).stringWidth(TIMESTAMP_SAMPLE) : 0;
        add(grid, BorderLayout.CENTER);

        if (twoLine)
            grid.setRowHeight(2 * grid.getRowHeight());
        TableCellRenderer visibility = LayerTable.visibilityRenderer(value -> value instanceof Layer layer && layer.isEnabled());
        grid.setColumn(LayersTableModel.ENABLED_COL, images ? new CellRenderer.TwoLines(visibility, new CellRenderer.Master(() -> hoveredRow)) : firstLine(visibility, twoLine), LayerTable.CHECK_WIDTH);
        grid.setColumn(LayersTableModel.NAME_COL, firstLine(new CellRenderer.Name(), twoLine), -1);
        DefaultTableCellRenderer remove = LayerTable.removeRenderer(value -> value instanceof Layer layer && layer.isDeletable());
        if (twoLine) {
            remove.setHorizontalAlignment(SwingConstants.CENTER);
            grid.setColumn(LayersTableModel.REMOVE_COL, new CellRenderer.TwoLines(remove, new CellRenderer.Status()), LayerTable.REMOVE_WIDTH);
        } else {
            grid.setColumn(LayersTableModel.REMOVE_COL, remove, LayerTable.REMOVE_WIDTH);
        }

        grid.onSelectionChanged(() -> changeListener.run());

        grid.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                TableValue v = TableValue.tableValueAtPoint(grid, e.getPoint());
                if (v == null || !(v.value instanceof Layer layer))
                    return;
                boolean secondLine = grid.secondLine(v.row, e.getPoint());
                ImageLayer download = v.col == LayersTableModel.REMOVE_COL && secondLine ? remoteImage(layer) : null;
                if (download != null) {
                    if (e.getClickCount() == 1 && SwingUtilities.isLeftMouseButton(e))
                        download.toggleDownload(() -> repaintDownload(download), CompletionNotifications::fileReady);
                    return;
                }
                boolean body = v.col == LayersTableModel.NAME_COL || (v.col == LayersTableModel.REMOVE_COL && secondLine);

                if (body && layer instanceof ImageLayer il && e.getClickCount() == 2) {
                    changeDataset.accept(il);
                    return;
                }

                if (v.col == LayersTableModel.ENABLED_COL && secondLine) {
                    if (layer instanceof ImageLayer il)
                        Layers.setActiveImageLayer(il);
                } else if (v.col == LayersTableModel.ENABLED_COL) {
                    setRowEnabled(layer, !layer.isEnabled());
                } else if (v.col == LayersTableModel.REMOVE_COL && !secondLine && layer.isDeletable()) {
                    boolean selected = v.row == grid.getSelectedRow();
                    Layers.remove(layer);
                    if (selected)
                        grid.selectRowOrLast(v.row);
                }
            }
            @Override
            public void mouseExited(MouseEvent e) {
                if (images)
                    setHoveredRow(-1);
            }
        });
        grid.addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int row = grid.rowAtPoint(e.getPoint());
                if (images)
                    setHoveredRow(row);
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

    void layerAdded(Layer layer) {
        int row = model.add(layer);
        revalidate();
        // A new image layer takes the selection.
        if (layer instanceof ImageLayer)
            grid.setRowSelectionInterval(row, row);
    }

    void layerRemoved(Layer layer) {
        setHoveredRow(-1);
        model.remove(layer);
        revalidate();
    }

    void layersCleared() {
        setHoveredRow(-1);
        model.reload();
        revalidate();
    }

    // The updates below can name a layer without a row: one being restored, the placeholder master, a removed master.
    void nameUpdated(Layer layer) {
        int row = model.rowOf(layer);
        if (row >= 0)
            model.fireTableCellUpdated(row, LayersTableModel.NAME_COL);
    }

    void layerUpdated(Layer layer) {
        int row = model.rowOf(layer);
        if (row < 0)
            return;
        model.fireTableRowsUpdated(row, row);
        if (row == grid.getSelectedRow())
            changeListener.run();
    }

    void timeUpdated(Layer layer) {
        int row = model.rowOf(layer);
        if (row >= 0)
            grid.repaintTime(row);
    }

    private void setHoveredRow(int row) {
        if (hoveredRow == row)
            return;
        int previous = hoveredRow;
        hoveredRow = row;
        repaintEnabledCell(previous);
        repaintEnabledCell(row);
    }

    private void repaintEnabledCell(int row) {
        if (row >= 0 && row < grid.getRowCount()) {
            Rectangle cell = grid.getCellRect(row, LayersTableModel.ENABLED_COL, false);
            grid.repaint(cell.x, cell.y, cell.width, cell.height);
        }
    }

    private void repaintDownload(ImageLayer layer) {
        int row = model.rowOf(layer);
        if (row >= 0) {
            Rectangle cell = grid.getCellRect(row, LayersTableModel.REMOVE_COL, false);
            grid.repaint(cell.x, cell.y, cell.width, cell.height);
        }
    }

    @Nullable
    private static ImageLayer remoteImage(Layer layer) {
        return layer instanceof ImageLayer image && !image.isLocal() ? image : null;
    }

    void selectFirstRow() {
        grid.selectRowOrLast(0);
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(rowWidth, grid.getPreferredSize().height);
    }

    int getGridRowHeight() {
        return grid.getRowHeight();
    }

    private static TableCellRenderer firstLine(TableCellRenderer renderer, boolean twoLine) {
        return twoLine ? new CellRenderer.TwoLines(renderer) : renderer;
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
        return new Selection(layer, layer.getName(), options.getOptionsPanel(layer), layer.isEnabled());
    }

    @Override
    public List<Item> getItems() {
        ArrayList<Item> items = new ArrayList<>(model.getRowCount());
        for (int row = 0; row < model.getRowCount(); row++) {
            Layer layer = model.getValueAt(row, 0);
            items.add(new Item(layer, layer.getName()));
        }
        return items;
    }

    @Override
    public void selectRow(Object row) {
        if (row instanceof Layer layer) {
            int index = model.rowOf(layer);
            if (index >= 0)
                grid.setRowSelectionInterval(index, index);
        }
    }

    @Override
    public void setRowEnabled(Object row, boolean enabled) {
        if (row instanceof Layer layer && layer.isEnabled() != enabled) {
            layer.setEnabled(enabled);
            layerUpdated(layer);
            DisplayController.render();
        }
    }

    @Nullable
    private Layer selectedLayer() {
        int row = grid.getSelectedRow();
        return row < 0 ? null : model.getValueAt(row, 0);
    }

}
