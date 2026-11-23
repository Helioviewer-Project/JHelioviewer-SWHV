package org.helioviewer.jhv.layers.selector;

import java.awt.Component;

import javax.annotation.Nullable;
import javax.swing.JComponent;

public interface LayersSection {

    // The selected row with its Inspector controls, which are disabled with the row.
    record Selection(Object row, String title, @Nullable Component options, boolean enabled) {}

    JComponent getList();

    @Nullable
    Selection getSelection();

    void clearSelection();

    void setChangeListener(Runnable listener);

}
