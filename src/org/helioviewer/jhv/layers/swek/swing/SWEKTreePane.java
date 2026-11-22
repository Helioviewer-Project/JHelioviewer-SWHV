package org.helioviewer.jhv.layers.swek.swing;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;

import org.helioviewer.jhv.event.SWEKGroup;
import org.helioviewer.jhv.event.SWEKSupplier;
import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.component.BusyIndicator;
import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;

import com.formdev.flatlaf.util.UIScale;

@SuppressWarnings("serial")
final class SWEKTreePane extends JPanel {

    private final DefaultTreeModel treeModel;
    private final JTree tree;
    private final IdentityHashMap<SWEKGroup, JPanel> groupComponents = new IdentityHashMap<>();
    private final IdentityHashMap<SWEKGroup, DefaultMutableTreeNode> groupNodes = new IdentityHashMap<>();
    private final IdentityHashMap<SWEKSupplier, JPanel> supplierComponents = new IdentityHashMap<>();
    private final HashMap<SWEKSupplier, FilterPopup> filters = new HashMap<>();
    private final Timer loadingTimer;

    SWEKTreePane() {
        super(new BorderLayout());
        treeModel = createTreeModel(SWEKLayer.SESSION.catalog().getGroups());
        for (SWEKGroup group : SWEKLayer.SESSION.catalog().getGroups()) {
            groupComponents.computeIfAbsent(group, this::createGroupComponent);
            for (SWEKSupplier supplier : SWEKLayer.SESSION.catalog().getSuppliers(group))
                supplierComponents.computeIfAbsent(supplier, this::createSupplierComponent);
        }
        // Busy indicators and Filter buttons end at one right edge, supplier rows one tree indent deeper;
        // a supplier name longer than its row is cut and shown in full in its tooltip.
        int indent = UIManager.getInt("Tree.leftChildIndent") + UIManager.getInt("Tree.rightChildIndent");
        int rowWidth = 0;
        for (JPanel row : groupComponents.values())
            rowWidth = Math.max(rowWidth, naturalWidth(row));
        for (JPanel row : supplierComponents.values()) {
            if (row.getComponentCount() > 1)
                rowWidth = Math.max(rowWidth, naturalWidth(row) + indent);
        }
        for (JPanel row : groupComponents.values())
            row.setPreferredSize(new Dimension(rowWidth, row.getComponent(1).getPreferredSize().height));
        int supplierWidth = rowWidth - indent;
        for (JPanel row : supplierComponents.values()) {
            JCheckBox checkBox = (JCheckBox) row.getComponent(0);
            int trailing = row.getComponentCount() > 1 ? row.getComponent(1).getPreferredSize().width : 0;
            Dimension size = checkBox.getPreferredSize();
            if (size.width + trailing > supplierWidth) {
                checkBox.setPreferredSize(new Dimension(supplierWidth - trailing, size.height));
                checkBox.setToolTipText(checkBox.getText());
            }
            if (trailing > 0)
                row.setPreferredSize(new Dimension(supplierWidth, row.getComponent(1).getPreferredSize().height));
        }

        tree = new JTree(treeModel);
        tree.setRootVisible(false);
        tree.setEditable(true);
        tree.setShowsRootHandles(true);
        tree.setSelectionModel(null);
        tree.setCellRenderer(new Renderer());
        tree.setCellEditor(new Editor());
        for (int i = 0; i < tree.getRowCount(); i++)
            tree.expandRow(i);

        loadingTimer = new Timer(500, e -> repaintBusyGroups());

        setBorder(BorderFactory.createEmptyBorder());
        add(tree, BorderLayout.CENTER);
    }

    private DefaultTreeModel createTreeModel(List<SWEKGroup> groups) {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Root");
        DefaultTreeModel model = new DefaultTreeModel(root);
        for (SWEKGroup group : groups) {
            DefaultMutableTreeNode groupNode = new DefaultMutableTreeNode(group);
            groupNodes.put(group, groupNode);
            for (SWEKSupplier supplier : SWEKLayer.SESSION.catalog().getSuppliers(group)) {
                groupNode.add(new DefaultMutableTreeNode(supplier));
            }
            root.add(groupNode);
        }
        return model;
    }

    private void groupBusyChanged(SWEKGroup group) {
        DefaultMutableTreeNode groupNode = groupNodes.get(group);
        if (groupNode != null)
            treeModel.nodeChanged(groupNode);
    }

    private void repaintBusyGroups() {
        boolean anyBusy = false;
        for (Map.Entry<SWEKGroup, DefaultMutableTreeNode> entry : groupNodes.entrySet()) {
            if (SWEKLayer.SESSION.isGroupBusy(entry.getKey())) {
                anyBusy = true;
                repaintGroup(entry.getValue());
            }
        }

        if (!anyBusy)
            loadingTimer.stop();
    }

