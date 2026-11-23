package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;

import javax.annotation.Nullable;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;

import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.BusyIndicator;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.CircularProgressUI;
import org.helioviewer.jhv.layers.ImageLayer;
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

    // Stacks renderers in a two-line row. A single renderer occupies the top line.
    static final class TwoLines extends JPanel implements TableCellRenderer {

        private final TableCellRenderer renderer;
        private final @Nullable TableCellRenderer lowerRenderer;
        private final JPanel blank = new JPanel();
        private int lineHeight;

        TwoLines(TableCellRenderer _renderer) {
            this(_renderer, null);
        }

        TwoLines(TableCellRenderer _renderer, @Nullable TableCellRenderer _lowerRenderer) {
            super(new GridLayout(2, 1));
            renderer = _renderer;
            lowerRenderer = _lowerRenderer;
            blank.setOpaque(false);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component first = renderer.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            Component second = lowerRenderer == null ? blank : lowerRenderer.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (first.getParent() != this || second.getParent() != this) {
                removeAll();
                add(first);
                add(second);
            }
            // Opaque only when selected, as DefaultTableCellRenderer, so the table's grid line stays visible.
            setOpaque(isSelected);
            setBackground(first.getBackground());
            lineHeight = table.getRowHeight(row) / 2;
            return this;
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            Component line = getComponent(lowerRenderer != null && e.getY() >= lineHeight ? 1 : 0);
            return line instanceof JComponent component ? component.getToolTipText() : null;
        }

    }

    private static final class StatusIcon extends BusyIndicator implements Icon {

        private final Font font;
        private final int size;
        private final int spinnerInset;
        private @Nullable String glyph;
        private @Nullable Integer percent;
        private @Nullable JProgressBar progressBar;

        StatusIcon(int width) {
            font = Buttons.getMaterialFont(Math.min(width, UIGlobals.uiFont.getSize2D()));
            size = Math.min(width, getFontMetrics(UIGlobals.uiFont).getHeight());
            int spinnerSize = Math.min(size, width - 2);
            setSize(spinnerSize, spinnerSize);
            spinnerInset = (size - spinnerSize + 1) / 2;
        }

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
            if (percent != null && percent >= 0) {
                if (progressBar == null) {
                    progressBar = new JProgressBar();
                    progressBar.setUI(new CircularProgressUI());
                    progressBar.setBorderPainted(false);
                    progressBar.setOpaque(false);
                    progressBar.setSize(size, size);
                }
                progressBar.setForeground(component.getForeground());
                progressBar.setValue(percent);
                progressBar.paint(g);
            } else if (percent != null) {
                g.translate(spinnerInset, spinnerInset);
                setForeground(component.getForeground());
                paintComponent(g);
            } else if (glyph != null) {
                g.setFont(font);
                FontMetrics metrics = g.getFontMetrics();
                g.drawString(glyph, (size - metrics.stringWidth(glyph)) / 2,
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
                setToolTipText(master ? layerName + " (master)" : layerName);
            }
        }

    }

    // Status and image downloads share the line below the remove glyph.
    static final class Status extends DefaultTableCellRenderer {

        private final StatusIcon status = new StatusIcon(LayerTable.REMOVE_WIDTH);
        Status() {
            setHorizontalAlignment(SwingConstants.CENTER);
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component component = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            setBorder(null);
            if (status.percent != null && status.percent < 0) {
                Rectangle rect = table.getCellRect(row, column, false);
                table.repaint(rect.x, rect.y, rect.width, rect.height); // lazy
            }
            return component;
        }

        @Override
        public void setValue(Object value) {
            setText(null);
            boolean local = value instanceof Layer layer && layer.isLocal();
            ImageLayer remote = !local && value instanceof ImageLayer image ? image : null;
            Integer activePercent = remote == null ? null : remote.getDownloadPercent();
            status.percent = activePercent;
            if (activePercent == null && value instanceof Layer layer && layer.isDownloading())
                status.percent = -1;
            status.glyph = local ? Buttons.fileOutline : remote != null ? Buttons.downloadGlyph : null;
            setIcon(status.percent != null || status.glyph != null ? status : null);
            setToolTipText(activePercent != null ? "Stop download" : remote != null ? "Download layer" : local && status.percent == null ? "Local" : null);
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
