package org.helioviewer.jhv.layers.fov;

import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.SpaceObject;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;

import org.json.JSONObject;

public final class FOVCatalog {

    private final List<FOVPlatform> platforms;

    public FOVCatalog(@Nullable JSONObject jo, Runnable onChange) {
        JSONObject saved = jo == null ? new JSONObject() : jo;
        platforms = List.of(
                new FOVPlatform("SOLO", "SOLO", "SOLO_SRF", SpaceObject.SOLO.getColor(), List.of(
                        new FOVInstrument("EUI/FSI", FOVInstrument.FOVType.RECTANGULAR, 0, 228 / 60., 228 / 60.),
                        new FOVInstrument("EUI/HRI", FOVInstrument.FOVType.RECTANGULAR, 0, 16.6 / 60., 16.6 / 60.),
                        new FOVInstrument("PHI/FDT", FOVInstrument.FOVType.RECTANGULAR, 0, 2, 2),
                        new FOVInstrument("PHI/HRT", FOVInstrument.FOVType.RECTANGULAR, 0, 0.28, 0.28),
                        new FOVInstrument("STIX", FOVInstrument.FOVType.RECTANGULAR, 0, 2, 2),
                        new FOVInstrument("SPICE", FOVInstrument.FOVType.RECTANGULAR, 0, 16 / 60., 11 / 60.),
                        new FOVInstrument("Metis", FOVInstrument.FOVType.CIRCULAR, 3.2, 6.8, 6.8)), saved, onChange),
                new FOVPlatform("STEREO-A", "STEREO AHEAD", null, SpaceObject.STA.getColor(), List.of(
                        new FOVInstrument("COR1", FOVInstrument.FOVType.RECTANGULAR, 0, 15.008600 * 512 / 3600., 15.008600 * 512 / 3600.),
                        new FOVInstrument("COR2", FOVInstrument.FOVType.CIRCULAR, 0, 14.700000 * 2048 / 3600., 14.700000 * 2048 / 3600.),
                        new FOVInstrument("EUVI", FOVInstrument.FOVType.RECTANGULAR, 0, 1.5877740 * 2048 / 3600., 1.5877740 * 2048 / 3600.)), saved, onChange),
                new FOVPlatform("Earth orbit", "EARTH", null, Colors.Blue.bytes(), List.of( // Earth approximate
                        new FOVInstrument("AIA & HMI", FOVInstrument.FOVType.RECTANGULAR, 0, (0.6 * 4096) / 3600., (0.6 * 4096) / 3600.),
                        new FOVInstrument("SWAP", FOVInstrument.FOVType.RECTANGULAR, 0, (3.1646941 * 1024) / 3600., (3.1646941 * 1024) / 3600.),
                        new FOVInstrument("SUVI", FOVInstrument.FOVType.RECTANGULAR, 0, (2.5 * 1280) / 3600., (2.5 * 1280) / 3600.),
                        new FOVInstrument("ASPIICS", FOVInstrument.FOVType.RECTANGULAR, .5850334, 1.6, 1.6)), saved, onChange));
    }

    public List<FOVPlatform> platforms() {
        return platforms;
    }

    public void init() {
        platforms.forEach(FOVPlatform::init);
    }

    public void dispose() {
        platforms.forEach(FOVPlatform::dispose);
    }

    public void render(MapView mv, Viewport vp) {
        platforms.forEach(platform -> platform.render(mv, vp));
    }

    public void serialize(JSONObject jo) {
        platforms.forEach(platform -> platform.serialize(jo));
    }

}
