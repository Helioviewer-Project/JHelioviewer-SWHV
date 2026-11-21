package org.helioviewer.jhv.layers.selector;

import java.awt.Component;

import javax.annotation.Nullable;
import javax.swing.JComponent;

public interface LayersSection {

    // The section prepares its Inspector controls, including their enabled state.
    record Selection(Object row, String title, @Nullable JComponent plotOptions, @Nullable Component options) {}

    JComponent getList();

    @Nullable
    Selection getSelection();

    void clearSelection();

    void setChangeListener(Runnable listener);

    interface Events extends LayersSection {
        boolean hasRows();

        void setTimelinesAvailable(boolean available);
    }

}
