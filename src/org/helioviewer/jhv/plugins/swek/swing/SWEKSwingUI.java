package org.helioviewer.jhv.plugins.swek.swing;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableModel;
import javax.swing.table.TableRowSorter;

import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.event.RelatedEvents;
import org.helioviewer.jhv.event.SWEKSession;
import org.helioviewer.jhv.event.SWEKSupplier;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.gui.AwtInputAdapter;
import org.helioviewer.jhv.gui.MainFrame;
import org.helioviewer.jhv.input.PointerEvent;
import org.helioviewer.jhv.layers.selector.LayerTable;
import org.helioviewer.jhv.layers.selector.LayersPanel;
import org.helioviewer.jhv.layers.selector.LayersSection;
import org.helioviewer.jhv.plugins.swek.EventTimelineLayer;
import org.helioviewer.jhv.plugins.swek.SWEKLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;

// Swing side of SWEK: Events section, filter and information windows, and canvas cursor.
@SuppressWarnings("serial")
public final class SWEKSwingUI implements SWEKLayer.CanvasUi, EventTimelineLayer.Ui, LayersSection.Events {

    private static final Cursor handCursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR);
    private static final int xOffset = 12;
    private static final int yOffset = 12;

    private static final int CHECK = 0;
    private enum View { CANVAS, TIMELINE }

    private final EventTimelineLayer timeline;
    private final SWEKTreePane tree;
    private final LayerTable table = new LayerTable(new DefaultTableModel(
            new Object[][]{{View.CANVAS, "Images overlay"}, {View.TIMELINE, "Timelines overlay"}}, new Object[2]) {
        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    });
    private final TableRowSorter<TableModel> rows;
    private final JPanel options = new JPanel(new BorderLayout());
    private final JPanel iconsRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
    private final JCheckBox icons = new JCheckBox("Icons");
    private Runnable changeListener = () -> {};
    @Nullable
    private SWEKLayer canvas;
    private boolean timelinesAvailable;

    final SWEKSession session;
    private final LayersPanel sidebar;
    private final HashMap<SWEKSupplier, FilterPopup> filters = new HashMap<>();
    private final Set<SWEKEventInformationDialog> information = new HashSet<>();
    private Cursor lastCursor;
    private boolean closed;

    public SWEKSwingUI(SWEKSession _session, EventTimelineLayer _timeline, LayersPanel _sidebar) {
        session = _session;
        timeline = _timeline;
        sidebar = _sidebar;
        tree = new SWEKTreePane(session, this);
        rows = table.filterRows(value -> value == View.CANVAS ? canvas != null : timelinesAvailable);
        table.setColumn(CHECK, LayerTable.visibilityRenderer(value -> value == View.CANVAS ? canvas.isEnabled() : timeline.isEnabled()), LayerTable.CHECK_WIDTH);
        table.onSelectionChanged(this::selectionChanged);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                if (row < 0 || table.columnAtPoint(e.getPoint()) != CHECK)
                    return;
                if (view(row) == View.CANVAS) {
                    canvas.setEnabled(!canvas.isEnabled());
                    DisplayController.render();
                } else {
                    TimelineLayers.setEnabled(timeline, !timeline.isEnabled());
                }
            }
        });

        icons.addActionListener(e -> {
            if (canvas != null)
                canvas.setIcons(icons.isSelected());
        });
        iconsRow.setBorder(BorderFactory.createEmptyBorder(2, 2, 2, 2));
        iconsRow.add(icons);
        options.setBorder(BorderFactory.createEmptyBorder(0, 0, 1, 0));
        options.add(iconsRow, BorderLayout.PAGE_START);
        options.add(tree, BorderLayout.CENTER);
    }

    public void install(@Nullable SWEKLayer layer) {
        setCanvas(layer);
        sidebar.setEvents(this);
    }

    @Override
    public JComponent getList() {
        return table;
    }

    @Override
    public boolean hasRows() {
        return table.getRowCount() != 0;
    }

    @Nullable
    @Override
    public LayersSection.Selection getSelection() {
        int row = table.getSelectedRow();
        return switch (view(row)) {
            case CANVAS -> new LayersSection.Selection(canvas, "Events", null, options);
            case TIMELINE -> new LayersSection.Selection(timeline, "Events", null, options);
            case null -> null;
        };
    }

    @Override
    public void clearSelection() {
        table.clearSelection();
    }

    @Override
    public void setChangeListener(Runnable listener) {
        changeListener = listener;
    }

    public void setCanvas(@Nullable SWEKLayer layer) {
        if (canvas == layer)
            return;
        canvas = layer;
        hideFilters();
        updateRows();
    }

    @Override
    public void setTimelinesAvailable(boolean available) {
        if (timelinesAvailable != available) {
            timelinesAvailable = available;
            updateRows();
        }
    }

    private void updateRows() {
        rows.sort();
        table.revalidate();
        selectionChanged();
    }

    @Override
    public void visibilityChanged(SWEKLayer layer) {
        if (layer == canvas)
            refreshVisibility();
    }

    @Override
    public void visibilityChanged(EventTimelineLayer layer) {
        if (layer == timeline && timelinesAvailable)
            refreshVisibility();
    }

    private void refreshVisibility() {
        table.repaint();
        refreshOptions();
    }

    @Nullable
    private View view(int row) {
        return row < 0 || row >= table.getRowCount() ? null : (View) table.getValueAt(row, CHECK);
    }

    private void selectionChanged() {
        refreshOptions();
        changeListener.run();
    }

    private void refreshOptions() {
        boolean canvasEnabled = canvas != null && canvas.isEnabled();
        boolean showIcons = view(table.getSelectedRow()) == View.CANVAS;
        iconsRow.setVisible(showIcons);
        icons.setEnabled(canvasEnabled);
        icons.setSelected(showIcons && canvas.isIcons());
        boolean filtersEnabled = canvasEnabled || timelinesAvailable && timeline.isEnabled();
        tree.setEnabled(filtersEnabled);
        if (!filtersEnabled || table.getSelectedRow() < 0)
            hideFilters();
    }

    private void hideFilters() {
        filters.values().forEach(FilterPopup::hidePopup);
    }

    public void close() {
        closed = true;
        sidebar.setEvents(null);
        hideFilters();
        filters.clear();
        for (SWEKEventInformationDialog dialog : List.copyOf(information))
            dialog.dispose();
        information.clear();
    }

    void toggleFilter(SWEKSupplier supplier, Component anchor) {
        if (closed || !anchor.isShowing())
            return;
        FilterPopup popup = filters.computeIfAbsent(supplier, value -> new FilterPopup(session, value));
        popup.addExcludedComponent(anchor);
        if (popup.isPopupVisible())
            popup.hidePopup();
        else
            popup.showPopup(anchor);
    }

    private boolean showInformation(RelatedEvents related, SolarEvent event, Consumer<SWEKEventInformationDialog> position) {
        if (closed) return false;
        SWEKEventInformationDialog dialog = new SWEKEventInformationDialog(this, related, event);
        information.add(dialog);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                information.remove(dialog);
            }
        });
        dialog.pack();
        position.accept(dialog);
        dialog.setVisible(true);
        return true;
    }

    void open(RelatedEvents related, SolarEvent event) {
        showInformation(related, event, _ -> {});
    }

    @Override
    public void open(RelatedEvents related, SolarEvent event, Point locationOnScreen) {
        showInformation(related, event, dialog -> dialog.setLocation(locationOnScreen));
    }

    @Override
    public void open(RelatedEvents related, SolarEvent event, PointerEvent e) {
        boolean opened = showInformation(related, event, dialog -> {
            Component canvas = MainFrame.getRenderComponent();
            dialog.setLocation(calcWindowPosition(canvas, AwtInputAdapter.toAwtPoint(e), dialog.getWidth(), dialog.getHeight()));
        });
        if (opened)
            MainFrame.getRenderComponent().setCursor(handCursor);
    }

    @Override
    public void setHand(boolean hand) {
        Component canvas = MainFrame.getRenderComponent();
        Cursor cursor = canvas.getCursor();
        if (handCursor != cursor)
            lastCursor = cursor;
        canvas.setCursor(hand ? handCursor : lastCursor != null ? lastCursor : Cursor.getDefaultCursor());
    }

    private static Point calcWindowPosition(Component component, Point p, int hekWidth, int hekHeight) {
        int compWidth = component.getWidth();
        int compHeight = component.getHeight();
        Point compLoc = component.getLocationOnScreen();
        int compLocX = compLoc.x;
        int compLocY = compLoc.y;

        boolean yCoordInMiddle = false;
        int yCoord;
        if (p.y + hekHeight + yOffset < compHeight) {
            yCoord = p.y + compLocY + yOffset;
        } else {
            yCoord = p.y + compLocY - hekHeight - yOffset;
            if (yCoord < compLocY) {
                yCoord = compLocY + compHeight - hekHeight;
                if (yCoord < compLocY) {
                    yCoord = compLocY;
                }
                yCoordInMiddle = true;
            }
        }

        int xCoord;
        if (p.x + hekWidth + xOffset < compWidth) {
            xCoord = p.x + compLocX + xOffset;
        } else {
            xCoord = p.x + compLocX - hekWidth - xOffset;
            if (xCoord < compLocX && !yCoordInMiddle) {
                xCoord = compLocX + compWidth - hekWidth;
            }
        }

        return new Point(xCoord, yCoord);
    }

}