    private void repaintGroup(DefaultMutableTreeNode groupNode) {
        Rectangle bounds = tree.getPathBounds(new TreePath(groupNode.getPath()));
        if (bounds != null)
            tree.repaint(bounds);
    }

    private Component componentFor(Object value) {
        Component component = null;
        if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof SWEKGroup group) {
            boolean busy = SWEKLayer.SESSION.isGroupBusy(group);
            if (busy && !loadingTimer.isRunning())
                loadingTimer.start();
            JPanel row = groupComponents.get(group);
            row.getComponent(1).setVisible(busy);
            component = row;
        } else if (value instanceof DefaultMutableTreeNode node && node.getUserObject() instanceof SWEKSupplier supplier) {
            JPanel row = supplierComponents.get(supplier);
            ((JCheckBox) row.getComponent(0)).setSelected(SWEKLayer.SESSION.isSupplierActive(supplier));
            component = row;
        }

        if (component != null)
            ComponentUtils.setEnabled(component, tree.isEnabled());
        return component;
    }

    private static int naturalWidth(JPanel row) {
        int width = 0;
        for (Component child : row.getComponents())
            width += child.getPreferredSize().width;
        return width;
    }

    private JPanel createGroupComponent(SWEKGroup group) {
        JLabel label = new JLabel(group.getName());
        label.setIcon(new SWEKIcon(group.getIconKey(), UIScale.scale(SWEKIconImages.TEXT)));
        int size = label.getPreferredSize().height;

        BusyIndicator busyIndicator = new BusyIndicator();
        busyIndicator.setOpaque(false);
        busyIndicator.setVisible(SWEKLayer.SESSION.isGroupBusy(group));
        busyIndicator.setPreferredSize(new Dimension(size, size));

        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(label, BorderLayout.LINE_START);
        panel.add(busyIndicator, BorderLayout.LINE_END);
        return panel;
    }

    private JPanel createSupplierComponent(SWEKSupplier supplier) {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);

        JCheckBox checkBox = new JCheckBox(supplier.displayName(), SWEKLayer.SESSION.isSupplierActive(supplier));
        checkBox.addActionListener(e -> SWEKLayer.SESSION.setSupplierActive(supplier, checkBox.isSelected()));
        checkBox.setFocusPainted(false);
        checkBox.setOpaque(false);
        panel.add(checkBox, BorderLayout.LINE_START);

        if (supplier.containsFilter()) {
            JButton filterButton = new JButton("Filter");
            filterButton.setMargin(new Insets(0, 2, 0, 2));
            filterButton.setRequestFocusEnabled(false);
            filterButton.addActionListener(e -> {
                // The tree can forward a release after the pointer has left the editor button.
                if (EventQueue.getCurrentEvent() instanceof MouseEvent release && release.getID() == MouseEvent.MOUSE_RELEASED
                        && release.getComponent() == filterButton && !filterButton.contains(release.getPoint()))
                    return;
                toggleFilter(supplier, filterButton);
            });
            panel.add(filterButton, BorderLayout.LINE_END);
        }
        return panel;
    }

    private void toggleFilter(SWEKSupplier supplier, Component anchor) {
        if (!anchor.isShowing())
            return;
        FilterPopup popup = filters.computeIfAbsent(supplier, FilterPopup::new);
        popup.addExcludedComponent(anchor);
        if (popup.isPopupVisible())
            popup.hidePopup();
        else
            popup.showPopup(anchor);
    }

    private void hideFilters() {
        filters.values().forEach(FilterPopup::hidePopup);
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (!enabled)
            hideFilters();
        tree.setEnabled(enabled);
        groupComponents.values().forEach(component -> ComponentUtils.setEnabled(component, enabled));
        supplierComponents.values().forEach(component -> ComponentUtils.setEnabled(component, enabled));
    }

    @Override
    public void addNotify() {
        super.addNotify();
        SWEKLayer.SESSION.setGroupChangedCallback(this::groupBusyChanged);
    }

    @Override
    public void removeNotify() {
        SWEKLayer.SESSION.setGroupChangedCallback(_ -> {});
        loadingTimer.stop();
        hideFilters();
        super.removeNotify();
    }

    private final class Renderer extends DefaultTreeCellRenderer {

        @Override
        public Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded, boolean leaf, int row, boolean hasFocus) {
            Component component = componentFor(value);
            if (component != null)
                return component;
            return super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
        }

    }

    private final class Editor extends DefaultCellEditor {

        Editor() {
            super(new JCheckBox());
        }

        @Override
        public Component getTreeCellEditorComponent(JTree tree, Object value, boolean selected, boolean expanded, boolean leaf, int row) {
            Component component = componentFor(value);
            if (component != null)
                return component;
            return super.getTreeCellEditorComponent(tree, value, selected, expanded, leaf, row);
        }

    }

}
