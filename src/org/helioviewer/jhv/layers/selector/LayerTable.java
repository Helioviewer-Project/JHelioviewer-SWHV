package org.helioviewer.jhv.layers.selector;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.function.Predicate;

import javax.annotation.Nullable;
import javax.swing.JCheckBox;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.UIManager;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableModel;

import org.helioviewer.jhv.gui.Interfaces;
import org.helioviewer.jhv.gui.UITimer;
import org.helioviewer.jhv.gui.component.Buttons;

import com.formdev.flatlaf.FlatClientProperties;

@SuppressWarnings({"serial", "this-escape"})
public class LayerTable extends JTable {

    public static final int CHECK_WIDTH = 20;
    public static final int REMOVE_WIDTH = 14;

    // Where the mouse button went down or up, while the table handles that event.
    @Nullable
    private Point pointer;

    public LayerTable(TableModel model) {
        super(model);
        setTableHeader(null);
        // Keep the selected row highlighted when focus moves to the Inspector.
        putClientProperty(FlatClientProperties.STYLE, "selectionInactiveBackground: $Table.selectionBackground; selectionInactiveForeground: $Table.selectionForeground");
        setSelectionBackground(UIManager.getColor("Table.selectionBackground"));
        setSelectionForeground(UIManager.getColor("Table.selectionForeground"));
        setShowHorizontalLines(true);
        setRowSelectionAllowed(true);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setColumnSelectionAllowed(false);
        setIntercellSpacing(new Dimension(0, 0));
    }

    // Cut off the last row's grid line; in the Layers pane the next section header draws the line there.
    @Override
    public Dimension getPreferredSize() {
        return new Dimension(0, Math.max(0, getRowHeight() * getRowCount() - 1));
    }

    // Whether a press at p hits a control of the row, which acts without selecting it; the first column is the visibility checkbox.
    protected boolean isControl(int row, int col, Point p) {
        return col == 0;
    }

    @Override
    protected void processMouseEvent(MouseEvent e) {
        int id = e.getID();
        pointer = id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED ? e.getPoint() : null;
        super.processMouseEvent(e);
        pointer = null;
    }

    @Override
    public void changeSelection(int row, int col, boolean toggle, boolean extend) {
        if (pointer == null || !isControl(row, col, pointer))
            super.changeSelection(row, col, toggle, extend);
    }

    public final void onSelectionChanged(Runnable listener) {
        getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting())
                listener.run();
        });
    }

    // Selects the row, or the last one when the table ends before it.
    public final void selectRowOrLast(int row) {
        int last = getRowCount() - 1;
        if (last >= 0)
            getSelectionModel().setSelectionInterval(Math.min(row, last), Math.min(row, last));
    }

    public final void setColumn(int index, TableCellRenderer renderer, int width) {
        TableColumn column = getColumnModel().getColumn(index);
        column.setCellRenderer(renderer);
        if (width > 0) {
            column.setMinWidth(width);
            column.setPreferredWidth(width);
            column.setMaxWidth(width);
        }
    }

    public static TableCellRenderer visibilityRenderer(Predicate<Object> visible) {
        JCheckBox checkBox = new JCheckBox();
        return (table, value, selected, focused, row, column) -> {
            checkBox.setSelected(visible.test(value));
            checkBox.setBackground(selected ? table.getSelectionBackground() : table.getBackground());
            return checkBox;
        };
    }

    public static DefaultTableCellRenderer removeRenderer(Predicate<Object> deletable) {
        return new DefaultTableCellRenderer() {
            private final Font font = Buttons.getMaterialFont(getFont().getSize2D());

            @Override
            public void setValue(Object value) {
                setBorder(null); //!
                if (deletable.test(value)) {
                    setFont(font);
                    setText(Buttons.close);
                } else
                    setText(null);
            }
        };
    }

    // Image and timeline data can update faster than the sidebar needs to paint.
    public static class Deferred extends LayerTable implements Interfaces.LazyComponent {

        private boolean dirty;
        @Nullable
        private Rectangle dirtyRect;

        protected Deferred(TableModel model) {
            super(model);
            UITimer.register(this);
        }

        @Override
        public void repaint() {
            dirty = true;
        }

        @Override
        public void repaint(int x, int y, int width, int height) {
            if (dirtyRect == null)
                dirtyRect = new Rectangle(x, y, width, height);
            else
                dirtyRect.add(new Rectangle(x, y, width, height));
        }

        @Override
        public void lazyRepaint() {
            if (dirty)
                super.repaint();
            else if (dirtyRect != null)
                super.repaint(dirtyRect.x, dirtyRect.y, dirtyRect.width, dirtyRect.height);
            dirty = false;
            dirtyRect = null;
        }

    }

}
