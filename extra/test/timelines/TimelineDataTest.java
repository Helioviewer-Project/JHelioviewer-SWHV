package org.helioviewer.jhv.timelines.band;

import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongUnaryOperator;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.Interval;
import org.helioviewer.jhv.time.RequestCache;
import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.DrawController;
import org.helioviewer.jhv.timelines.GraphGeometry;
import org.helioviewer.jhv.timelines.Rect;
import org.helioviewer.jhv.timelines.ReferenceChart;
import org.helioviewer.jhv.timelines.TimeAxis;
import org.helioviewer.jhv.timelines.TimelineChart;
import org.helioviewer.jhv.timelines.TimelineLayer;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.TimelineZoom;
import org.helioviewer.jhv.timelines.Timelines;
import org.helioviewer.jhv.timelines.YAxis;
import org.helioviewer.jhv.timelines.radio.RadioData;

import org.json.JSONArray;
import org.json.JSONObject;

import com.sun.net.httpserver.HttpServer;

import uk.ac.starlink.hapi.Times;

public final class TimelineDataTest {

    private static final long START = 1_700_000_000_123L;
    private static final YAxis AXIS = new YAxis(0, 100, YAxis.generateScale("linear", ""));

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        // Timeline fetches run only while Timelines is shown.
        Field shown = Timelines.class.getDeclaredField("shown");
        shown.setAccessible(true);
        shown.setBoolean(null, true);
        check(DrawController.isFollowMovie(), "Timelines do not start with Movie interval");
        checkEmpty();
        checkPropagation();
        checkOrderingAndGaps();
        checkUnsortedAndEqualTimestamps();
        checkGraphSnapshot();
        checkMinuteCache();
        checkReplacing();
        checkMinuteGraphClearing();
        checkPointerValues();
        checkRemap();
        checkFullSampleCount();
        checkLayerCreation();
        checkSavedState();
        checkExportImport();
        checkMovieFollow();
        checkFutureIntervals();
        checkHapiTimes();
        checkHapiRequests();
        System.out.println("Timeline data tests passed");
    }

    private static void checkPropagation() {
        PropagationModel delay = new PropagationModel.Delay(0.5);
        check(delay.getObservationTime(START) == START + 43_200_000, "Half-day observation delay");
        check(delay.viewpointTimeMapper().applyAsLong(START) == START - 43_200_000, "Half-day graph shift");

        PropagationModel radial = new PropagationModel.Radial(400);
        LongUnaryOperator mapper = radial.viewpointTimeMapper();
        long january = Instant.parse("2024-01-03T00:00:00Z").toEpochMilli();
        long july = Instant.parse("2024-07-05T00:00:00Z").toEpochMilli();
        long travel = radial.getObservationTime(january) - january;
        check(travel > 4 * TimeUtils.DAY_IN_MILLIS && travel < 5 * TimeUtils.DAY_IN_MILLIS, "400 km/s radial travel time");
        check(radial.getObservationTime(july) - july > travel, "Radial delay ignored the Earth distance");
        for (long time : new long[]{january, july})
            check(mapper.applyAsLong(time) == radial.getViewpointTime(time), "Radial projection diverged from the selected viewpoint");
    }

    private static void checkHapiTimes() throws Exception {
        Method parse = BandReaderHapi.class.getDeclaredMethod("toMillis", String.class);
        parse.setAccessible(true);
        String[] forms = {
                "1970-01-01Z", "2071-01-01Z", "1970-01-01T00:00:00Z", "1970-01-01T00:00:00.000Z",
                "2026-244Z", "2026-244T12:34:56Z",
                "2026-09-01T12:34:56", " 2026-09-01T12:34:56Z ", "2026-09-01 12:34:56Z",
                "2026-09-01T12Z", "2026-09-01T12:34Z", "2026-09-01T12:34:56.1Z",
                "2026-09-01T12:34:56.12Z", "2026-09-01T12:34:56.1234Z", "2026-09-01T12:34:56.9999Z",
                "1969-12-31T23:59:59Z", "1969-12-31T23:59:59.999Z", "1500-03-01T00:00:00Z",
                "2000-02-29T23:59:59.999Z", "2100-02-29T00:00:00Z", "2026-02-30T00:00:00Z",
                "2026-13-01T00:00:00Z", "2026-09-01T24:00:00Z", "2016-12-31T23:59:60Z",
                "2026-09-01T12:60:00Z", "9999-12-31T23:59:59.999Z", "",
                "not a time", "2026-09-01T12:34:56+00:00", "2026-09-01T12:34:56.X23Z",
                "2026-09-01T+1:34:56Z", "2026-09-01T12:34:56.１２３Z"
        };
        for (String text : forms) {
            double seconds = Times.isoToUnixSeconds(text);
            try {
                long actual = (long) parse.invoke(null, text);
                check(Double.isFinite(seconds) && actual == (long) (seconds * 1000 + 0.5), "Changed timestamp handling: " + text);
            } catch (InvocationTargetException e) {
                check(!Double.isFinite(seconds) && e.getCause().getClass() == Exception.class, "Unexpected timestamp failure: " + text);
            }
        }
        // Exercise all millisecond fractions and dates across leap years and century boundaries.
        Random random = new Random(123);
        for (int i = 0; i < 10_000; i++) {
            long seconds = random.nextLong(253_402_300_800L);
            long expected = seconds * 1000 + i % 1000;
            String text = Instant.ofEpochMilli(expected).toString();
            check((long) parse.invoke(null, text) == expected, "Wrong UTC timestamp: " + text);
            text = Instant.ofEpochSecond(seconds).toString();
            check((long) parse.invoke(null, text) == seconds * 1000, "Wrong whole-second timestamp: " + text);
        }
    }

    private static void checkSavedState() throws Exception {
        EventQueue.invokeAndWait(() -> {
            try {
                BandType type = new BandType(new JSONObject().put("name", "saved"));
                Band original = TimelineLayers.addBands(List.of(type), true).getFirst();
                original.setPropagationDelay(1.5);
                original.addToCache(new float[]{12, 34}, new long[]{START, START + 100});
                Object cache = field(Band.class, original, "bandCache");
                JSONObject state = new JSONObject();
                original.serialize(state);
                check(state.getBoolean("fullResolution"), "Saved state omits full resolution");
                Band restored = Band.deserialize(new JSONObject(state.toString()));
                check(restored.isFullResolution(), "Restored state loses full resolution");
                restored.setDataColor(Color.RED.getRGB());
                TimelineLayers.restore(List.of(restored));
                check(TimelineLayers.get().getFirst() == original, "Matching resolution discards the existing band");
                check(field(Band.class, original, "bandCache") == cache && original.hasData(), "Matching resolution discards cached data");
                check(original.getDataColor() == Color.RED.getRGB(), "Reusing a band loses restored appearance");
                check(original.getPropagationDelay() == 1.5, "Reusing a band loses the Inspector delay");

                state.put("fullResolution", false);
                Band standard = Band.deserialize(state);
                TimelineLayers.restore(List.of(standard));
                check(TimelineLayers.get().getFirst() == standard && !standard.isFullResolution(), "Different resolution reuses the old band");
                check(!original.hasData() && !standard.hasData(), "Different resolution retains the old cache");
                JSONObject standardState = new JSONObject();
                standard.serialize(standardState);
                check(!standardState.getBoolean("fullResolution"), "Standard resolution is not saved");
                state.remove("fullResolution");
                Band oldState = Band.deserialize(state);
                check(!oldState.isFullResolution(), "State without a resolution setting changes the default");
                TimelineLayers.restore(List.of(oldState));
                check(TimelineLayers.get().getFirst() == standard, "Default state does not reuse standard-resolution data");

                state.put("fullResolution", true);
                Band full = Band.deserialize(state);
                TimelineLayers.restore(List.of(full));
                check(TimelineLayers.get().getFirst() == full && TimelineLayers.get().size() == 2, "Restoring full resolution duplicates the layer");
                check(TimelineLayers.get().getLast() instanceof RadioData && !TimelineLayers.get().getLast().isEnabled(), "State without Callisto loses its disabled default");

                RadioData radio = new RadioData(null);
                TimelineLayers.restore(List.of(full, radio));
                check(TimelineLayers.get().getLast() == radio && TimelineLayers.get().size() == 2, "Explicit Callisto entry is replaced or duplicated");
                TimelineLayers.restore(List.of());
                check(TimelineLayers.get().size() == 1 && TimelineLayers.get().getFirst() instanceof RadioData && !TimelineLayers.get().getFirst().isEnabled(), "Empty state loses disabled Callisto");
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                for (TimelineLayer layer : List.copyOf(TimelineLayers.get()))
                    TimelineLayers.remove(layer);
            }
        });
    }

    private static void checkExportImport() throws Exception {
        EventQueue.invokeAndWait(() -> {
            Band band = new Band(new BandType(new JSONObject().put("name", "export")), true);
            long previousStart = DrawController.selectedAxis.start();
            long previousEnd = DrawController.selectedAxis.end();
            try {
                DrawController.setSelectedInterval(START, START + 60_000);
                long[] dates = {START, START + 1, START + 100, START + 877, START + 1000};
                float[] values = {1.5f, 2.25f, YAxis.BLANK, 3, 6};
                band.addToCache(values, dates);
                JSONObject document = new JSONObject(band.toJson().toString());
                JSONObject exported = document.getJSONArray("org.helioviewer.jhv.request.timeline").getJSONObject(0);
                check(exported.getBoolean("fullResolution"), "Export loses the resolution setting");
                check(exported.getDouble("multiplier") == 1.5, "Export fixture does not exercise scaled values");
                checkSamples(asSamples(BandImporter.readBand(exported)), dates, values);

                JSONObject oldExport = new JSONObject().put("bandType", new JSONObject().put("name", "old export"))
                        .put("multiplier", 2).put("data", new JSONArray().put(new JSONArray().put(1_700_000_000L).put(1.25)));
                checkSamples(asSamples(BandImporter.readBand(oldExport)), new long[]{1_700_000_000_000L}, new float[]{2.5f});
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                band.remove();
                DrawController.setSelectedInterval(previousStart, previousEnd);
            }
        });
    }

    private static void checkMovieFollow() throws Exception {
        EventQueue.invokeAndWait(() -> {
            long previousStart = DrawController.selectedAxis.start();
            long previousEnd = DrawController.selectedAxis.end();
            try {
                DrawController.setSelectedInterval(START, START + 60_000);
                DrawController.movieRangeChanged(START + 600_000, START + 1_200_000);
                check(DrawController.selectedAxis.start() == START && DrawController.selectedAxis.end() == START + 60_000,
                        "A movie range change moves the timeline without Movie interval");
                DrawController.setFollowMovie(true);
                DrawController.movieRangeChanged(START + 600_000, START + 1_200_000);
                check(DrawController.selectedAxis.start() == START + 600_000 && DrawController.selectedAxis.end() == START + 1_200_000,
                        "Movie interval does not follow a movie range change");
                DrawController.movieRangeChanged(START + 900_000, START + 900_000);
                check(DrawController.selectedAxis.start() == START + 600_000 && DrawController.selectedAxis.end() == START + 1_200_000,
                        "A single-image movie moves the timeline");
                DrawController.moveSelectedInterval(60_000);
                DrawController.movieRangeChanged(START, START + 1_800_000);
                check(!DrawController.isFollowMovie() && DrawController.selectedAxis.start() == START + 660_000,
                        "Moving the timeline by hand does not end Movie interval");
                DrawController.setFollowMovie(true);
                DrawController.setSelectedInterval(START, START + 60_000); // as a loaded state does
                DrawController.movieRangeChanged(START + 600_000, START + 1_200_000);
                check(!DrawController.isFollowMovie() && DrawController.selectedAxis.start() == START && DrawController.selectedAxis.end() == START + 60_000,
                        "An explicit interval gives way to the movie range");
            } finally {
                DrawController.setSelectedInterval(previousStart, previousEnd);
            }
        });
    }

    private static void checkFutureIntervals() throws Exception {
        EventQueue.invokeAndWait(() -> {
            long previousStart = DrawController.selectedAxis.start();
            long previousEnd = DrawController.selectedAxis.end();
            long minute = TimeUtils.MINUTE_IN_MILLIS;
            long day = TimeUtils.DAY_IN_MILLIS;
            long first = TimeUtils.MINIMAL_TIME.milli;
            long last = TimeUtils.MAXIMAL_TIME.milli;
            long now = System.currentTimeMillis();
            try {
                DrawController.setFollowMovie(true);
                DrawController.movieRangeChanged(now + day, now + 4 * day);
                checkSelected(now + day, now + 4 * day, "A forecast movie");
                DrawController.movieRangeChanged(now - day, now + 4 * day);
                checkSelected(now - day, now + 4 * day, "A movie across the present");

                DrawController.setSelectedInterval(now - 2 * day, now);
                DrawController.moveSelectedInterval(day);
                checkSelected(now - day, now + day, "A move into the future");
                DrawController.moveSelectedInterval(last);
                checkSelected(last - 2 * day, last, "A move past the last time");
                DrawController.moveSelectedInterval(-last);
                checkSelected(first, first + 2 * day, "A move past the first time");
                DrawController.setSelectedInterval(last + day, last + 2 * day);
                checkSelected(last - minute, last, "An interval after the last time");
                DrawController.setSelectedInterval(first - 2 * day, first - day);
                checkSelected(first, first + minute, "An interval before the first time");

                // Maximum interval reaches the present, or a later end already shown
                DrawController.setSelectedInterval(START, START + day);
                checkMaximum(DrawController.availableAxis.end());
                DrawController.setSelectedInterval(now - 5 * day, now - 2 * day);
                checkMaximum(now);
                DrawController.setSelectedInterval(now - day, now + 4 * day);
                checkMaximum(now + 4 * day);

                DrawController.setGraphSize(600, 300);
                DrawController.setSelectedInterval(now - 2 * day, now);
                zoomTime(.1, 1000);
                check(DrawController.selectedAxis.start() < now - 3 * day, "Zooming out does not extend the interval");
                checkEnd(now, "Zooming out from the past");
                DrawController.setSelectedInterval(now + day, now + 2 * day);
                zoomTime(.5, 1000);
                check(DrawController.selectedAxis.start() < now + day && DrawController.selectedAxis.end() > now + 2 * day,
                        "Zooming out of a forecast does not extend both ends");
                DrawController.setSelectedInterval(now - 2 * day, now - day);
                zoomTime(.9, -1000);
                long start = DrawController.selectedAxis.start();
                check(start >= now - 2 * day && start + minute <= now - day, "Zooming in leaves the interval");
                for (int i = 0; i < 10; i++)
                    zoomTime(.9, -1000);
                // Rounding can leave a millisecond
                check(Math.abs(DrawController.selectedAxis.start() - start) <= 1 && DrawController.selectedAxis.end() - start <= minute + 1,
                        "Zooming in at one minute moves the interval");
            } finally {
                DrawController.setSelectedInterval(previousStart, previousEnd);
            }
        });
    }

    private static void zoomTime(double position, double distance) {
        Rect area = DrawController.getGeometry().area();
        DrawController.zoomXY(area.x() + (int) (position * area.width()), area.y() + area.height() / 2, distance, false, false, false);
    }

    private static void checkMaximum(long end) {
        long start = DrawController.availableAxis.start();
        TimelineZoom.All.apply();
        check(DrawController.selectedAxis.start() == start, "Maximum interval does not start with the available interval");
        checkEnd(end, "Maximum interval");
    }

    // The present advances during the test
    private static void checkEnd(long end, String message) {
        long late = DrawController.selectedAxis.end() - end;
        check(late >= 0 && late < TimeUtils.MINUTE_IN_MILLIS, message + " ends at " + TimeUtils.format(DrawController.selectedAxis.end()));
    }

    private static void checkSelected(long start, long end, String message) {
        check(DrawController.selectedAxis.start() == start && DrawController.selectedAxis.end() == end, message + " selects "
                + TimeUtils.format(DrawController.selectedAxis.start()) + " - " + TimeUtils.format(DrawController.selectedAxis.end()));
    }

    private static void checkLayerCreation() throws Exception {
        EventQueue.invokeAndWait(() -> {
            BandType first = new BandType(new JSONObject().put("name", "first"));
            BandType second = new BandType(new JSONObject().put("name", "second"));
            BandType third = new BandType(new JSONObject().put("name", "third"));
            Band existing = TimelineLayers.addBands(List.of(first), false).getFirst();
            List<int[]> events = new ArrayList<>();
            TimelineLayers.Listener listener = new TimelineLayers.Listener() {
                @Override
                public void layersAdded(int firstRow, int lastRow) {
                    events.add(new int[]{firstRow, lastRow});
                }

                @Override
                public void layersUpdated(int firstRow, int lastRow) {
                    events.add(new int[]{firstRow, lastRow});
                }

                @Override
                public void layerRemoved(int row, TimelineLayer layer) {
                    events.add(new int[]{row, -1});
                }

                @Override
                public void layersReplaced() {
                    events.add(new int[]{-1, -1});
                }
            };
            TimelineLayers.addListener(listener);
            try {
                List<Band> added = TimelineLayers.addBands(List.of(first, second, second, third, first), true);
                check(TimelineLayers.get().size() == 3, "Existing selection adds another row");
                check(added.equals(List.of(existing, added.get(1), added.get(1), added.get(3), existing)),
                        "Overlapping selections lose their order or create duplicate bands");
                check(added.get(0) == existing && !existing.isFullResolution(), "Existing layer was changed");
                check(added.get(1).isFullResolution() && added.get(3).isFullResolution(), "New layers lost the selection setting");
                check(events.size() == 1 && events.getFirst()[0] == 1 && events.getFirst()[1] == 2,
                        "Adding layers does not report exactly the newly inserted rows");
                events.clear();
                check(TimelineLayers.addBands(List.of(second), false).getFirst() == added.get(1), "Re-adding replaces a layer");
                check(added.get(1).isFullResolution() && TimelineLayers.get().size() == 3, "Re-adding changes resolution or row count");
                check(TimelineLayers.addBands(List.of(), true).isEmpty(), "Empty selection returns bands");
                check(events.isEmpty(), "Existing or empty selections notify a layer change");

                Band middle = added.get(1);
                Band last = added.get(3);
                TimelineLayers.setEnabled(middle, false);
                TimelineLayers.setEnabled(middle, false);
                check(events.size() == 1 && Arrays.equals(events.getFirst(), new int[]{1, 1}), "Disabling a band must update its row once");
                DrawController.setGraphSize(600, 300);
                DrawController.setStacked(true);
                GraphGeometry geometry = DrawController.getGeometry();
                check(geometry.plots().size() == 2 && geometry.axes().getLast().layer() == last, "Hidden band kept a row");
                Rect bottom = geometry.area(geometry.axes().getLast());
                last.getYAxis().reset(10, 20);
                existing.getYAxis().reset(30, 40);
                DrawController.resetAxis(bottom.x() + 5, bottom.y() + 5);
                check(last.getYAxis().start() == third.getMin() && existing.getYAxis().start() == 30, "Reset targeted the wrong stacked axis");
                TimelineLayers.setEnabled(middle, true);
                check(geometry.axes().size() == 3 && geometry.axes().get(1).layer() == middle, "Showing a band changed its order");
            } finally {
                DrawController.setStacked(false);
                TimelineLayers.removeListener(listener);
                for (TimelineLayer layer : List.copyOf(TimelineLayers.get()))
                    TimelineLayers.remove(layer);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static void checkHapiRequests() throws Exception {
        long start = Instant.parse("2024-01-01T00:00:00.123Z").toEpochMilli();
        long[] dates = new long[13];
        float[] detail = new float[13];
        ByteBuffer binary = ByteBuffer.allocate(13 * (24 + 3 * Double.BYTES)).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < dates.length; i++) {
            dates[i] = start + i * 10_000L;
            detail[i] = i == 3 ? YAxis.BLANK : 100 + i;
            binary.put(Instant.ofEpochMilli(dates[i]).toString().getBytes(StandardCharsets.US_ASCII));
            binary.putDouble(i).putDouble(i == 3 ? -1 : detail[i]).putDouble(200 + i);
        }
        String info = """
                {"HAPI":"3.1", "status":{"code":1200,"message":"OK"},
                 "startDate":"2023-01-01T00:00:00Z", "stopDate":"2025-01-01T00:00:00Z",
                 "parameters":[
                   {"name":"Time","type":"isotime","length":24,"units":"UTC","fill":null},
                   {"name":"mean","type":"double","units":"nT","fill":"-1"},
                   {"name":"detail","type":"double","units":"nT","fill":"-1"},
                   {"name":"bar","type":"double","units":"nT","fill":"-1","jhvparams":{"plotType":"bar","barWidth":10}}
                 ]}
                """;
        String catalogResponse = """
                {"HAPI":"3.1", "status":{"code":1200,"message":"OK"},
                 "catalog":[{"id":"test","title":"Test"}]}
                """;
        Map<String, byte[]> responses = Map.of(
                "/catalog", catalogResponse.getBytes(StandardCharsets.UTF_8),
                "/info", info.getBytes(StandardCharsets.UTF_8), "/data", binary.array());
        AtomicInteger dataRequests = new AtomicInteger();
        AtomicBoolean holdDownloads = new AtomicBoolean();
        CountDownLatch downloadStarted = new CountDownLatch(1);
        CountDownLatch releaseDownload = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                String path = exchange.getRequestURI().getPath();
                if ("/data".equals(path)) {
                    dataRequests.incrementAndGet();
                    if (holdDownloads.get()) {
                        downloadStarted.countDown();
                        try {
                            if (!releaseDownload.await(10, TimeUnit.SECONDS)) {
                                exchange.sendResponseHeaders(504, -1);
                                return;
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                    String query = URLDecoder.decode(exchange.getRequestURI().getRawQuery(), StandardCharsets.UTF_8);
                    if (!query.contains("parameters=mean,detail,bar")) {
                        exchange.sendResponseHeaders(400, -1);
                        return;
                    }
                }
                byte[] body = responses.get(path);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        Map<Object, Object> catalogs = (Map<Object, Object>) field(BandReaderHapi.class, null, "catalogs");
        try {
            Object catalog = HapiCatalogTest.load("http://127.0.0.1:" + server.getAddress().getPort() + "/")[0];
            catalogs.put("Test", catalog);
            BandDataset[] datasets = (BandDataset[]) field(catalog.getClass(), catalog, "datasets");
            List<BandType> types = datasets[0].bandTypes();
            check(types.size() == 3, "Fixture parameters missing from catalog");
            Map<BandType, Boolean> resolutions = new HashMap<>();
            types.forEach(type -> resolutions.put(type, false));
            resolutions.put(types.get(1), true);
            Callable<List<BandData>> request = BandReaderHapi.dataRequest(resolutions, start, start + 130_000);
            // A submitted request must retain its choices independently of subsequent caller changes.
            resolutions.put(types.get(1), false);
            List<BandData> mixed = request.call();
            check(dataRequests.get() == 1, "Mixed resolutions split the grouped request");
            check(mixed.size() == 3, "Grouped response lost a parameter");
            checkSamples(asSamples(mixed.get(0)), new long[]{start - 123, start - 123 + 60_000, start - 123 + 120_000},
                    new float[]{2.5f, 8.5f, 12});
            checkSamples(asSamples(mixed.get(1)), dates, detail);
            float[] bars = new float[13];
            for (int i = 0; i < bars.length; i++)
                bars[i] = 200 + i;
            checkSamples(asSamples(mixed.get(2)), dates, bars);

            List<BandData> defaults = BandReaderHapi.dataRequest(resolutions, start, start + 130_000).call();
            checkSamples(asSamples(defaults.get(0)), mixed.get(0).dates(), mixed.get(0).values());
            checkSamples(asSamples(defaults.get(1)), mixed.get(0).dates(), new float[]{102.4f, 108.5f, 112});
            checkSamples(asSamples(defaults.get(2)), dates, bars);
            resolutions.replaceAll((type, resolution) -> true);
            List<BandData> full = BandReaderHapi.dataRequest(resolutions, start, start + 130_000).call();
            float[] mean = new float[dates.length];
            for (int i = 0; i < mean.length; i++)
                mean[i] = i;
            checkSamples(asSamples(full.get(0)), dates, mean);
            checkSamples(asSamples(full.get(1)), dates, detail);
            checkSamples(asSamples(full.get(2)), dates, bars);
            check(dataRequests.get() == 3, "Unexpected number of data requests");
            checkBandLoading(types.get(1), mixed.get(1), start);
            holdDownloads.set(true);
            checkActiveRequestReuse(types, start, downloadStarted);
        } finally {
            releaseDownload.countDown();
            catalogs.clear();
            server.stop(0);
        }
    }

    private static void checkActiveRequestReuse(List<BandType> types, long start, CountDownLatch downloadStarted) throws Exception {
        List<Interval> intervals = List.of(new Interval(start, start + 130_000));
        Band[] bands = new Band[4];
        try {
            EventQueue.invokeAndWait(() -> {
                for (int i = 0; i < types.size(); i++) {
                    bands[i] = new Band(types.get(i));
                    BandDownloads.start(bands[i], intervals);
                }
            });
            check(downloadStarted.await(10, TimeUnit.SECONDS), "Grouped download did not start");
            EventQueue.invokeAndWait(() -> {
                try {
                    BandDownloads.stop(bands[0]);
                    bands[3] = new Band(types.get(0));
                    BandDownloads.start(bands[3], intervals);
                    Map<?, ?> pending = (Map<?, ?>) field(BandDownloads.class, null, "pendingDownloads");
                    List<?> active = (List<?>) field(BandDownloads.class, null, "activeDownloads");
                    check(pending.isEmpty() && active.size() == 1, "Matching resolution does not reuse the active request");
                    Field lastRefresh = Band.class.getDeclaredField("lastRefresh");
                    lastRefresh.setAccessible(true);
                    lastRefresh.setLong(bands[3], 0);
                    bands[3].expireRecentRequests(System.currentTimeMillis());
                    check(lastRefresh.getLong(bands[3]) == 0, "Refreshing does not wait for an active download");
                    bands[3].remove();
                    bands[3] = new Band(types.get(0), true);
                    BandDownloads.start(bands[3], intervals);
                    check(pending.size() == 1 && active.size() == 1, "Different resolution reuses the old request");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
        } finally {
            EventQueue.invokeAndWait(() -> {
                for (Band band : bands) {
                    if (band != null)
                        band.remove();
                }
            });
        }
    }

    private static List<BandCache.DateValue> asSamples(BandData data) {
        ArrayList<BandCache.DateValue> samples = new ArrayList<>();
        for (int i = 0; i < data.dates().length; i++)
            samples.add(new BandCache.DateValue(data.dates()[i], data.values()[i]));
        return samples;
    }

    private static void checkBandLoading(BandType type, BandData data, long start) throws Exception {
        EventQueue.invokeAndWait(() -> {
            Band full = new Band(type, true);
            Band standard = new Band(type);
            try {
                full.downloadSucceeded(data);
                BandCache cache = (BandCache) field(Band.class, full, "bandCache");
                check(cache.getValue(data.dates()[1]) == data.values()[1], "Band cache loses sub-minute samples");
                check(cache.getValue(data.dates()[3]) == YAxis.BLANK, "Band cache loses missing samples");
                check(field(Band.class, standard, "bandCache") instanceof BandCacheMinute, "Default cache changed");
                TimeAxis interval = new TimeAxis(start, start + 130_000);
                full.fetchData(interval);
                standard.fetchData(interval);
                RequestCache fullRequests = (RequestCache) field(Band.class, full, "requestCache");
                RequestCache standardRequests = (RequestCache) field(Band.class, standard, "requestCache");
                long dayStart = Math.floorDiv(start, TimeUtils.DAY_IN_MILLIS) * TimeUtils.DAY_IN_MILLIS;
                check(fullRequests.getAllRequestIntervals().equals(List.of(new Interval(dayStart, dayStart + TimeUtils.DAY_IN_MILLIS))),
                        "Requests must cover complete UTC days");
                check(standardRequests.getAllRequestIntervals().equals(fullRequests.getAllRequestIntervals()),
                        "Display resolution changes download coverage");
                checkDownloadIntervals(type);
                checkRefresh(type);
            } catch (Exception e) {
                throw new AssertionError(e);
            } finally {
                full.remove();
                standard.remove();
            }
        });
    }

    private static void checkDownloadIntervals(BandType type) {
        long minute = TimeUtils.MINUTE_IN_MILLIS;
        long day = TimeUtils.DAY_IN_MILLIS;
        for (boolean fullResolution : new boolean[]{false, true}) {
            Band band = new Band(type, fullResolution);
            try {
                check(band.reserveDownloadIntervals(0, 0).isEmpty(), "Empty range reserves data");
                check(band.reserveDownloadIntervals(0, 7 * day).equals(List.of(new Interval(0, 7 * day))), "Week block coverage");
                check(band.reserveDownloadIntervals(minute, 7 * day + minute).equals(List.of(new Interval(7 * day, 8 * day))), "Pan misses next day");
                for (int pan = 1; pan <= 12; pan++) {
                    long shift = pan * 10 * minute;
                    check(band.reserveDownloadIntervals(shift, 7 * day + shift).isEmpty(), "Small pan repeats a request");
                }
                check(band.reserveDownloadIntervals(day, 8 * day).isEmpty(), "Exact block boundary requests extra data");
                Interval next = new Interval(8 * day, 9 * day);
                check(band.reserveDownloadIntervals(day + minute, 8 * day + minute).equals(List.of(next)), "Crossing boundary misses next block");
                check(band.reserveDownloadIntervals(day + minute, 8 * day + minute).isEmpty(), "In-flight request duplicated");
                band.requestFailed(next);
                check(band.reserveDownloadIntervals(day + minute, 8 * day + minute).equals(List.of(next)), "Failed request cannot retry");
                check(band.reserveDownloadIntervals(0, 8 * day).isEmpty(), "Failure removed neighboring coverage");
                check(band.reserveDownloadIntervals(-day + minute, 10 * day - minute).equals(List.of(new Interval(-day, 0), new Interval(9 * day, 10 * day))),
                        "Zoom loses or repeats coverage");
            } finally {
                band.remove();
            }
            Band large = new Band(type, fullResolution);
            try {
                List<Interval> chunks = large.reserveDownloadIntervals(-day, 90 * day);
                check(Interval.merge(chunks).equals(List.of(new Interval(-day, 90 * day))), "Large request has gaps or wrong bounds");
                long end = -day;
                for (Interval chunk : chunks) {
                    check(chunk.start() == end && chunk.end() - chunk.start() <= 21 * day, "Chunks overlap or exceed request limit");
                    end = chunk.end();
                }
                check(large.reserveDownloadIntervals(0, 90 * day).isEmpty(), "Large in-flight request duplicated");
            } finally {
                large.remove();
            }
        }
    }

    private static void checkRefresh(BandType type) throws Exception {
        long minute = TimeUtils.MINUTE_IN_MILLIS;
        long day = TimeUtils.DAY_IN_MILLIS;
        Field lastRefresh = Band.class.getDeclaredField("lastRefresh");
        lastRefresh.setAccessible(true);
        Band band = new Band(type);
        try {
            long now = lastRefresh.getLong(band);
            long today = TimeUtils.floorDay(now);
            band.reserveDownloadIntervals(today - 10 * day, today + 5 * day);
            band.expireRecentRequests(now + 15 * minute - 1);
            check(band.reserveDownloadIntervals(today - 10 * day, today + 5 * day).isEmpty(), "Recent data requested again too early");

            band.expireRecentRequests(now + 15 * minute);
            check(band.reserveDownloadIntervals(today - 10 * day, today - 3 * day).isEmpty(), "Old data requested again");
            check(band.reserveDownloadIntervals(today - 10 * day, today + day).equals(List.of(new Interval(today - 3 * day, today + day))),
                    "Recent data not requested again");
            check(band.reserveDownloadIntervals(today, today + 5 * day).equals(List.of(new Interval(today + day, today + 5 * day))),
                    "Future data not requested again");
            band.expireRecentRequests(now + 20 * minute);
            check(band.reserveDownloadIntervals(today - 10 * day, today + 5 * day).isEmpty(), "Refreshed data requested again");

            // After a pause, everything possibly incomplete at the last refresh
            band.expireRecentRequests(now + 30 * day);
            long refreshed = TimeUtils.floorDay(now + 15 * minute) - 3 * day;
            check(band.reserveDownloadIntervals(today - 10 * day, today + 5 * day).equals(List.of(new Interval(refreshed, today + 5 * day))),
                    "A pause loses incomplete data");

            TimeAxis axis = new TimeAxis(today - day, today + day);
            lastRefresh.setLong(band, System.currentTimeMillis());
            band.fetchData(axis);
            check(!band.isDownloading(), "Fetching repeats a request");
            lastRefresh.setLong(band, System.currentTimeMillis() - 16 * minute);
            band.fetchData(axis);
            check(band.isDownloading(), "Fetching does not refresh recent data");
            lastRefresh.setLong(band, System.currentTimeMillis() - 16 * minute);
            band.fetchData(new TimeAxis(today, today + day));
            check(band.reserveDownloadIntervals(today - day, today + day).isEmpty(), "Refreshing overlaps a running download");
            BandDownloads.stop(band);
            band.fetchData(axis);
            check(band.isDownloading(), "Refreshing is lost after a running download");
        } finally {
            band.remove();
        }
    }

    private static void checkReplacing() throws Exception {
        long minute = TimeUtils.MINUTE_IN_MILLIS;
        long day = TimeUtils.DAY_IN_MILLIS;
        // Two days on either side of a cache chunk boundary, between samples only imported
        long middle = START / (8 * day) * 8 * day;
        long[] dates = {middle - 9 * day, middle - day - minute, middle - day, middle - minute, middle, middle + day - minute, middle + day};
        EventQueue.invokeAndWait(() -> {
            try {
                for (String scale : new String[]{"logarithmic", "positivelinear", "linear"}) {
                    BandType type = new BandType(new JSONObject().put("name", "Forecast").put("scale", scale).put("range", new JSONArray().put(1).put(1000)));
                    for (boolean fullResolution : new boolean[]{false, true}) {
                        Band band = new Band(type, fullResolution);
                        Band expected = new Band(type, fullResolution);
                        try {
                            BandCache cache = (BandCache) field(Band.class, band, "bandCache");
                            band.addToCache(new float[]{40, 90, 500, 600, 700, 800, 30}, dates);
                            band.downloadSucceeded(null);
                            check(cache.getValue(middle) == 700, "Empty reply erases data");

                            // Lower values, and fewer of them
                            band.downloadSucceeded(new BandData(type, new long[]{middle - day, middle, middle + day - minute}, new float[]{150, 170, 160}));
                            // Not in time order
                            band.downloadSucceeded(new BandData(type, new long[]{middle, middle + day - minute, middle - day}, new float[]{70, 60, 50}));
                            expected.addToCache(new float[]{40, 90, 50, 70, 60, 30},
                                    new long[]{dates[0], dates[1], dates[2], middle, dates[5], dates[6]});
                            BandCache fresh = (BandCache) field(Band.class, expected, "bandCache");
                            for (int width = 1 << 15; width > 0; width /= 2)
                                checkSameValues(cache.getValues(width, dates[0], dates[6]), fresh.getValues(width, dates[0], dates[6]));

                            band.downloadSucceeded(new BandData(type, new long[]{dates[0], dates[6]}, new float[]{YAxis.BLANK, YAxis.BLANK}));
                            check(cache.getValues(4000, dates[0], dates[6]).isEmpty(), "Withdrawn data remains");
                            check(fullResolution || !cache.hasData(), "Emptied cache reports data");
                        } finally {
                            band.remove();
                            expected.remove();
                        }
                    }
                }
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void checkSameValues(List<List<BandCache.DateValue>> actual, List<List<BandCache.DateValue>> expected) {
        check(actual.size() == expected.size(), "Replacing changes the gaps");
        for (int i = 0; i < expected.size(); i++) {
            List<BandCache.DateValue> run = expected.get(i);
            long[] dates = new long[run.size()];
            float[] values = new float[run.size()];
            for (int j = 0; j < dates.length; j++) {
                dates[j] = run.get(j).milli;
                values[j] = run.get(j).value;
            }
            checkSamples(actual.get(i), dates, values);
        }
    }

    private static Object field(Class<?> owner, Object target, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void checkEmpty() {
        BandCacheFull cache = new BandCacheFull();
        cache.addToCache(AXIS, new float[0], new long[0]);
        check(!cache.hasData(), "Empty cache reports data");
        check(cache.getValues(100, START, START + 1000).isEmpty(), "Empty cache produces a graph");
        check(cache.getValue(START) == YAxis.BLANK, "Empty cache produces a value");
        float[] bounds = cache.getBounds(START, START + 1000);
        check(bounds[0] == Float.POSITIVE_INFINITY && bounds[1] == Float.NEGATIVE_INFINITY, "Empty bounds changed");
    }

    private static void checkOrderingAndGaps() {
        BandCacheFull cache = new BandCacheFull();
        // The later interval finishes downloading first.
        cache.addToCache(AXIS, new float[]{40, 50}, new long[]{START + 400, START + 500});
        cache.addToCache(AXIS, new float[]{10, 20, YAxis.BLANK, 30},
                new long[]{START, START + 100, START + 200, START + 300});
        List<List<BandCache.DateValue>> segments = cache.getValues(1, START, START + 500);
        check(segments.size() == 2, "Missing sample does not split the graph");
        checkSamples(segments.get(0), new long[]{START, START + 100}, new float[]{10, 20});
        checkSamples(segments.get(1), new long[]{START + 300, START + 400, START + 500}, new float[]{30, 40, 50});
        checkSamples(cache.getValues(100, START + 325, START + 375).getFirst(),
                new long[]{START + 300, START + 400}, new float[]{30, 40});
        check(cache.getValues(100, START + 125, START + 275).isEmpty(), "Neighbors bridged a gap");
        check(cache.getValue(START + 200) == YAxis.BLANK, "Missing sample has a value");
        check(cache.getValue(START - 1) == YAxis.BLANK && cache.getValue(START + 501) == YAxis.BLANK,
                "Values extend beyond the cached interval");
        float[] bounds = cache.getBounds(START + 100, START + 400);
        check(bounds[0] == 20 && bounds[1] == 40, "Bounds include missing or out-of-range samples");
        segments = cache.getValues(1, START + 300, START + 400);
        check(segments.size() == 1, "Visible interval has unexpected segments");
        checkSamples(segments.getFirst(), new long[]{START + 300, START + 400}, new float[]{30, 40});

        cache.addToCache(AXIS, new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.MAX_VALUE},
                new long[]{START + 600, START + 700, START + 800});
        check(cache.getValues(100, START + 600, START + 800).isEmpty(), "Invalid values enter the graph");
    }

    private static void checkUnsortedAndEqualTimestamps() {
        BandCacheFull cache = new BandCacheFull();
        cache.addToCache(AXIS, new float[]{20, 10, 21}, new long[]{START + 200, START + 100, START + 200});
        cache.addToCache(AXIS, new float[]{22, 40, 30}, new long[]{START + 200, START + 400, START + 300});
        cache.addToCache(AXIS, new float[]{41, 50}, new long[]{START + 400, START + 500});
        cache.addToCache(AXIS, new float[0], new long[0]);
        List<List<BandCache.DateValue>> graph = cache.getValues(1, START, START + 500);
        check(graph.size() == 1, "Sorting splits continuous data");
        checkSamples(graph.getFirst(),
                new long[]{START + 100, START + 200, START + 200, START + 200, START + 300, START + 400, START + 400, START + 500},
                new float[]{10, 20, 21, 22, 30, 40, 41, 50});
        check(cache.getValue(START + 200) == 20, "Equal-timestamp ordering changes the selected value");
    }

    private static void checkGraphSnapshot() {
        BandCacheFull cache = new BandCacheFull();
        cache.addToCache(AXIS, new float[]{YAxis.BLANK, 10, YAxis.BLANK, YAxis.BLANK, 20, YAxis.BLANK},
                new long[]{START, START + 100, START + 200, START + 300, START + 400, START + 500});
        List<List<BandCache.DateValue>> snapshot = cache.getValues(100, START, START + 500);
        check(snapshot.size() == 2, "Leading, consecutive or trailing gaps create extra segments");
        cache.addToCache(AXIS, new float[]{5, 15, 30}, new long[]{START - 100, START + 250, START + 600});
        checkSamples(snapshot.get(0), new long[]{START + 100}, new float[]{10});
        checkSamples(snapshot.get(1), new long[]{START + 400}, new float[]{20});
        check(cache.getValues(100, START + 200, START + 249).isEmpty(), "An all-missing view contains graph data");
        check(cache.getValues(100, START + 700, START + 800).isEmpty(), "View beyond the cache contains graph data");
        List<List<BandCache.DateValue>> updated = cache.getValues(100, START + 250, START + 400);
        check(updated.size() == 2, "Updated view loses a gap");
        checkSamples(updated.get(0), new long[]{START + 250}, new float[]{15});
        checkSamples(updated.get(1), new long[]{START + 400}, new float[]{20});
    }

    private static void checkMinuteCache() {
        long minute = TimeUtils.MINUTE_IN_MILLIS;
        long chunk = 8 * TimeUtils.DAY_IN_MILLIS;
        long start = START / chunk * chunk;
        BandCacheMinute cache = new BandCacheMinute();
        check(cache.getValues(100, start, start + minute).isEmpty(), "Empty minute cache produces a graph");
        cache.addToCache(AXIS, new float[]{YAxis.BLANK}, new long[]{start});
        check(cache.getValues(100, start, start + minute).isEmpty(), "Blank-only minute cache produces a graph");

        cache.addToCache(AXIS, new float[]{10, 20, YAxis.BLANK, 30, 40, YAxis.BLANK},
                new long[]{start, start + minute, start + 2 * minute, start + 3 * minute, start + 4 * minute, start + 5 * minute});
        List<List<BandCache.DateValue>> runs = cache.getValues(100, start, start + 6 * minute);
        check(runs.size() == 2, "Minute gaps create empty runs or join separate runs");
        checkSamples(runs.get(0), new long[]{start, start + minute}, new float[]{10, 20});
        checkSamples(runs.get(1), new long[]{start + 3 * minute, start + 4 * minute}, new float[]{30, 40});
        check(cache.getValues(100, start + 10 * minute, start + 20 * minute).isEmpty(), "Empty minute view produces a graph");

        BandCacheMinute missingChunk = new BandCacheMinute();
        long beforeGap = start + chunk - minute;
        long afterGap = start + 2 * chunk;
        missingChunk.addToCache(AXIS, new float[]{41, 42}, new long[]{beforeGap, afterGap});
        runs = missingChunk.getValues(100_000, beforeGap, afterGap + minute);
        check(runs.size() == 2, "Missing minute chunk joins runs or leaves an empty run");
        checkSamples(runs.get(0), new long[]{beforeGap}, new float[]{41});
        checkSamples(runs.get(1), new long[]{afterGap}, new float[]{42});
        check(missingChunk.getValues(100_000, start + chunk, afterGap - minute).isEmpty(), "Missing chunk produces a graph");

        BandCacheMinute adjacent = new BandCacheMinute();
        adjacent.addToCache(AXIS, new float[]{10, 20, 30}, new long[]{beforeGap, start + chunk, start + chunk + minute});
        long boundary = start + chunk;
        check(adjacent.getValue(boundary - minute / 2 - 1) == 10, "Minute lookup rounded up too early");
        check(adjacent.getValue(boundary - minute / 2) == 20 && adjacent.getValue(boundary - 1) == 20,
                "Minute lookup lost the first sample in the next chunk");
        check(missingChunk.getValue(boundary - 1) == YAxis.BLANK, "Minute lookup crossed a missing chunk");
        runs = adjacent.getValues(100, beforeGap + minute / 2, start + chunk + minute / 2);
        checkSamples(runs.getFirst(), new long[]{beforeGap, start + chunk, start + chunk + minute}, new float[]{10, 20, 30});

        BandCacheMinute coarse = new BandCacheMinute();
        coarse.addToCache(AXIS, new float[]{50}, new long[]{start});
        coarse.addToCache(AXIS, new float[]{YAxis.BLANK}, new long[]{start + minute});
        runs = coarse.getValues(1, start, start + 8 * minute);
        check(runs.size() == 1, "Blank minute sample erased a coarse value or added an empty run");
        checkSamples(runs.getFirst(), new long[]{start}, new float[]{50});

        // The last sample of the three coarsest levels also covers the rest of the chunk.
        BandCacheMinute uneven = new BandCacheMinute();
        long end = start + chunk - minute;
        uneven.addToCache(AXIS, new float[]{20, 15, 10}, new long[]{end, start + 10751 * minute, start});
        checkSamples(uneven.getValues(23, start, end).stream().flatMap(List::stream).toList(),
                new long[]{start, start + 20 * 512 * minute, start + 21 * 512 * minute}, new float[]{10, 15, 20});
        checkSamples(uneven.getValues(12, start, end).stream().flatMap(List::stream).toList(),
                new long[]{start, start + 10 * 1024 * minute}, new float[]{10, 20});
        checkSamples(uneven.getValues(6, start, end).stream().flatMap(List::stream).toList(),
                new long[]{start, start + 4 * 2048 * minute}, new float[]{10, 20});
    }

    private static void checkPointerValues() {
        long minute = TimeUtils.MINUTE_IN_MILLIS;
        long start = Math.floorDiv(START, TimeUtils.DAY_IN_MILLIS) * TimeUtils.DAY_IN_MILLIS;
        Band bars = new Band(new BandType(new JSONObject().put("name", "bars").put("plotType", "bar").put("barWidth", 10800)));
        bars.addToCache(new float[]{1, 2, 3}, new long[]{start + 180 * minute, start + 360 * minute, start + 720 * minute});
        check("1".equals(bars.getStringValue(start + minute)) && "1".equals(bars.getStringValue(start + 180 * minute)), "No value over a bar");
        check("2".equals(bars.getStringValue(start + 181 * minute)), "Wrong value over the next bar");
        check("--".equals(bars.getStringValue(start + 361 * minute)) && "--".equals(bars.getStringValue(start + 539 * minute)), "Value over a missing bar");
        check("3".equals(bars.getStringValue(start + 541 * minute)), "No value after a missing bar");
        check("--".equals(bars.getStringValue(start + 721 * minute)), "Value after the last bar");

        Band line = new Band(new BandType(new JSONObject().put("name", "field")));
        line.addToCache(new float[]{-103.5f, -999.9f}, new long[]{start, start + minute});
        check("-103.5".equals(line.getStringValue(start)), "Strong negative field dropped");
        check("--".equals(line.getStringValue(start + minute)), "Fill value shown");
    }

    private static void checkRemap() throws Exception {
        Band band = new Band(new BandType(new JSONObject().put("name", "remap").put("range", new JSONArray(List.of(0, 100)))), true);
        Graphics2D g = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB).createGraphics();
        ReferenceChart painter = new ReferenceChart(g);
        CountDownLatch delivered = new CountDownLatch(1);
        TimelineChart chart = new TimelineChart(ReferenceChart.THEME, () -> {
            if (band.hasData() && !band.isRemapping())
                delivered.countDown();
        });
        try {
            EventQueue.invokeAndWait(() -> {
                chart.resize(320, 180, 640, 360);
                DrawController.setSelectedInterval(START, START + 120_000);
                TimelineLayers.add(band);
                chart.setActive(true);
                band.addToCache(new float[]{10, 20, 30}, new long[]{START, START + 60_000, START + 120_000});
                long before = chart.prepareForDisplay(painter, -1);
                DrawController.moveX(1);
                check(band.isRemapping() && chart.prepareForDisplay(painter, before) == before, "Pan presented axes without matching traces");
                // A download can supersede the remap before its queued UI callback runs.
                band.addToCache(new float[]{25}, new long[]{START + 90_000});
                check(band.isRemapping() && chart.prepareForDisplay(painter, before) == before, "Download broke a pending remap");
            });
            check(delivered.await(3, TimeUnit.SECONDS), "Missing graph completion wake");
            EventQueue.invokeAndWait(() -> {
                check(!band.isRemapping(), "Latest graph was never published");
                long before = chart.prepare(painter);
                band.setDataColor(Color.RED.getRGB());
                check(chart.prepareForDisplay(painter, before) == before + 1, "Band color edit was throttled");
            });
        } finally {
            EventQueue.invokeAndWait(() -> {
                g.dispose();
                chart.setActive(false);
                TimelineLayers.remove(band);
            });
        }
    }

    private static void checkMinuteGraphClearing() throws Exception {
        EventQueue.invokeAndWait(() -> {
            Band band = new Band(new BandType(new JSONObject().put("name", "empty minute view")
                    .put("range", new JSONArray(List.of(0, 100)))));
            TimelineChart chart = new TimelineChart(ReferenceChart.THEME, () -> {});
            BufferedImage image = new BufferedImage(320, 180, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            ReferenceChart painter = new ReferenceChart(g);
            try {
                long start = START / 60_000 * 60_000;
                chart.resize(320, 180, 320, 180);
                DrawController.setSelectedInterval(start, start + 60_000);
                TimelineLayers.add(band);
                chart.setActive(true);
                band.setDataColor(Color.RED.getRGB());
                band.addToCache(new float[]{50, 50}, new long[]{start, start + 60_000});
                long before = chart.prepareForDisplay(painter, -1);
                band.draw(painter, DrawController.getGeometry().area(), false);
                check(image.getRGB(150, 87) == Color.RED.getRGB(), "Empty-view fixture did not draw its initial graph");

                // Propagation changes the layout and moves the requested interval beyond the cache.
                band.setPropagationDelay(1);
                long shifted = chart.prepareForDisplay(painter, before);
                check(shifted > before, "Empty layout waited for a worker");
                band.setPropagationDelay(1);
                check(chart.prepareForDisplay(painter, shifted) == shifted, "Reapplying a delay rebuilt the chart");
                g.setColor(Color.BLACK);
                g.fillRect(0, 0, image.getWidth(), image.getHeight());
                band.draw(painter, DrawController.getGeometry().area(), false);
                for (int pixel : image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth()))
                    check(pixel == Color.BLACK.getRGB(), "Empty minute view retained the previous graph");
            } finally {
                g.dispose();
                chart.setActive(false);
                TimelineLayers.remove(band);
            }
        });
    }

    private static void checkFullSampleCount() {
        int count = 100_000;
        long[] dates = new long[count];
        float[] values = new float[count];
        for (int i = 0; i < count; i++) {
            dates[i] = START + 100L * i;
            values[i] = i;
        }
        BandCacheFull cache = new BandCacheFull();
        cache.addToCache(AXIS, values, dates);
        List<List<BandCache.DateValue>> segments = cache.getValues(800, dates[0], dates[count - 1]);
        check(segments.size() == 1, "Continuous data was split");
        checkSamples(segments.getFirst(), dates, values);

        long next = dates[count - 1] + 100;
        cache.addToCache(AXIS, new float[]{count}, new long[]{next});
        check(cache.getValue(next) == count, "Subsequent download was discarded");
        float[] bounds = cache.getBounds(START, next);
        check(bounds[0] == 0 && bounds[1] == count, "Bounds omit samples after the old cutoff");
        check(cache.getValues(800, START, next).getFirst().size() == count + 1, "Graph omits subsequent download");

        JSONObject exported = new JSONObject();
        cache.serialize(exported, 1);
        JSONArray data = exported.getJSONArray("data");
        check(data.length() == count + 1, "Export omits cached samples");
        for (int i = 0; i <= count; i++) {
            JSONArray sample = data.getJSONArray(i);
            check(sample.getDouble(1) == i,
                    "Exported sample differs at index " + i);
        }
    }

    private static void checkSamples(List<BandCache.DateValue> actual, long[] dates, float[] values) {
        check(actual.size() == dates.length, "Expected " + dates.length + " samples, got " + actual.size());
        for (int i = 0; i < dates.length; i++) {
            BandCache.DateValue sample = actual.get(i);
            check(sample.milli == dates[i] && sample.value == values[i], "Sample differs at index " + i);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
