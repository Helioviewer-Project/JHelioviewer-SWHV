package org.helioviewer.jhv.event;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.event.EventCacheTest;
import org.helioviewer.jhv.event.EventDatabase;
import org.helioviewer.jhv.event.EventGeometry;
import org.helioviewer.jhv.event.EventParameter;
import org.helioviewer.jhv.event.SWEK;
import org.helioviewer.jhv.event.SWEKCatalog;
import org.helioviewer.jhv.event.SWEKGroup;
import org.helioviewer.jhv.event.SWEKHandler;
import org.helioviewer.jhv.event.SWEKSupplier;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.event.sources.HEKHandler;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONObject;

public final class SWEKIntegrationTest {
    private static SWEKCatalog catalog;
    private static EventDatabase database;

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        checkCapturedCatalog(args);
        System.out.println("SWEKIntegrationTest passed");
    }

    private static final class Handler extends HEKHandler {
        RemotePage read(JSONObject page, SWEKSupplier supplier) throws Exception {
            return parseRemotePage(page, supplier, catalog.indexedParameters(supplier));
        }

        String query(SWEKSupplier supplier, long start, long end) throws Exception {
            return createURI(supplier, start, end, 0).getQuery();
        }
    }

    private static void checkCapturedCatalog(String[] args) throws Exception {
        catalog = SWEKConfig.load(Map.of("HEK", new HEKHandler()));
        List<SWEKGroup> groups = catalog.getGroups();
        database = new EventDatabase(catalog);
        Handler handler = new Handler();
        JSONObject fixture = new JSONObject(Files.readString(Path.of(args[0])));
        Map<SWEKSupplier, List<JSONObject>> records = new HashMap<>();
        for (Object value : fixture.getJSONArray("records")) {
            JSONObject record = (JSONObject) value;
            SWEKSupplier supplier = catalog.getSupplier(record.getString("catalog_key"));
            check(supplier != null, "fixture supplier must exist in configuration");
            records.computeIfAbsent(supplier, _ -> new ArrayList<>()).add(record);
        }
        int supplierCount = 0, eventCount = 0;
        for (SWEKGroup group : groups) {
            JSONArray results = new JSONArray();
            for (SWEKSupplier supplier : catalog.getSuppliers(group)) {
                check(records.containsKey(supplier), "missing fixture for " + supplier.id());
                records.get(supplier).forEach(record -> results.put(record.getJSONObject("event")));
            }
            for (SWEKSupplier supplier : catalog.getSuppliers(group)) {
                supplierCount++;
                List<JSONObject> expected = records.get(supplier);
                Map<String, JSONObject> expectedById = new HashMap<>();
                for (JSONObject record : expected)
                    check(expectedById.put(record.getJSONObject("event").getString("kb_archivid"), record) == null, "unique fixture archive ID");
                SWEKHandler.RemotePage page = handler.read(new JSONObject().put("overmax", false).put("result", results), supplier);
                check(page.events().size() == expected.size(), "supplier filtering: " + supplier.id());
                check(page.events().stream().map(SWEKHandler.RemoteEvent::uid).collect(Collectors.toSet()).equals(expectedById.keySet()),
                        "parser retains exact archive IDs: " + supplier.id());
                database.storeRemotePage(page, supplier);
                long start = page.events().stream().mapToLong(event -> event.start()).min().orElseThrow();
                long end = page.events().stream().mapToLong(event -> event.end()).max().orElseThrow();
                String query = handler.query(supplier, start, end);
                check(query.contains("event_type=" + expected.getFirst().getJSONObject("event").getString("event_type")), "event type query code");
                check(!query.contains("param") && query.endsWith("page=1"), "local supplier filtering and one-based pagination for every supplier");
                List<SolarEvent> loaded = database.loadEvents(start, end, supplier, List.of()).events();
                check(loaded.size() == expected.size(), "database must retain every selected event: " + supplier.id());
                Set<Integer> ids = new HashSet<>();
                Set<String> archiveIds = new HashSet<>();
                for (SolarEvent event : loaded) {
                    check(ids.add(event.getUniqueID()), "unique database identity");
                    SolarEvent details = database.getEventDetails(event.getUniqueID()).event();
                    String archiveId = Arrays.stream(details.getAllEventParameters()).filter(parameter -> parameter.getParameterName().equals("kb_archivid"))
                            .map(EventParameter::toString).findFirst().orElseThrow();
                    check(archiveIds.add(archiveId), "unique loaded archive ID: " + archiveId);
                    JSONObject record = expectedById.get(archiveId);
                    check(record != null, "unexpected loaded archive ID: " + archiveId);
                    check(event.start == TimeUtils.parse(record.getJSONObject("event").getString("event_starttime"))
                            && event.end == TimeUtils.parse(record.getJSONObject("event").getString("event_endtime")), "archive ID retains its event times");
                    Set<String> visibleNames = Arrays.stream(details.getVisibleEventParameters()).map(EventParameter::getParameterName).collect(Collectors.toSet());
                    long removed = Arrays.stream(details.getAllEventParameters()).map(EventParameter::getParameterName)
                            .filter(name -> Set.of("cme_radiallinvel", "event_coord1", "cme_angularwidth").contains(name) && !visibleNames.contains(name)).count();
                    verify(event, record.getJSONObject("expected"), false, (int) removed);
                    verify(details, record.getJSONObject("expected"), true, 0);
                    check(event.getAllEventParameters().length == event.getVisibleEventParameters().length, "normal metadata contains only visible fields");
                    if (supplier.isArc()) {
                        double speed = record.getJSONObject("event").getDouble("cme_radiallinvel");
                        check(event.getCMEParameters().speedKmPerSecond() == speed, "CACTus speed reaches the renderer");
                        org.helioviewer.jhv.layers.SWEKLayerTest.checkPropagation(event);
                        check(event.getCMEParameters().principalAngleDegree() == record.getJSONObject("event").getDouble("event_coord1"), "CME principal angle");
                        check(event.getCMEParameters().angularWidthDegree() == record.getJSONObject("event").getDouble("cme_angularwidth"), "CME angular width");
                    }
                    eventCount++;
                }
                check(archiveIds.equals(expectedById.keySet()), "database retains exact archive IDs: " + supplier.id());
                EventCacheTest.checkLoadedEvents(new SWEKSession(catalog), loaded);
                for (SWEK.Parameter parameter : supplier.getParameterList()) {
                    if (parameter.filter() == null) continue;
                    double threshold = parameter.filter().startValue();
                    long expectedCount = page.events().stream().filter(event -> event.indexedValues().get(parameter.name()) != null
                            && event.indexedValues().get(parameter.name()).doubleValue() >= threshold).count();
                    check(database.loadEvents(start, end, supplier, List.of(new SWEK.Param(parameter.name(), threshold, SWEK.Operand.BIGGER_OR_EQUAL))).events().size()
                            == expectedCount, "configured numeric filter: " + parameter.name());
                }
                database.addStoredInterval(start, end, supplier);
                check(database.isStored(start, end, supplier), "reuse completed interval");
            }
        }
        check(groups.size() == 11 && supplierCount == 14, "all configured HEK event types and suppliers are covered");
        System.out.println("Captured HEK catalog passed: " + groups.size() + " event types, " + supplierCount + " suppliers, " + eventCount + " records");
    }

    private static void verify(SolarEvent event, JSONObject expected, boolean full, int removed) {
        check(event.getAllEventParameters().length == expected.getInt(full ? "full_parameters" : "normal_parameters") - removed, "parameter retention");
        EventGeometry position = event.getPositionInformation();
        check((position != null) == expected.getBoolean("has_position"), "position presence");
        if (position == null) return;
        check((position.centralPoint() == null) == expected.isNull("point"), "central point presence");
        if (position.centralPoint() != null) {
            JSONArray point = expected.getJSONArray("point");
            check(Math.abs(position.centralPoint().x - point.getDouble(0)) < 1e-9 && Math.abs(position.centralPoint().y - point.getDouble(1)) < 1e-9
                    && Math.abs(position.centralPoint().z - point.getDouble(2)) < 1e-9, "central point matches baseline");
        }
        JSONArray boundary = expected.getJSONArray("boundary");
        check(position.getBoundBox().length == boundary.length(), "boundary vertex count");
        for (int i = 0; i < boundary.length(); i++)
            check(Math.abs(position.getBoundBox()[i] - boundary.getDouble(i)) < 1e-6, "boundary matches baseline");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
