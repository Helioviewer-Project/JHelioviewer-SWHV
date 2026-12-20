package org.helioviewer.jhv.layers;

import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.layers.fov.FOVCatalog;

import org.json.JSONObject;

public final class FOVLayer extends AbstractLayer {

    private final FOVCatalog catalog;

    @Override
    public void serialize(JSONObject jo) {
        catalog.serialize(jo);
    }

    public FOVLayer(JSONObject jo) {
        catalog = new FOVCatalog(jo, () -> Layers.fireOptionsChanged(this));
    }

    @Override
    public void render(MapView mv, Viewport vp) {
        if (!enabled)
            return;
        catalog.render(mv, vp);
    }

    @Override
    public void init() {
        catalog.init();
    }

    @Override
    public void dispose() {
        catalog.dispose();
    }

    @Override
    public String getName() {
        return "FOV";
    }

    public FOVCatalog getCatalog() {
        return catalog;
    }

}
