package org.helioviewer.jhv.plugins.swek.swing;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GraphicsConfiguration;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JPanel;

import org.helioviewer.jhv.event.SWEK;
import org.helioviewer.jhv.event.SWEKSession;
import org.helioviewer.jhv.event.SWEKSupplier;

import com.jidesoft.popup.JidePopup;

@SuppressWarnings("serial")
final class FilterPopup extends JidePopup {

    FilterPopup(SWEKSession session, SWEKSupplier supplier) {
        JButton applyButton = new JButton("Apply");

        List<FilterPanel> filterPanels = new ArrayList<>();
        for (SWEK.Parameter parameter : supplier.getParameterList()) {
            SWEK.ParameterFilter filter = parameter.filter();
            if (filter == null)
                continue;
            for (SWEK.Operand operand : filter.operands())
                filterPanels.add(new FilterPanel(parameter, operand, () -> applyButton.setEnabled(true)));
        }

        JPanel filterPanel = new JPanel(new GridLayout(filterPanels.size() + 1, 1));
        filterPanels.forEach(filterPanel::add);

        applyButton.addActionListener(e -> {
            List<SWEK.Param> selected = new ArrayList<>();
            for (FilterPanel panel : filterPanels) {
                SWEK.Param value = panel.filter();
                if (value != null) selected.add(value);
            }
            session.setFilters(supplier, selected);
            applyButton.setEnabled(false);
        });
        filterPanel.add(applyButton);

        setResizable(false);
        setDefaultFocusComponent(filterPanels.isEmpty() ? applyButton : filterPanels.getFirst().focusControl());
        add(filterPanel);
    }

    @Override
    protected Point getPopupLocation(Point point, Dimension size, Component owner) {
        GraphicsConfiguration config = owner.getGraphicsConfiguration();
        Rectangle screen = config.getBounds();
        Insets insets = owner.getToolkit().getScreenInsets(config);
        int left = screen.x + insets.left;
        int right = screen.x + screen.width - insets.right;
        int top = screen.y + insets.top;
        int bottom = screen.y + screen.height - insets.bottom;
        int x = point.x + owner.getWidth() - size.width;
        int y = point.y - size.height;
        if (y < top)
            y = point.y + owner.getHeight();
        return new Point(Math.clamp(x, left, Math.max(left, right - size.width)),
                Math.clamp(y, top, Math.max(top, bottom - size.height)));
    }

}
