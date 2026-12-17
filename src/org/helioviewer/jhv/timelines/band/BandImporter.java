package org.helioviewer.jhv.timelines.band;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.draw.DrawController;

import org.json.JSONArray;
import org.json.JSONObject;

public final class BandImporter {

    public static void loadBand(JSONObject jo) {
        boolean fullResolution = jo.optBoolean("fullResolution", false);
        Task.submitBackground("band", () -> readBand(jo), data -> acceptData(List.of(data), fullResolution), Log::error);
    }

    public static void loadHapi(URI uri) {
        Task.submitBackground(uri.toString(), () -> BandReaderHapi.readUri(uri), data -> acceptData(data, false), Log::error);
    }

    public static void loadCdf(URI uri) throws Exception {
        List<BandData> bands = BandReaderCdf.read(uri);
        if (bands.isEmpty())
            return;
        long[] dates = bands.getFirst().dates();
        if (dates.length == 0)
            return;

        UiThread.post(() -> {
            acceptData(bands, false);
            DrawController.setSelectedInterval(dates[0], dates[dates.length - 1]);
        });
    }

    private static void acceptData(List<BandData> data, boolean fullResolution) {
        if (data.isEmpty())
            return;

        List<Band> bands = TimelineLayers.addBands(data.stream().map(BandData::bandType).toList(), fullResolution);
        List<Band> changedBands = new ArrayList<>();
        for (int i = 0; i < data.size(); i++) {
            BandData bandData = data.get(i);
            Band band = bands.get(i);
            if (band.addToCache(bandData.values(), bandData.dates()))
                changedBands.add(band);
        }
        TimelineLayers.updateRows(changedBands);
    }

    static BandData readBand(JSONObject jo) throws Exception {
        JSONObject type = jo.optJSONObject("bandType");
        if (type == null)
            throw new Exception("Missing bandType: " + jo);

        double multiplier = jo.optDouble("multiplier", 1);
        JSONArray data = jo.optJSONArray("data");
        int length = data == null ? 0 : data.length();
        long[] dates = new long[length];
        float[] values = new float[length];
        for (int i = 0; i < length; i++) {
            JSONArray entry = data.getJSONArray(i);
            dates[i] = Math.round(entry.getDouble(0) * 1000);
            values[i] = (float) (entry.getDouble(1) * multiplier);
        }
        return new BandData(new BandType(type), dates, values);
    }

    private BandImporter() {}
}
