package org.helioviewer.jhv.event.sources;

import java.io.IOException;
import java.net.URI;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.astronomy.GOESLevel;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.event.SWEK;
import org.helioviewer.jhv.event.SWEKHandler;
import org.helioviewer.jhv.event.SWEKSupplier;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.io.JSONUtils;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public class HEKHandler extends SWEKHandler {

    private static final String BASE_URL = "https://www.lmsal.com/hek/her?";

    @Override
    protected RemotePage fetchPage(SWEKSupplier supplier, long start, long end, int page, Map<String, SWEK.NumericType> indexedParameters) throws Exception {
        return parseRemotePage(JSONUtils.getUncached(createURI(supplier, start, end, page)), supplier, indexedParameters);
    }

    protected RemotePage parseRemotePage(JSONObject eventJSON, SWEKSupplier supplier, Map<String, SWEK.NumericType> indexedParameters) throws Exception {
        // Missing pagination metadata must not turn a partial response into cached coverage.
        boolean overmax = eventJSON.getBoolean("overmax");
        JSONArray results = eventJSON.getJSONArray("result");
        int len = results.length();
        List<SWEKHandler.RemoteEvent> event2dbList = new ArrayList<>(len);
        Set<String> acceptedUids = new HashSet<>();
        for (int i = 0; i < len; i++) {
            try {
                JSONObject result = results.getJSONObject(i);
                if (!isSupplierEvent(result, supplier))
                    continue;

                SWEKHandler.RemoteEvent event = parseRemoteEvent(result, supplier, indexedParameters);
                event2dbList.add(event);
                acceptedUids.add(event.uid());
            } catch (JSONException | DateTimeException e) {
                throw new IOException("Malformed HEK event at result index " + i, e);
            }
        }
        return new RemotePage(overmax, event2dbList, parseAssociations(eventJSON, acceptedUids));
    }

    private static SWEKHandler.RemoteEvent parseRemoteEvent(JSONObject result, SWEKSupplier supplier, Map<String, SWEK.NumericType> indexedParameters) throws IOException {
        addGoesValue(result);

        long start = TimeUtils.parse(result.getString("event_starttime"));
        long end = TimeUtils.parse(result.getString("event_endtime"));
        if (end < start) {
            throw new IOException("HEK event end before start: " + result.optString("kb_archivid"));
        }

        String archiveDate = result.optString("kb_archivdate");
        long archiv = archiveDate.isBlank() ? start : TimeUtils.parse(archiveDate);
        String uid = result.getString("kb_archivid");
        if (uid.isBlank())
            throw new IOException("HEK event has an empty archive ID");

        HashMap<String, Number> indexedValues = new HashMap<>();
        for (Map.Entry<String, SWEK.NumericType> field : indexedParameters.entrySet()) {
            String fieldName = field.getKey();
            String lfieldName = fieldName.toLowerCase();
            if (result.isNull(lfieldName))
                continue;

            try {
                switch (field.getValue()) {
                    case INTEGER -> indexedValues.put(fieldName, result.getInt(lfieldName));
                    case DECIMAL -> {
                        double value = result.getDouble(lfieldName);
                        if (!Double.isFinite(value))
                            throw new JSONException("Nonfinite numeric value: " + result.get(lfieldName));
                        indexedValues.put(fieldName, value);
                    }
                }
            } catch (JSONException e) {
                Log.warn("Ignoring malformed HEK field " + fieldName + " in " + uid, e);
            }
        }
        return new SWEKHandler.RemoteEvent(JSONUtils.compressJSON(result), start, end, archiv, uid, indexedValues);
    }

    private static List<SolarEvent.LinkRef> parseAssociations(JSONObject eventJSON, Set<String> acceptedUids) {
        JSONArray associations = eventJSON.optJSONArray("association");
        if (associations == null)
            return List.of();

        int len = associations.length();
        List<SolarEvent.LinkRef> links = new ArrayList<>(len);
        for (int i = 0; i < len; i++) {
            try {
                JSONObject asobj = associations.getJSONObject(i);
                String first = asobj.getString("first_ivorn");
                String second = asobj.getString("second_ivorn");
                if (acceptedUids.contains(first) || acceptedUids.contains(second))
                    links.add(new SolarEvent.LinkRef(first, second));
            } catch (JSONException e) {
                Log.warn("Skipping malformed HEK association at index " + i, e);
            }
        }
        return links;
    }

    private static boolean isSupplierEvent(JSONObject result, SWEKSupplier supplier) {
        return supplier.supplierName().equals(result.getString("frm_name"));
    }

    private static void addGoesValue(JSONObject result) {
        String goesClass = result.optString("fl_goescls").trim();
        if (goesClass.isEmpty())
            return;
        try {
            result.put("jhv_goesflux", GOESLevel.getFloatValue(goesClass));
        } catch (IllegalArgumentException ignore) {}
    }

    protected URI createURI(SWEKSupplier supplier, long start, long end, int page) throws Exception {
        // HEK's supplier predicate is known to omit CACTus records. Query by event type and filter all suppliers locally.
        // The time bounds select overlapping events, including events that began before the requested start time.
        // Convert the downloader's zero-based page index to HEK's one-based page number.
        return new URI(BASE_URL + "cmd=search&type=column&event_type=" + getEventAbbreviation(supplier.group().getName())
                + "&event_coordsys=helioprojective&x1=-3600&x2=3600&y1=-3600&y2=3600&cosec=2"
                + "&event_starttime=" + TimeUtils.format(start) + "&event_endtime=" + TimeUtils.format(end) + "&page=" + (page + 1));
    }

    private static String getEventAbbreviation(String eventType) {
        return switch (eventType) {
            case "Active Region" -> "AR";
            case "Coronal Dimming" -> "CD";
            case "Coronal Hole" -> "CH";
            case "Coronal Mass Ejection" -> "CE";
            case "Coronal Wave" -> "CW";
            case "Emerging Flux" -> "EF";
            case "Eruption" -> "ER";
            case "Filament" -> "FI";
            case "Filament Eruption" -> "FE";
            case "Flare" -> "FL";
            case "Sunspot" -> "SS";
            default -> "UK";
        };
    }

    @Override
    public SolarEvent parseEventJSON(JSONObject json, SWEKSupplier supplier, int id, long start, long end, boolean full) throws JSONException {
        Position earth = Sun.getEarth(new JHVTime(start));
        return new SolarEvent(supplier, id, start, end, HEKGeometry.position(json, earth),
                readCMEParameters(json, supplier, earth), HEKParser.parseResult(json, supplier, full));
    }

    private static SolarEvent.CMEParameters readCMEParameters(JSONObject json, SWEKSupplier supplier, Position earth) {
        SolarEvent.CMEParameters defaults = SolarEvent.CMEParameters.DEFAULT;
        if (!supplier.isArc())
            return defaults;
        return new SolarEvent.CMEParameters(readDouble(json, "cme_radiallinvel", defaults.speedKmPerSecond()),
                readDouble(json, "event_coord1", defaults.principalAngleDegree()), readDouble(json, "cme_angularwidth", defaults.angularWidthDegree()),
                earth.toQuat());
    }

    private static double readDouble(JSONObject result, String parameter, double fallback) {
        try {
            return Double.parseDouble(result.optString(parameter).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

}
