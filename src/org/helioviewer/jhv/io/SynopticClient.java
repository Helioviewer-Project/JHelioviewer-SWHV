package org.helioviewer.jhv.io;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import javax.annotation.Nonnull;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONObject;

// Searches and loads the IDOC synoptic maps.
public final class SynopticClient {

    private static final String server = "https://idoc-ssa-prod.ias.u-psud.fr";
    private static final String hmiQuery = "/api/s005a/map/hmi";
    private static final String aiaQuery = "/api/s050a/map/";

    public record Channel(String label, String query, String name) {
        @Override
        public String toString() {
            return label;
        }
    }

    public static final Channel[] CHANNELS = {
            new Channel("HMI magnetogram", hmiQuery, "hmi.m_720s"),
            new Channel("HMI continuum", hmiQuery, "hmi.ic_720s"),
            aia("94"), aia("131"), aia("171"), aia("193"), aia("211"), aia("304"), aia("335"), aia("1600"), aia("1700")};

    public static final String[] MAP_TYPES = {"forecast", "nowcast", "temporary", "archived"};

    private static Channel aia(String wavelength) {
        return new Channel("AIA " + wavelength, aiaQuery, wavelength);
    }

    public record SynopticMap(URI uri) {
        @Override
        public String toString() {
            String path = uri.getPath();
            return path.substring(path.lastIndexOf('/') + 1);
        }
    }

    public static void submitSearch(@Nonnull Consumer<List<SynopticMap>> onResult, @Nonnull Consumer<Throwable> onFailure,
                                    @Nonnull Channel channel, @Nonnull String mapType, long start, long end) {
        JSONObject jo = new JSONObject();
        jo.put("start_date", TimeUtils.formatDate(start));
        jo.put("end_date", TimeUtils.formatDate(end));
        jo.put("channels", new JSONArray().put(channel.name));
        jo.put("map_type", new JSONArray().put(mapType));
        jo.put("latest", true);
        Task.submitBackground(server, new SearchSynoptic(channel.query, jo), onResult, (logContext, t) -> {
            Log.error(logContext, t);
            onFailure.accept(t);
        });
    }

    public static void submitLoad(@Nonnull List<SynopticMap> items) {
        Load.image(items.stream().map(SynopticMap::uri).toList());
    }

    private record SearchSynoptic(String queryPath, JSONObject jo) implements Callable<List<SynopticMap>> {
        @Override
        public List<SynopticMap> call() throws Exception {
            URI base = new URI(server);
            JSONArray result = JSONUtils.post(base.resolve(queryPath), jo);
            List<SynopticMap> maps = new ArrayList<>(result.length());
            for (int i = 0; i < result.length(); i++) {
                JSONObject item = result.optJSONObject(i);
                JSONObject resources = item == null ? null : item.optJSONObject("_resources");
                String fitsFile = resources == null ? null : resources.optString("fits_file", null);
                if (fitsFile != null)
                    maps.add(new SynopticMap(base.resolve(fitsFile)));
            }
            return maps;
        }
    }

    private SynopticClient() {}

}
