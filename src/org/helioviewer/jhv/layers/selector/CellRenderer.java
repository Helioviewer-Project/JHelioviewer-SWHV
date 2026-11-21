package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;

import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;

import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.BusyIndicator;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.layers.Layers;

@SuppressWarnings("serial")
class CellRenderer {

    // Visibility on the first line, master on the second, for the two-line image rows.
    static final class EnabledMaster extends JPanel implements TableCellRenderer {

        private final JCheckBox checkBox = new JCheckBox();
        private final JRadioButton radio = new JRadioButton();
        private int secondLine;

        EnabledMaster() {
            super(new GridLayout(2, 1));
            checkBox.setOpaque(false);
            radio.setOpaque(false);
            add(checkBox);
            add(radio);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            if (value instanceof Layer layer) {
                checkBox.setSelected(layer.isEnabled());
                radio.setSelected(layer == Layers.getActiveImageLayer());
            }
            // Opaque only when selected, as DefaultTableCellRenderer, so the grid line of other rows stays visible.
            setOpaque(isSelected);
            setBackground(table.getSelectionBackground());
            secondLine = table.getRowHeight() / 2;
            return this;
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            if (e.getY() < secondLine)
                return null;
            return radio.isSelected() ? "Master layer (drives time ticks and Observer viewpoint)" : "Set as master layer";
        }

    }

    // Shows a single-line renderer on the first line of a two-line image row.
    static final class FirstLine extends JPanel implements TableCellRenderer {

        private final TableCellRenderer renderer;
        private final JPanel secondLine = new JPanel();

        FirstLine(TableCellRenderer _renderer) {
            super(new GridLayout(2, 1));
            renderer = _renderer;
            secondLine.setOpaque(false);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component first = renderer.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (first.getParent() != this) {
                removeAll();
                add(first);
                add(secondLine);
            }
            // Opaque only when selected, as DefaultTableCellRenderer, so the table's grid line stays visible.
            setOpaque(isSelected);
            setBackground(first.getBackground());
            setToolTipText(first instanceof JComponent component ? component.getToolTipText() : null);
            return this;
        }

    }

    private static final class StatusIcon extends BusyIndicator implements Icon {

        private final Font font = Buttons.getMaterialFont(UIGlobals.uiFont.getSize2D());
        private final int size = getFontMetrics(UIGlobals.uiFont).getHeight();
        private boolean downloading;

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component component, Graphics graphics, int x, int y) {
            Graphics g = graphics.create();
            g.translate(x, y);
            g.setColor(component.getForeground());
            if (downloading) {
                setSize(size, size);
                setForeground(component.getForeground());
                paintComponent(g);
            } else {
                g.setFont(font);
                FontMetrics metrics = g.getFontMetrics();
                g.drawString(Buttons.fileOutline, (size - metrics.stringWidth(Buttons.fileOutline)) / 2,
                        (size - metrics.getHeight()) / 2 + metrics.getAscent());
            }
            g.dispose();
        }

    }

    static final class Name extends DefaultTableCellRenderer {

        @Override
        public void setValue(Object value) {
            if (value instanceof Layer layer) {
                String layerName = layer.getName();
                boolean master = layer == Layers.getActiveImageLayer();
                setText(layerName);
                setFont(master ? UIGlobals.uiFontBold : UIGlobals.uiFont);
                // Image and model rows show their time on the second line.
                String time = layer.section() == Layer.Section.Overlays ? layer.getTimeString() : null;
                setToolTipText(master ? layerName + " (master)" : time == null ? layerName : layerName + " " + time);
            }
        }

    }

    // Loading and local-file status share a fixed column.
    static final class Status extends DefaultTableCellRenderer {

        private final StatusIcon status = new StatusIcon();

        Status() {
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component component = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setBorder(null);
            if (status.downloading) {
                Rectangle rect = table.getCellRect(row, column, false);
                table.repaint(rect.x, rect.y, rect.width, rect.height); // lazy
            }
            return component;
        }

        @Override
        public void setValue(Object value) {
            setText(null);
            status.downloading = value instanceof Layer layer && layer.isDownloading();
            boolean local = value instanceof Layer layer && layer.isLocal();
            setIcon(status.downloading || local ? status : null);
            setToolTipText(local && !status.downloading ? "Local" : null);
        }

    }

    static final class Remove extends DefaultTableCellRenderer {

        private final Font font = Buttons.getMaterialFont(getFont().getSize2D());

        @Override
        public void setValue(Object value) {
            setBorder(null); //!
            if (value instanceof Layer layer && layer.isDeletable()) {
                setFont(font);
                setText(Buttons.close);
            } else
                setText(null);
        }

    }

}
