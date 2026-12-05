package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;

import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JPanel;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingConstants;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;
import javax.swing.plaf.basic.BasicGraphicsUtils;

import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.TextEllipsis;
import org.helioviewer.jhv.gui.dialog.MetaDataDialog;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.Layer;
import org.helioviewer.jhv.timelines.TimelineLayer;

import com.jidesoft.swing.JideButton;

// Right pane content: one card with the options of the Layers pane's selection.
@SuppressWarnings("serial")
final class InspectorPanel extends JPanel {

    private final JPanel body = new JPanel(new BorderLayout());
    private final JCheckBox enabledBox = new JCheckBox();
    private final JPanel titleHost = new JPanel(new BorderLayout());
    private final JLabel titleLabel;
    private final JMenu titleMenu;
    private final JMenuBar menuBar = new JMenuBar();
    private final JideButton metaButton = new JideButton(Buttons.info);

    @Nullable
    private LayersSection activeSection;
    @Nullable
    private Object shown;
    private String title = "";
    private boolean middleEllipsis;

    InspectorPanel() {
        super(new BorderLayout());
        setVisible(false);

        enabledBox.setOpaque(false);
        enabledBox.setFocusPainted(false);
        enabledBox.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 2));
        enabledBox.setToolTipText("Show/hide");
        enabledBox.addActionListener(e -> {
            if (activeSection != null && shown != null)
                activeSection.setRowEnabled(shown, enabledBox.isSelected());
        });

        titleLabel = new JLabel() {
            // A title cut to the header width shows in full here.
            @Override
            public String getToolTipText(MouseEvent e) {
                return !title.equals(getText()) || getPreferredSize().width > getWidth() ? title : null;
            }
        };
        ToolTipManager.sharedInstance().registerComponent(titleLabel);
        titleLabel.setFont(UIGlobals.uiFontBold);
        titleLabel.setBorder(BorderFactory.createEmptyBorder(4, 2, 4, 4));

        titleMenu = new JMenu() {
            @Override
            public String getToolTipText(MouseEvent e) {
                return !title.equals(getText()) || getPreferredSize().width > getWidth() ? title : null;
            }
        };
        ToolTipManager.sharedInstance().registerComponent(titleMenu);
        titleMenu.setFont(UIGlobals.uiFontBold);
        titleMenu.setBorder(BorderFactory.createEmptyBorder(4, 2, 4, 4));
        titleMenu.setHorizontalAlignment(SwingConstants.LEFT);
        titleMenu.setHorizontalTextPosition(SwingConstants.LEADING);
        titleMenu.setIconTextGap(titleMenu.getFontMetrics(UIGlobals.uiFontBold).charWidth('\u00a0'));
        titleMenu.setCursor(UIGlobals.openHandCursor);
        titleMenu.setFocusable(true);
        titleMenu.registerKeyboardAction(e -> titleMenu.doClick(), KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), JComponent.WHEN_FOCUSED);
        titleMenu.registerKeyboardAction(e -> titleMenu.doClick(), KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), JComponent.WHEN_FOCUSED);

        titleMenu.setIcon(new Icon() {
            private final Font font = Buttons.getMaterialFont(12).deriveFont(Font.BOLD);
            private final FontMetrics titleMetrics = titleMenu.getFontMetrics(UIGlobals.uiFontBold);

            @Override
            public int getIconWidth() {
                return titleMenu.getFontMetrics(font).stringWidth(Buttons.chevronDownGlyph);
            }

            @Override
            public int getIconHeight() {
                return titleMetrics.getHeight();
            }

            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setFont(font);
                g2.setColor(UIManager.getColor("Label.disabledForeground"));
                BasicGraphicsUtils.drawString(titleMenu, g2, Buttons.chevronDownGlyph, x, y + titleMetrics.getAscent());
                g2.dispose();
            }
        });
        titleMenu.addMenuListener(new MenuListener() {
            @Override
            public void menuSelected(MenuEvent e) {
                populateMenu();
            }

            @Override
            public void menuDeselected(MenuEvent e) {
                titleMenu.removeAll();
            }

            @Override
            public void menuCanceled(MenuEvent e) {
                titleMenu.removeAll();
            }
        });

        // A menu bar gives the title menu Swing's top-level menu behavior without taking F10 from the main menu bar.
        menuBar.setBorder(null);
        menuBar.setOpaque(false);
        menuBar.setLayout(new BorderLayout());
        menuBar.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).clear();
        menuBar.add(titleMenu, BorderLayout.CENTER);
        titleHost.setOpaque(false);

        metaButton.setToolTipText("Metadata");
        metaButton.addActionListener(e -> {
            if (shown instanceof ImageLayer layer) {
                MetaDataDialog metaDialog = MetaDataDialog.getInstance();
                metaDialog.setMetaData(layer);
                metaDialog.showDialog();
            }
        });

        JPanel header = new JPanel(new BorderLayout()) {
            @Override
            public void doLayout() {
                super.doLayout();
                updateTitle();
            }

            // Trailing controls never make one header taller than another.
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                size.height = Math.max(titleMenu.getPreferredSize().height, enabledBox.getPreferredSize().height);
                // A long title is cut with an ellipsis; it never widens the Inspector.
                size.width -= titleHost.getPreferredSize().width;
                return size;
            }
        };
        header.add(enabledBox, BorderLayout.LINE_START);
        header.add(titleHost, BorderLayout.CENTER);
        header.add(metaButton, BorderLayout.LINE_END);

        add(header, BorderLayout.PAGE_START);
        add(body, BorderLayout.CENTER);
    }

    // A row without options has no card.
    void showSelection(@Nullable LayersSection section, @Nullable LayersSection.Selection selection) {
        dismissMenu();
        Component panel = selection == null ? null : selection.options();
        setContent(body, panel);
        activeSection = panel == null ? null : section;
        shown = panel == null ? null : selection.row();
        if (panel != null) {
            ComponentUtils.setEnabled(panel, selection.enabled());
            enabledBox.setSelected(selection.enabled());
            enabledBox.getAccessibleContext().setAccessibleName("Show " + selection.title());
            applySwitchable();
            setTitle(selection.title(), selection.row() instanceof TimelineLayer);
        }
        metaButton.setVisible(shown instanceof ImageLayer);
        setVisible(panel != null);
    }

    void refreshSwitchable(LayersSection section) {
        if (section == activeSection) {
            dismissMenu();
            applySwitchable();
            updateTitle();
        }
    }

    private void applySwitchable() {
        boolean switchable = activeSection != null && activeSection.getItems().size() > 1;
        setContent(titleHost, switchable ? menuBar : titleLabel);
    }

    private void populateMenu() {
        if (activeSection == null || shown == null)
            return;
        LayersSection section = activeSection;
        for (LayersSection.Item item : section.getItems()) {
            JRadioButtonMenuItem menuItem = new JRadioButtonMenuItem(item.title(), item.row() == shown);
            menuItem.addActionListener(e -> section.selectRow(item.row()));
            titleMenu.add(menuItem);
        }
    }

    private void dismissMenu() {
        if (titleMenu.isSelected())
            MenuSelectionManager.defaultManager().clearSelectedPath();
    }

    private void setTitle(String _title, boolean _middleEllipsis) {
        title = _title;
        middleEllipsis = _middleEllipsis;
        titleMenu.getAccessibleContext().setAccessibleName(title);
        titleLabel.getAccessibleContext().setAccessibleName(title);
        updateTitle();
    }

    private void updateTitle() {
        if (menuBar.getParent() != null)
            titleMenu.setText(formatTitle(titleMenu, titleMenu.getIcon().getIconWidth() + titleMenu.getIconTextGap()));
        else
            titleLabel.setText(formatTitle(titleLabel, 0));
    }

    private String formatTitle(JComponent component, int iconWidth) {
        int hostWidth = titleHost.getWidth();
        if (hostWidth <= 0)
            return title;
        Insets insets = component.getInsets();
        int width = hostWidth - insets.left - insets.right - iconWidth;
        FontMetrics metrics = component.getFontMetrics(component.getFont());
        return middleEllipsis ? TextEllipsis.middle(title, metrics, width) : TextEllipsis.end(title, metrics, width);
    }

    private static void setContent(JPanel host, @Nullable Component content) {
        Component current = host.getComponentCount() == 0 ? null : host.getComponent(0);
        if (current != content) {
            host.removeAll();
            if (content != null)
                host.add(content, BorderLayout.CENTER);
            host.revalidate();
            host.repaint();
        }
    }

    void nameUpdated(Layer layer) {
        dismissMenu();
        if (layer == shown) {
            enabledBox.getAccessibleContext().setAccessibleName("Show " + layer.getName());
            setTitle(layer.getName(), false);
        }
    }

}
