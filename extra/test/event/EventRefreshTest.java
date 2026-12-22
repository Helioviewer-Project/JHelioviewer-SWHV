package org.helioviewer.jhv.event;

import java.awt.EventQueue;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.io.JSONUtils;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.Interval;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONException;
import org.json.JSONObject;

// Events reported while the program is open appear after the hourly refresh, or after the daily one if they are older.
public final class EventRefreshTest {
    private static final long MINUTE = TimeUtils.MINUTE_IN_MILLIS, HOUR = 60 * MINUTE, DAY = TimeUtils.DAY_IN_MILLIS;

    private static final class Server extends SWEKHandler {
        final List<RemoteEvent> events = new CopyOnWriteArrayList<>();
        final List<Interval> requests = new CopyOnWriteArrayList<>();
        final AtomicInteger replies = new AtomicInteger();
        volatile CountDownLatch gate = new CountDownLatch(0);

        void report(String uid, long start) throws Exception {
            report(uid, start, 1);
        }

        void report(String uid, long start, long duration) throws Exception {
            events.add(new RemoteEvent(JSONUtils.compressJSON(new JSONObject().put("event_title", uid)), start, start + duration, start, uid, Map.of()));
        }

        @Override
        protected RemotePage fetchPage(SWEKSupplier supplier, long start, long end, int page, Map<String, SWEK.NumericType> indexedParameters) throws Exception {
            CountDownLatch release = gate;
            List<RemoteEvent> found = new ArrayList<>(events);
            found.removeIf(event -> event.start() > end || event.end() < start);
            requests.add(new Interval(start, end));
            check(release.await(5, TimeUnit.SECONDS), "server released");
            replies.incrementAndGet();
            return new RemotePage(false, found, List.of());
        }

        @Override
        public SolarEvent parseEventJSON(JSONObject json, SWEKSupplier supplier, int id, long start, long end, boolean full) throws JSONException {
            return EventCacheTest.event(supplier, id, start, end);
        }
    }

    private static final Server server = new Server(), other = new Server();
    private static final SWEKSupplier supplier = supplier("refresh", server), otherSupplier = supplier("other", other);
    private static SWEKSession session;

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Files.createDirectories(Path.of(Directories.CACHE.getPath()));
        session = new SWEKSession(new SWEKCatalog(0, List.of(supplier, otherSupplier), List.of()));
        // The first hour starts when the session is created.
        Field lastRefresh = SWEKSession.class.getDeclaredField("lastRefresh");
        lastRefresh.setAccessible(true);
        Field pool = SWEKSession.class.getDeclaredField("downloadPool");
        pool.setAccessible(true);
        ThreadPoolExecutor downloadPool = (ThreadPoolExecutor) pool.get(null);
        long opened = lastRefresh.getLong(session), start = opened - 20 * DAY, end = opened + 3 * HOUR;

        EventQueue.invokeAndWait(() -> session.setSupplierActive(supplier, true));
        check(load(start, end) == 0 && !server.requests.isEmpty(), "first request finds no events");

        // A view into the future asks once, and only until a day after the last refresh.
        long future = opened + 3 * DAY;
        load(start, future);
        check(server.requests.stream().allMatch(request -> request.end() <= opened + DAY), "no requests far into the future");
        server.requests.clear();
        check(load(start, future) == 0 && server.requests.isEmpty(), "future is asked for once");

        server.report("late", opened - DAY);
        server.report("new", opened + 30 * MINUTE);
        server.requests.clear();
        expire(opened + 59 * MINUTE);
        check(load(start, end) == 0 && server.requests.isEmpty(), "no refresh within the hour");

        expire(opened + HOUR);
        check(load(start, end) == 2, "refresh shows events reported since the first request");
        checkRequests(opened - 2 * DAY);

        server.report("next", opened + 70 * MINUTE);
        server.requests.clear();
        expire(opened + 2 * HOUR - 1);
        check(load(start, end) == 2 && server.requests.isEmpty(), "no second refresh within the hour");

        // The stored periods of a supplier that is switched off are refreshed too.
        EventQueue.invokeAndWait(() -> session.setSupplierActive(supplier, false));
        expire(opened + 2 * HOUR);
        EventQueue.invokeAndWait(() -> session.setSupplierActive(supplier, true));
        check(load(start, end) == 3, "refresh while switched off");

