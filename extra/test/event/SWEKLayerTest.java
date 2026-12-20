package org.helioviewer.jhv.layers;

import java.awt.EventQueue;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.app.state.State;
import org.helioviewer.jhv.event.EventBatch;
import org.helioviewer.jhv.event.EventCacheTest;
import org.helioviewer.jhv.event.EventMetadata;
import org.helioviewer.jhv.event.EventParameter;
import org.helioviewer.jhv.event.RelatedEvents;
import org.helioviewer.jhv.event.SWEK;
import org.helioviewer.jhv.event.SWEKGroup;
import org.helioviewer.jhv.event.SWEKSession;
import org.helioviewer.jhv.event.SWEKSupplier;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.DrawController;
import org.helioviewer.jhv.timelines.EventTimelineLayer;
import org.helioviewer.jhv.timelines.Rect;
import org.helioviewer.jhv.timelines.TimeAxis;
import org.helioviewer.jhv.timelines.TimelineLayers;

import org.json.JSONObject;

public final class SWEKLayerTest {
    private static SWEKSession session;
    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        checkHeadlessIcons();
        checkLabels();
        EventQueue.invokeAndWait(() -> {
            try { checkRestoration(); } catch (Exception e) { throw new AssertionError(e); }
        });
        checkActiveEvents();
        System.out.println("SWEKLayerTest passed");
    }

    private static void checkHeadlessIcons() throws Exception {
        CompletableFuture<SWEKIconImages.Pixels> loaded = new CompletableFuture<>();
        DrawController.Listener listener = new DrawController.Listener() {
            @Override public void dataChanged() {
                SWEKIconImages.Pixels icon = SWEKIconImages.full("Flare");
                if (icon != null) loaded.complete(icon);
            }
        };
        EventQueue.invokeAndWait(() -> {
            DrawController.addDrawListener(listener);
            session = SWEKLayer.SESSION;
        });
        try {
            SWEKIconImages.Pixels icon = loaded.get(10, TimeUnit.SECONDS);
            check(icon.width() == 128 && icon.height() == 128, "full-resolution flare icon for OpenGL");
        } finally {
            EventQueue.invokeAndWait(() -> DrawController.removeDrawListener(listener));
        }
    }

    private static void checkRestoration() throws Exception {
        Field eventsEnabled = EventTimelineLayer.class.getDeclaredField("eventsEnabled");
        eventsEnabled.setAccessible(true);
        Field sessionListeners = SWEKSession.class.getDeclaredField("listeners");
        sessionListeners.setAccessible(true);
        @SuppressWarnings("unchecked")
        Set<SWEKSession.Listener> listeners = (Set<SWEKSession.Listener>) sessionListeners.get(SWEKLayer.SESSION);

        SWEKLayer original = (SWEKLayer) Layers.getLayers().stream().filter(layer -> layer instanceof SWEKLayer).findFirst().orElseThrow();
        check(original.isEnabled() && eventsEnabled.getBoolean(EventTimelineLayer.INSTANCE) && listeners.contains(original),
                "the default scene layer starts enabled with session and timeline subscriptions");
        Method factory = State.class.getDeclaredMethod("readLayer", JSONObject.class);
        factory.setAccessible(true);
        JSONObject state = new JSONObject().put("className", "org.helioviewer.jhv.plugins.swek.SWEKLayer").put("data", new JSONObject().put("icons", false));
        SWEKLayer restored = (SWEKLayer) factory.invoke(null, state);
        check(restored != null && !restored.isIcons() && !restored.isEnabled(), "restoration keeps settings and leaves the new scene layer off");
        LinkedHashMap<Layer, Boolean> layers = new LinkedHashMap<>();
        for (Layer layer : Layers.getLayers()) {
            if (layer != original)
                layers.put(layer, layer.isEnabled());
        }
        layers.put(restored, true);
        Layers.restore(layers);
        // Enabling the new layer before detaching the old one would leave timeline events off.
        check(!original.isEnabled() && restored.isEnabled() && eventsEnabled.getBoolean(EventTimelineLayer.INSTANCE)
                        && !listeners.contains(original) && listeners.contains(restored),
                "restore detaches the old scene layer before enabling the new one");
        Method timelineFactory = State.class.getDeclaredMethod("readTimeline", JSONObject.class);
        timelineFactory.setAccessible(true);
        Object restoredTimeline = timelineFactory.invoke(null, new JSONObject().put("className", "org.helioviewer.jhv.plugins.swek.EventTimelineLayer").put("data", new JSONObject()));
        check(restoredTimeline == EventTimelineLayer.INSTANCE, "timeline restoration reuses the single instance");
        TimelineLayers.add(EventTimelineLayer.INSTANCE);
        TimelineLayers.restore(List.of(EventTimelineLayer.INSTANCE));
        check(TimelineLayers.get().stream().filter(layer -> layer instanceof EventTimelineLayer).count() == 1, "restoration does not duplicate timeline layers");
        layers.remove(restored);
        Layers.restore(layers);
        SWEKLayer replacement = (SWEKLayer) Layers.getLayers().stream().filter(layer -> layer instanceof SWEKLayer).findFirst().orElseThrow();
        check(!restored.isEnabled() && replacement != restored && replacement.isEnabled()
                        && eventsEnabled.getBoolean(EventTimelineLayer.INSTANCE) && !listeners.contains(restored) && listeners.contains(replacement),
                "state omitting SWEK replaces it with an enabled default layer with active subscriptions");
    }

    private static void checkActiveEvents() throws Exception {
        EventQueue.invokeAndWait(() -> {
            try {
                run();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static void run() throws Exception {
        SWEKSupplier supplier = new SWEKSupplier(new SWEKGroup("Test", ""), "test", "Test",
                new SWEK.Source("test", List.of(), null, Map.of()), "test", List.of(), false);
        Method publish = SWEKSession.class.getDeclaredMethod("replaceEvents", EventBatch.class);
        publish.setAccessible(true);
        SWEKLayer layer = new SWEKLayer(new JSONObject());
        layer.setEnabled(true);
        SolarEvent first = EventCacheTest.event(supplier, 1, 100, 200);
        SolarEvent second = EventCacheTest.event(supplier, 2, 150, 300);
        SolarEvent third = EventCacheTest.event(supplier, 3, 400, 500);
        List<SolarEvent.Link> links = List.of(new SolarEvent.Link(1, 2), new SolarEvent.Link(2, 3));
        publish.invoke(session, new EventBatch(1, List.of(first, second, third), links));
        check(layer, 150, first);
        session.highlight(relatedEvents(activeEvents(layer, 150).getFirst()));
        if (!session.isHighlighted(relatedEvents(activeEvents(layer, 150).getFirst())))
            throw new AssertionError("highlight remains live for the selected events");
        session.highlight(null);
        checkTimelineHover(supplier);
        checkTimelineUpdates(layer);
        check(layer, 200, first);
        check(layer, 201, second);
        check(layer, 300, second);
        check(layer, 301, null);
        check(layer, 400, third);
        check(layer, 150, first);
        SolarEvent refreshed = EventCacheTest.event(supplier, 1, 100, 200);
        publish.invoke(session, new EventBatch(2, List.of(refreshed), links));
        check(layer, 150, second); // Refreshed observation moves to the end of insertion order.
        check(layer, 100, refreshed);
        layer.timeRangeChanged(100, 500);
        check(layer, 100, refreshed);
        layer.setEnabled(false);
        SolarEvent replacement = EventCacheTest.event(supplier, 1, 100, 200);
        publish.invoke(session, new EventBatch(3, List.of(replacement), links));
        layer.setEnabled(true);
        check(layer, 100, replacement);
        Method remove = SWEKSession.class.getDeclaredMethod("removeSupplier", SWEKSupplier.class);
        remove.setAccessible(true);
        remove.invoke(session, supplier);
        check(layer, 100, null);
        layer.setEnabled(false);
    }

    private static void checkTimelineUpdates(SWEKLayer layer) {
        class Updates implements DrawController.Listener {
            int immediate;
            int background;

            @Override public void drawRequest() { immediate++; }
            @Override public void dataChanged() { background++; }
        }
        Updates updates = new Updates();
        DrawController.addDrawListener(updates);
        try {
            layer.setEnabled(false);
            check(updates.immediate == 1, "Disabling Events waited for a background redraw");
            layer.setEnabled(true);
            check(updates.immediate == 2, "Enabling Events waited for a background redraw");
            EventTimelineLayer.INSTANCE.cacheUpdated();
            check(updates.immediate == 2 && updates.background == 1, "Event cache updates bypassed coalescing");
        } finally {
            DrawController.removeDrawListener(updates);
        }
    }

    private static void checkTimelineHover(SWEKSupplier supplier) throws Exception {
        long start = 1_700_000_000_000L;
        RelatedEvents group = new RelatedEvents(EventCacheTest.event(supplier, 42, start, start + 300));
        EventTimelineLayer events = EventTimelineLayer.INSTANCE;
        Field visible = EventTimelineLayer.class.getDeclaredField("visibleEvents");
        visible.setAccessible(true);
        visible.set(events, List.of(group));
        try {
            events.prepare(new Rect(50, 20, 600, 160), new TimeAxis(start, start + 60_000), false, 0, 0);
            check(events.highlightChanged(51, 26), "Entering an event should enlarge its icon");
            check(!events.highlightChanged(52, 26), "Moving inside an event invalidated the base");
            check(events.clearHighlight(), "Leaving an event should restore its icon");
        } finally {
            visible.set(events, List.of());
            events.clearHighlight();
        }
    }

    private static void check(SWEKLayer layer, long time, SolarEvent expected) throws Exception {
        List<?> active = activeEvents(layer, time);
        if (expected == null) {
            if (!active.isEmpty()) throw new AssertionError("unexpected active event at " + time);
            return;
        }
        if (active.size() != 1) throw new AssertionError("group count");
        Object item = active.getFirst();
        SolarEvent actual = (SolarEvent) component(item, "event");
        if (relatedEvents(item) != session.getRelatedEvents(expected.getUniqueID())) throw new AssertionError("group identity");
        if (actual != expected) throw new AssertionError("selection at " + time);
    }

    private static void checkLabels() {
        SWEKSupplier supplier = new SWEKSupplier(new SWEKGroup("Test", ""), "test", "Test",
                new SWEK.Source("test", List.of(), null, Map.of()), "test", List.of(), false);
        EventMetadata.Builder metadata = new EventMetadata.Builder(supplier, true);
        metadata.add("event_title", "Title", "Excluded title", true);
        metadata.add("event_description", "Description", "Excluded description", true);
        metadata.add("link", "Link", "https://example.com/event", true);
        metadata.add("speed", "Speed", "679.9", true);
        metadata.add("text", "Text", "https:// is not a valid URL", true);
        metadata.add("hidden", "Hidden", "Hidden detail", false);
        SolarEvent event = new SolarEvent(supplier, 1, 0, 1, null, SolarEvent.CMEParameters.DEFAULT, metadata.build());
        metadata.add("later", "Later", "Not in the built event", true);
        List<String> expected = List.of("Speed : 6.799E2", "Text : https:// is not a valid URL");
        check(event.visibleParameterLines().equals(expected), "hover labels preserve order, formatting and exclusions");
        check(event.getAllEventParameters().length == 6 && event.getVisibleEventParameters().length == 5, "detail lists retain URLs and hidden metadata");
        EventParameter link = event.getVisibleEventParameters()[2];
        check(link.isUrl(), "URL classification");
        check("https://example.com/event".equals(link.getLink()), "URL values link to themselves");
        EventParameter region = new EventParameter("ar_noaanum", "Region", "13664");
        check(region.getLink() != null && region.getLink().contains("NOAA%2013664") && !region.isUrl(), "generated region links remain distinct from URL values");
    }

    public static void checkPropagation(SolarEvent event) throws Exception {
        Method cactusDistance = SWEKLayer.class.getDeclaredMethod("cactusDistance", SolarEvent.class, long.class);
        cactusDistance.setAccessible(true);
        check(Double.isFinite((double) cactusDistance.invoke(null, event, event.end)), "finite CME propagation distance");
    }

    private static List<?> activeEvents(SWEKLayer layer, long time) throws Exception {
        Method activeEvents = SWEKLayer.class.getDeclaredMethod("activeEvents", long.class);
        activeEvents.setAccessible(true);
        return (List<?>) activeEvents.invoke(layer, time);
    }

    private static RelatedEvents relatedEvents(Object active) throws Exception {
        return (RelatedEvents) component(active, "relatedEvents");
    }

    private static Object component(Object record, String name) throws Exception {
        Method accessor = record.getClass().getDeclaredMethod(name);
        accessor.setAccessible(true);
        return accessor.invoke(record);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
