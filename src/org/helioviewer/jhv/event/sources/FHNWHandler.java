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
import org.helioviewer.jhv.io.UriTemplate;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class FHNWHandler extends SWEKHandler {

    private static final UriTemplate queryTemplate = new UriTemplate("https://tap.cs.technik.fhnw.ch/__system__/tap/run/tap/sync",
            UriTemplate.vars().set("REQUEST", "doQuery").set("LANG", "ADQL").set("FORMAT", "json"));

    @Override
    protected RemotePage fetchPage(SWEKSupplier supplier, long start, long end, int page, Map<String, SWEK.NumericType> indexedParameters) throws Exception {
        return parseRemotePage(JSONUtils.getUncached(createURI(supplier, start, end, page)), supplier, indexedParameters);
    }

    private RemotePage parseRemotePage(JSONObject eventJSON, SWEKSupplier supplier, Map<String, SWEK.NumericType> indexedParameters) throws Exception {
        JSONArray params = eventJSON.getJSONArray("columns");
        int plen = params.length();
        JSONArray events = eventJSON.getJSONArray("data");
        int len = events.length();

        List<SWEKHandler.RemoteEvent> event2dbList = new ArrayList<>(len);
        for (int j = 0; j < len; j++) {
            JSONArray event = events.getJSONArray(j);
            int elen = event.length();
            if (elen == plen) {
                JSONObject result = new JSONObject();
                for (int i = 0; i < elen; i++) {
                    if (!event.isNull(i))
                        result.put(params.getJSONObject(i).getString("name"), event.get(i));
                }

                long start = TimeUtils.parse(result.getString("start_time"));
                long end = TimeUtils.parse(result.getString("end_time"));
                if (start > end) {
                    Log.warn("Event end before start: " + result);
                    continue;
                }

                long archiv = start;
                String uid = result.getString("granule_uid");
                event2dbList.add(new SWEKHandler.RemoteEvent(JSONUtils.compressJSON(result), start, end, archiv, uid, Map.of()));
            } else
                Log.warn("Inconsistent event parameter list length");
        }

        return new RemotePage(eventJSON.optBoolean("overmax", false), event2dbList, List.of());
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
            if (!(key.equals("start_time") || key.equals("end_time"))) { // don't repeat
                String value = result.optString(key).trim();
                if (!value.isEmpty()) {
                    metadata.add(key, value);
                }
            }
        }
    }

    private URI createURI(SWEKSupplier supplier, long start, long end, int page) throws Exception {
        String adql = "SELECT TOP 10 * FROM rhessi_flares.epn_core WHERE" +
                " start_time >= '" + "2002-01-01T00:00:00" + //TimeUtils.format(start) +
                "' AND end_time <= '" + TimeUtils.format(end) + "' ORDER BY start_time";
        return new URI(queryTemplate.expand(UriTemplate.vars().set("QUERY", adql)));
    }

}
