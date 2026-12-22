package org.helioviewer.jhv.event.sources;

import java.net.URI;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.event.EventMetadata;
import org.helioviewer.jhv.event.SWEK;
import org.helioviewer.jhv.event.SWEKHandler;
import org.helioviewer.jhv.event.SWEKSupplier;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.io.JSONUtils;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class ComesepHandler extends SWEKHandler {

    private static final String BASE_URL = "http://swhv.oma.be/comesep/comeseprequestapi/getComesep.php?";

    @Override
    protected RemotePage fetchPage(SWEKSupplier supplier, long start, long end, int page, Map<String, SWEK.NumericType> indexedParameters) throws Exception {
        return parseRemotePage(JSONUtils.getUncached(createURI(supplier, start, end, page)), supplier, indexedParameters);
    }

    private RemotePage parseRemotePage(JSONObject eventJSON, SWEKSupplier supplier, Map<String, SWEK.NumericType> indexedParameters) throws Exception {
        JSONArray results = eventJSON.getJSONArray("results");
        int len = results.length();
        List<SWEKHandler.RemoteEvent> event2dbList = new ArrayList<>(len);
        for (int i = 0; i < len; i++) {
            JSONObject result = results.getJSONObject(i);

            long start = result.getLong("atearliest") * 1000;
            long end = result.getLong("atlatest") * 1000;
            if (end < start) {
                Log.warn("Event end before start: " + result);
                continue;
            }

            if (result.has("liftoffduration_value")) {
                long cactusLiftOff = result.getLong("liftoffduration_value");
                end += cactusLiftOff * 60000;
            }

            long archiv = start;
            String uid = result.getString("alertid");
            event2dbList.add(new SWEKHandler.RemoteEvent(JSONUtils.compressJSON(result), start, end, archiv, uid, Map.of()));
        }
        return new RemotePage(eventJSON.optBoolean("overmax", false), event2dbList, parseAssociations(eventJSON));
    }

    private static List<SolarEvent.LinkRef> parseAssociations(JSONObject eventJSON) {
        JSONArray associations = eventJSON.getJSONArray("associations");
        int len = associations.length();
        List<SolarEvent.LinkRef> links = new ArrayList<>(len);
        for (int i = 0; i < len; i++) {
            JSONObject asobj = associations.getJSONObject(i);
            links.add(new SolarEvent.LinkRef(asobj.getString("parent"), asobj.getString("child")));
        }
        return links;
    }

    private URI createURI(SWEKSupplier supplier, long start, long end, int page) throws Exception {
        return new URI(BASE_URL + "model=" + supplier.supplierName() + "&startdate=" + TimeUtils.format(start) + "&enddate=" + TimeUtils.format(end));
    }

    @Override
    public SolarEvent parseEventJSON(JSONObject json, SWEKSupplier supplier, int id, long start, long end, boolean full) throws JSONException {
        EventMetadata.Builder metadata = new EventMetadata.Builder(supplier, true);
        parseResult(json, metadata);
        return new SolarEvent(supplier, id, start, end, null, SolarEvent.CMEParameters.DEFAULT, metadata.build());
    }

    private static void parseResult(JSONObject result, EventMetadata.Builder metadata) throws JSONException {
        Iterator<String> keys = result.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (result.isNull(key))
                continue;

            String lowKey = key.toLowerCase();
            if (!(lowKey.equals("atearliest") || lowKey.equals("atlatest") ||
                    lowKey.equals("begin_time_value") || lowKey.equals("end_time_value") ||
                    lowKey.startsWith("liftoff"))) {
                String value = result.optString(key).trim();
                if (!value.isEmpty()) {
                    if (lowKey.equals("atstrongest")) {
                        try {
                            value = TimeUtils.format(Long.parseLong(value) * 1000L);
                        } catch (Exception ignore) {}
                    }
                    metadata.add(lowKey, value);
                }
            }
        }
    }
}
