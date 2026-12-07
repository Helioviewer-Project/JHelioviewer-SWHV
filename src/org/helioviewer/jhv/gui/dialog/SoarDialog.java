package org.helioviewer.jhv.gui.dialog;

import org.helioviewer.jhv.io.SoarClient;
import org.helioviewer.jhv.io.catalog.SoarCatalog;

@SuppressWarnings("serial")
public final class SoarDialog extends CatalogDialog<SoarClient.DataItem> {

    private static SoarDialog instance;

    public static SoarDialog getInstance() {
        return instance == null ? instance = new SoarDialog() : instance;
    }

    private SoarDialog() {
        super("New SOAR Layer", SoarCatalog.instance());
    }

}