        // A refresh restarts running downloads, also when no view asks and the new downloads have to wait for a thread.
        long during = opened + 150 * MINUTE;
        server.gate = new CountDownLatch(1);
        server.requests.clear();
        expire(opened + 3 * HOUR);
        EventQueue.invokeAndWait(() -> session.requestForInterval(start, end));
        await(() -> server.requests.stream().anyMatch(request -> request.end() > during) && server.requests.size() == 2, "downloads start");
        other.gate = new CountDownLatch(1);
        EventQueue.invokeAndWait(() -> {
            session.setSupplierActive(otherSupplier, true);
            session.requestForInterval(start, end);
        });
        await(() -> other.requests.size() == 6, "all threads are busy");
        server.report("during", during);
        server.replies.set(0);
        expire(opened + 4 * HOUR);
        server.gate.countDown();
        await(() -> server.replies.get() >= 2, "older replies arrive");
        other.gate.countDown();
        check(awaitEvents(start, end) == 4, "refresh during downloads");
        server.requests.clear();
        check(load(start, end) == 4 && server.requests.isEmpty(), "restarted downloads are not asked for twice");
        EventQueue.invokeAndWait(() -> session.setSupplierActive(otherSupplier, false));

        // An older reply that arrives last does not undo a revised event.
        CountDownLatch older = new CountDownLatch(1);
        server.gate = older;
        server.requests.clear();
        expire(opened + 5 * HOUR);
        EventQueue.invokeAndWait(() -> session.requestForInterval(start, end));
        await(() -> server.requests.size() == 2, "older downloads start");
        server.events.removeIf(event -> event.uid().equals("during"));
        server.report("during", during, 2);
        server.gate = new CountDownLatch(0);
        server.replies.set(0);
        expire(opened + 6 * HOUR);
        check(awaitEvents(start, end) == 4 && duration(during) == 2, "revised event is shown");
        int replies = server.replies.get();
        older.countDown();
        await(() -> server.replies.get() == replies + 2, "older replies arrive last");
        await(() -> downloadPool.getActiveCount() == 0, "older downloads finish");
        check(load(start, end) == 4 && duration(during) == 2, "revised event stays");
        SolarEvent stored = EventDatabaseTest.database(session).loadEvents(during, during, supplier, List.of()).events().getFirst();
        check(stored.end - stored.start == 2, "revised event stays in the database");

        // Once a day, the refresh covers the last two weeks.
        server.report("old", opened - 14 * DAY + MINUTE);
        server.requests.clear();
        long beforeDaily = opened + DAY - 1, daily = beforeDaily + HOUR;
        expire(beforeDaily);
        check(load(start, end) == 4, "hourly refresh leaves out older events");
        checkRequests(opened + 6 * HOUR - 2 * DAY);
        server.requests.clear();
        expire(daily);
        check(load(start, end) == 5, "daily refresh shows older events");
        checkRequests(opened - 14 * DAY);
        server.requests.clear();
        expire(daily + HOUR);
        load(start, end);
        checkRequests(daily - 2 * DAY);

        // After a long pause, the refresh goes back to the previous daily one.
        server.report("pause", daily - 14 * DAY + MINUTE);
        server.requests.clear();
        expire(opened + 5 * DAY);
        check(load(start, end) == 6, "refresh after a long pause");
        checkRequests(daily - 14 * DAY);

        // An ordinary request refreshes when the last refresh was an hour ago.
        server.report("request", opened + 175 * MINUTE);
        lastRefresh.setLong(session, opened - HOUR);
        check(load(start, end) == 7, "request refreshes");
        EventQueue.invokeAndWait(() -> session.setSupplierActive(supplier, false));

        System.out.println("EventRefreshTest passed");
    }

    private static void checkRequests(long earliest) {
        check(!server.requests.isEmpty(), "refresh asks the server");
        for (Interval request : server.requests)
            check(request.start() >= earliest, "refresh asks only for recent days");
    }

    private static void expire(long now) throws Exception {
        EventQueue.invokeAndWait(() -> session.expireRecentRequests(now));
    }

    private static int load(long start, long end) throws Exception {
        EventQueue.invokeAndWait(() -> session.requestForInterval(start, end));
        return awaitEvents(start, end);
    }

    private static int awaitEvents(long start, long end) throws Exception {
        int[] count = {0};
        boolean[] busy = {true};
        await(() -> {
            EventQueue.invokeAndWait(() -> {
                busy[0] = session.isGroupBusy(supplier.group());
                count[0] = session.getEvents(start, end).size();
            });
            return !busy[0];
        }, "request finishes");
        return count[0];
    }

    private static long duration(long time) throws Exception {
        long[] duration = {0};
        EventQueue.invokeAndWait(() -> {
            RelatedEvents events = session.getEvents(time, time).getFirst();
            duration[0] = events.getEnd() - events.getStart();
        });
        return duration[0];
    }

    private static void await(Callable<Boolean> condition, String message) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.call()) {
            check(System.nanoTime() < deadline, message);
            Thread.sleep(5);
        }
    }

    private static SWEKSupplier supplier(String name, Server handler) {
        return new SWEKSupplier(new SWEKGroup(name, ""), name, name, new SWEK.Source(name, List.of(), handler, Map.of()), name, List.of(), false);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
