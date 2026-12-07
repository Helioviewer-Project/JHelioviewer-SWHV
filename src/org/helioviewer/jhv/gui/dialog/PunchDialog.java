package org.helioviewer.jhv.gui.dialog;

import org.helioviewer.jhv.io.PunchClient;
import org.helioviewer.jhv.io.catalog.PunchCatalog;

@SuppressWarnings("serial")
public final class PunchDialog extends CatalogDialog<PunchClient.DataItem> {

    private static PunchDialog instance;

    public static PunchDialog getInstance() {
        return instance == null ? instance = new PunchDialog() : instance;
    }

    private PunchDialog() {
        super("New PUNCH Layer", PunchCatalog.instance());
    }

}
