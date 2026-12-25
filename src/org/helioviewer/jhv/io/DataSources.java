package org.helioviewer.jhv.io;

import java.io.BufferedReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import com.google.common.collect.ImmutableMap;

public class DataSources {

    public interface Listener {
        void setupSources(DataSourcesParser parser);
    }

    public record Server(String label, String catalogURL, String jp2URL, String jpxURL, @Nullable String availabilityURL) {}

    private static final String DEFAULT_SERVER = "IAS";
    private static final String enabledDatasetsV2 = "[MLSO,TRACE,Hinode,Yohkoh,STEREO_A,STEREO_B,PROBA2,SOLO,GOES-R,IRIS,GONG,ROB,Kanzelhoehe,RHESSI,GOES,PUNCH,Proba-3]";

    private static ImmutableMap<String, Server> imageServers = ImmutableMap.of();
    private static ImmutableMap<String, String> hapiServers = ImmutableMap.of();

    private static Server createImageServer(String api, String label, @Nullable String availability) {
        return new Server(label,
                api + "getDataSources/?verbose=true&enable=" + enabledDatasetsV2,
                api + "getJP2Image/?",
                api + "getJPX/?",
                availability);
    }

    private static JSONObject readUserSources() {
        Path userSources = Path.of(Directories.SETTINGS.getPath(), "sources.json");
        if (Files.exists(userSources)) {
            try (BufferedReader reader = Files.newBufferedReader(userSources)) {
                return JSONUtils.get(reader);
            } catch (Exception e) {
                Log.warn(e);
            }
        }
        return new JSONObject();
    }

    private static ImmutableMap<String, Server> loadImageServers(JSONObject json) {
        ImmutableMap.Builder<String, Server> builder = new ImmutableMap.Builder<>();
        JSONArray entries = json.optJSONArray("org.helioviewer.jhv.source.image");
        if (entries != null) {
            for (int i = 0; i < entries.length(); i++) {
                try {
                    JSONObject entry = entries.getJSONObject(i);
                    builder.put(entry.getString("name"), createImageServer(entry.getString("api"), entry.getString("label"), entry.optString("availability", null)));
                } catch (Exception e) {
                    Log.warn(e);
                }
            }
        }
        builder.put("ROB", createImageServer("https://api.swhv.oma.be/hv_docpage/v2/", "Royal Observatory of Belgium", "https://swhv.oma.be/availability/?"))
                .put("IAS", createImageServer("https://helioviewer-api.ias.u-psud.fr/v2/", "Institut d'Astrophysique Spatiale", null))
                .put("GSFC", createImageServer("https://api.helioviewer.org/v2/", "Goddard Space Flight Center", null));
        return builder.buildKeepingLast();
    }

    private static ImmutableMap<String, String> loadHapiServers(JSONObject json) {
        ImmutableMap.Builder<String, String> builder = new ImmutableMap.Builder<>();
        JSONArray entries = json.optJSONArray("org.helioviewer.jhv.source.hapi");
        if (entries != null) {
            for (int i = 0; i < entries.length(); i++) {
                try {
                    JSONObject entry = entries.getJSONObject(i);
                    String name = entry.getString("name");
                    String api = entry.getString("api");
                    if (name.isBlank() || api.isBlank())
                        throw new IllegalArgumentException("HAPI server name and api must not be blank");
                    builder.put(name, api.endsWith("/") ? api : api + '/');
                } catch (Exception e) {
                    Log.warn(e);
                }
            }
        }
        builder.put("ROB", "https://hapi.swhv.oma.be/SWHV_Timelines/hapi/");
        return builder.buildKeepingLast();
    }

    public static void initSources() {
        JSONObject json = readUserSources();
        imageServers = loadImageServers(json);
        hapiServers = loadHapiServers(json);
    }

    public static String defaultServer() {
        String server = Settings.getProperty("dataSources.defaultServer");
        return getServer(server) != null ? server : DEFAULT_SERVER;
    }

    public static Map<String, String> getHapiServers() {
        return hapiServers;
    }

    public static Set<String> getServers() {
        return imageServers.keySet();
    }

    @Nullable
    public static Server getServer(@Nullable String name) {
        return imageServers.get(name);
    }

    @Nullable
    public static String availabilityURL(@Nullable DataSourcesParser.SourceItem item) {
        if (item == null)
            return null;
        Server server = getServer(item.server);
        String availability = server == null ? null : server.availabilityURL();
        return availability == null ? null : availability + "ID=" + item.sourceId;
    }

    public static String extentText(List<DataSourcesParser.SourceItem> items) {
        if (items.size() == 1) {
            DataSourcesParser.SourceItem item = items.getFirst();
            return "Extent: " + TimeUtils.formatShort(item.start) + " - " + TimeUtils.formatShort(item.end);
        }
        return items.isEmpty() ? "" : items.size() + " datasets selected";
    }

    private static Listener listener;

    public static void setListener(Listener _listener) {
        listener = _listener;
    }

    private static int toLoad; // servers still to answer, also those of an earlier load
    @Nullable
    private static Runnable afterLoad;

    public static void loadSources() {
        toLoad += imageServers.size();
        imageServers.forEach(LoadSources::submit);
    }

    // Runs once every server has answered or failed.
    public static void whenLoaded(@Nonnull Runnable _afterLoad) {
        if (toLoad == 0)
            _afterLoad.run();
        else
            afterLoad = _afterLoad;
    }

    static void setupSources(@Nullable DataSourcesParser parser) {
        if (parser != null) { // didn't fail
            Map<Integer, Source> sources = new HashMap<>();
            for (DataSourcesParser.Group group : parser.getGroups()) {
                for (DataSourcesParser.SourceItem item : group.sources())
                    sources.put(item.sourceId, new Source(group.item().name, item.name));
            }
            datasets.put(parser.getServer(), sources);
            if (listener != null)
                listener.setupSources(parser);
        }

        toLoad--;
        if (toLoad == 0 && afterLoad != null) {
            Runnable callback = afterLoad;
            afterLoad = null;
            callback.run();
        }
    }

    private record Source(String observatory, String dataset) {}

    // By server and source ID; a server keeps its datasets until it answers again.
    private static final Map<String, Map<Integer, Source>> datasets = new ConcurrentHashMap<>();

    // The dataset with the shortest name that contains the request: "EUI HRI 174" is not "EUI HRI 174 Short".
    static int selectDataset(@Nonnull String server, @Nonnull String observatory, @Nonnull String dataset) {
        int selected = -1;
        int length = Integer.MAX_VALUE;
        for (Map.Entry<Integer, Source> entry : datasets.getOrDefault(server, Map.of()).entrySet()) {
            Source source = entry.getValue();
            if (source.observatory().contains(observatory) && source.dataset().contains(dataset) && source.dataset().length() < length) {
                selected = entry.getKey();
                length = source.dataset().length();
            }
        }
        return selected;
    }
}
