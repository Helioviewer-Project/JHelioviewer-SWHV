package org.helioviewer.jhv.gui.dialog;

import org.helioviewer.jhv.io.SynopticClient;
import org.helioviewer.jhv.io.catalog.SynopticCatalog;

@SuppressWarnings("serial")
public final class SynopticDialog extends CatalogDialog<SynopticClient.SynopticMap> {

    private static SynopticDialog instance;

    public static SynopticDialog getInstance() {
        return instance == null ? instance = new SynopticDialog() : instance;
    }

    private SynopticDialog() {
        super("New Synoptic Layer", SynopticCatalog.instance());
    }

}
