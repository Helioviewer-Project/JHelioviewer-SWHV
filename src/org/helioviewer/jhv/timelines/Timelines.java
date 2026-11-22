package org.helioviewer.jhv.timelines;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.time.TimeListener;
import org.helioviewer.jhv.timelines.band.BandReaderHapi;
import org.helioviewer.jhv.timelines.draw.DrawController;
import org.helioviewer.jhv.timelines.radio.RadioData;

// Timelines model: layers, draw controller and the HAPI catalog, without any UI.
public final class Timelines {

    public interface Listener {
        void catalogLoaded(BandReaderHapi.CatalogData catalogData);
    }

    private static final String VISIBLE = "display.timelines.visible";

    private static final TimeListener.Change timeListener = DrawController::timeChanged;
    private static final TimeListener.Range rangeListener = DrawController::movieRangeChanged;
    @Nullable
    private static Listener listener;
    @Nullable
    private static BandReaderHapi.CatalogData catalog;
    private static boolean installed;

    public static boolean isInstalled() {
        return installed;
    }

    // Adds the built-in rows and installs Timelines if it was shown when the program last ran.
    public static void init() {
        TimelineLayers.add(new RadioData(null));
        TimelineLayers.add(EventTimelineLayer.INSTANCE);
        if (Boolean.parseBoolean(Settings.getProperty(VISIBLE)))
            install();
    }

    public static void install() {
        Player.addTimeListener(timeListener);
        Player.addTimeRangeListener(rangeListener);
        installed = true;
        Settings.setProperty(VISIBLE, "true");
        requestCatalog();
        TimelineLayers.fetchData(DrawController.selectedAxis);
        DrawController.drawRequest();
    }

    public static void uninstall() {
        installed = false;
        Settings.setProperty(VISIBLE, "false");
        Player.removeTimeRangeListener(rangeListener);
        Player.removeTimeListener(timeListener);
        DrawController.stopLockedSync();
    }

    // Replays the last catalog to a late listener.
    public static void setListener(Listener _listener) {
        listener = _listener;
        if (catalog != null)
            listener.catalogLoaded(catalog);
    }

    public static void requestCatalog() {
        BandReaderHapi.requestCatalog(Timelines::catalogLoaded);
    }

    private static void catalogLoaded(BandReaderHapi.CatalogData catalogData) {
        catalog = catalogData;
        TimelineLayers.fetchBands();
        if (listener != null)
            listener.catalogLoaded(catalogData);
    }

    private Timelines() {}

}
