package org.helioviewer.jhv.gui.component;

import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;

import javax.swing.JComponent;
import javax.swing.JToggleButton;

import org.helioviewer.jhv.gui.UIGlobals;

// This panel consists of a toggle button and one arbitrary component. Clicking
// the toggle button will toggle the visibility of the component.
@SuppressWarnings({"serial", "this-escape"})
public class CollapsiblePane extends JComponent implements ActionListener {

    private final JToggleButton toggleButton;
    private final JComponent managed;
    private final String title;

    public CollapsiblePane(String _title, JComponent _managed, boolean startExpanded) {
        setLayout(new BorderLayout());

        title = _title;
        managed = _managed;
        managed.setVisible(startExpanded);

        toggleButton = new CollapsiblePaneButton();
        toggleButton.setFont(UIGlobals.uiFontSmallBold);
        toggleButton.setSelected(startExpanded);
        toggleButton.addActionListener(this);
        updateTitle();

        add(toggleButton, BorderLayout.PAGE_START);
        add(managed, BorderLayout.CENTER);
    }

    public boolean isExpanded() {
        return managed.isVisible();
    }

    private void updateTitle() {
        toggleButton.setText((toggleButton.isSelected() ? Buttons.chevronDown : Buttons.chevronRight) + title);
    }

    @Override
    public void actionPerformed(ActionEvent e) {
        managed.setVisible(toggleButton.isSelected());
        updateTitle();
    }

}
