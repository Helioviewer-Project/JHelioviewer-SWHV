package org.helioviewer.jhv.gui.component;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseEvent;

import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import javax.swing.plaf.basic.BasicGraphicsUtils;

import org.helioviewer.jhv.gui.UIGlobals;

// This panel consists of a toggle button and one arbitrary component. Clicking
// the toggle button will toggle the visibility of the component.
@SuppressWarnings({"serial", "this-escape"})
public class CollapsiblePane extends JComponent implements ActionListener {

    final JToggleButton toggleButton;
    private final JComponent managed;
    private final JPanel header;
    private final boolean flat;
    private String title;
    private boolean middleEllipsis;

    public CollapsiblePane(String _title, JComponent _managed, boolean startExpanded) {
        this(_title, _managed, startExpanded, false);
    }

    // A flat pane has a plain section header with a muted chevron instead of the gradient bar.
    public CollapsiblePane(String _title, JComponent _managed, boolean startExpanded, boolean _flat) {
        setLayout(new BorderLayout());

        managed = _managed;
        managed.setVisible(startExpanded);
        flat = _flat;

        if (flat) {
            toggleButton = new JToggleButton() {
                // A title cut to the header width shows in full here.
                @Override
                public String getToolTipText(MouseEvent e) {
                    return !title.equals(getText()) || getPreferredSize().width > getWidth() ? title : null;
                }
            };
            ToolTipManager.sharedInstance().registerComponent(toggleButton);
            // The plain title is cut with an ellipsis; the chevron is the icon.
            toggleButton.setIcon(new Icon() {
                // Bold, as the title beside it.
                private final Font font = Buttons.getMaterialFont(12).deriveFont(Font.BOLD);
                private final FontMetrics title = toggleButton.getFontMetrics(UIGlobals.uiFontBold);

                private String glyph() {
                    return (toggleButton.isSelected() ? MaterialDesign.CHEVRON_DOWN : MaterialDesign.CHEVRON_RIGHT).toString();
                }

                @Override
                public int getIconWidth() {
                    return toggleButton.getFontMetrics(font).stringWidth(glyph());
                }

                @Override
                public int getIconHeight() {
                    return title.getHeight();
                }

                @Override
                public void paintIcon(Component c, Graphics g, int x, int y) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setFont(font);
                    g2.setColor(UIManager.getColor("Label.disabledForeground"));
                    BasicGraphicsUtils.drawString(toggleButton, g2, glyph(), x, y + title.getAscent());
                    g2.dispose();
                }
            });
            // A non-breaking space between the chevron and the title.
            toggleButton.setIconTextGap(toggleButton.getFontMetrics(UIGlobals.uiFontBold).charWidth('\u00a0'));
            toggleButton.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
            toggleButton.setContentAreaFilled(false);
            toggleButton.setBorderPainted(false);
            toggleButton.setFocusPainted(false);
            toggleButton.setHorizontalAlignment(SwingConstants.LEFT);
            toggleButton.setFont(UIGlobals.uiFontBold);
        } else {
            toggleButton = new CollapsiblePaneButton();
            toggleButton.setFont(UIGlobals.uiFontSmallBold);
        }
        toggleButton.setSelected(startExpanded);
        toggleButton.addActionListener(this);
        setTitle(_title);

        header = flat ? new JPanel(new BorderLayout()) {
            @Override
            public void doLayout() {
                super.doLayout();
                if (middleEllipsis)
                    updateTitle();
            }

            // Trailing components never make one header taller than another.
            @Override
            public Dimension getPreferredSize() {
                Dimension size = super.getPreferredSize();
                size.height = toggleButton.getPreferredSize().height;
                // A long title is cut with an ellipsis; it never widens the card.
                size.width -= toggleButton.getPreferredSize().width;
                return size;
            }
        } : new JPanel(new BorderLayout());
        if (flat)
            header.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 2));
        header.add(toggleButton, BorderLayout.CENTER);

        add(header, BorderLayout.PAGE_START);
        add(managed, BorderLayout.CENTER);
    }

    public boolean isExpanded() {
        return managed.isVisible();
    }

    public void addHeaderComponent(JComponent component) {
        header.add(component, BorderLayout.LINE_END);
    }

    public void setTitle(String _title) {
        setTitle(_title, false);
    }

    public void setTitle(String _title, boolean _middleEllipsis) {
        title = _title;
        if (_middleEllipsis || middleEllipsis)
            toggleButton.getAccessibleContext().setAccessibleName(_middleEllipsis ? title : null);
        middleEllipsis = _middleEllipsis;
        updateTitle();
    }

    private void updateTitle() {
        if (!flat) {
            toggleButton.setText((toggleButton.isSelected() ? Buttons.chevronDown : Buttons.chevronRight) + title);
        } else if (middleEllipsis && toggleButton.getWidth() > 0) {
            Insets insets = toggleButton.getInsets();
            int width = toggleButton.getWidth() - insets.left - insets.right - toggleButton.getIcon().getIconWidth() - toggleButton.getIconTextGap();
            FontMetrics metrics = toggleButton.getFontMetrics(toggleButton.getFont());
            toggleButton.setText(TextEllipsis.middle(title, metrics, width));
        } else {
            toggleButton.setText(title);
        }
    }

    public void setExpanded(boolean expanded) {
        boolean previous = managed.isVisible();
        managed.setVisible(expanded);
        toggleButton.setSelected(expanded);
        updateTitle();
        firePropertyChange("expanded", previous, expanded);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        setExpanded(!managed.isVisible());
    }

}
