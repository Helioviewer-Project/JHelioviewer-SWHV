package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.util.List;

import javax.annotation.Nullable;
import javax.swing.JComponent;

public interface LayersSection {

    // A section row listed in the Inspector header menu.
    record Item(Object row, String title) {}

    // The selected row with its Inspector controls, which are disabled with the row.
    record Selection(Object row, String title, @Nullable Component options, boolean enabled) {}

    JComponent getList();

    @Nullable
    Selection getSelection();

    List<Item> getItems();

    void selectRow(Object row);

    void setRowEnabled(Object row, boolean enabled);

    void clearSelection();

    void setChangeListener(Runnable listener);

}
