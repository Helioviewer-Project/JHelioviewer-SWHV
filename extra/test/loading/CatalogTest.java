package org.helioviewer.jhv.io.catalog;

import java.lang.reflect.Field;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

import org.helioviewer.jhv.io.PunchClient;
import org.helioviewer.jhv.io.SoarClient;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.thread.UiTimer;
import org.helioviewer.jhv.time.TimeUtils;

// The archive searches against archives that answer late, out of order or not at all.
// This thread is the UI thread, and replies when a check says so.
public final class CatalogTest {

    private static final LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
    private static final long DAY = TimeUtils.parse("2026-04-25T00:00:00");

    public static void main(String[] args) throws Exception {
        Thread owner = Thread.currentThread();
        UiThread.install(new UiThread.Impl() {
            @Override
            public void post(Runnable task) {
                queue.add(task);
            }

            @Override
            public boolean isUiThread() {
                return Thread.currentThread() == owner;
            }
        });
        checkPunchReplies();
        checkPunchRange();
        checkPunchFailures();
        checkPunchDownload();
        System.out.println("PASS: PUNCH products, coverage, late replies, range, failures and download limits");
        checkSoarSearch();
        checkSoarSoops();
        System.out.println("PASS: SOAR searches, failure, size limit and SOOP lists");
        System.exit(0); // the timer thread
    }

    private static void checkPunchReplies() throws Exception {
        PunchArchive archive = new PunchArchive();
        PunchCatalog catalog = quick(new PunchCatalog(archive));
        catalog.show();
        check(archive.products.size() == 1 && "Checking products…".equals(catalog.status()), "First show: " + catalog.status());

        // The answer for the first level arrives after the user has chosen another.
        catalog.choose(0, 2);
        archive.products.get(1).accept(List.of("CTM", "CAM"));
        archive.products.get(0).accept(List.of("PTM"));
        CatalogModel.Query products = catalog.queries().get(1);
        check(products.items().size() == 2 && products.items().get(products.index()).startsWith("CAM"), "Products: " + products);

        // Nothing is searched before the archive has said which day it has.
        checkNoSearch(archive.searches);
        archive.coverage.getFirst().accept(DAY);
        PunchSearch search = next(archive.searches);
        check(search.level.equals("2") && search.product.equals("CAM"), "Searched " + search);
        check(search.start == DAY && search.end >= DAY + TimeUtils.DAY_IN_MILLIS - 1000 && search.end < DAY + TimeUtils.DAY_IN_MILLIS, "Default range: " + search);

        // Coverage and results of a product no longer chosen are dropped.
        catalog.choose(1, 0);
        search.onResult.accept(punchItems(3));
        check(catalog.results().isEmpty() && !catalog.canAdd(), "Stale results shown");
        catalog.choose(1, 1);
        archive.coverage.get(2).accept(DAY);
        archive.coverage.get(1).accept(DAY - 9 * TimeUtils.DAY_IN_MILLIS);
        check(catalog.times().start() == DAY, "Stale coverage changed the range");

        archive.searches.clear();
        catalog.choose(2, 1);
        search = next(archive.searches);
        check(search.cadence == 10 * TimeUtils.MINUTE_IN_MILLIS, "Cadence: " + search.cadence);
        catalog.choose(2, 2);
        catalog.choose(2, 3);
        PunchSearch last = next(archive.searches);
        checkNoSearch(archive.searches);
        last.onResult.accept(punchItems(2));
        search.onResult.accept(punchItems(5));
        search.onFailure.accept(new Exception("late"));
        check(catalog.results().size() == 2 && "2 found, all selected".equals(catalog.status()), "Late reply won: " + catalog.status());

        catalog.choose(2, 0);
        next(archive.searches).onResult.accept(List.of());
        check(catalog.status().equals("Nothing found; the latest day available is 2026-04-25"), catalog.status());
        catalog.choose(2, 1);
        next(archive.searches).onFailure.accept(new Exception("no route"));
        check(catalog.status().equals("Search failed: no route") && !catalog.canAdd(), catalog.status());

        catalog.choose(0, 4);
        archive.products.getLast().accept(List.of());
        check("No products at this level".equals(catalog.status()), catalog.status());
        checkNoSearch(archive.searches);
    }

    private static void checkPunchRange() throws Exception {
        PunchArchive archive = new PunchArchive();
        PunchCatalog catalog = quick(new PunchCatalog(archive));
        catalog.show();
        long start = DAY - 30 * TimeUtils.DAY_IN_MILLIS, end = start + TimeUtils.DAY_IN_MILLIS;
        catalog.times().setTime(start, end); // the user's own range outlives the coverage answer
        archive.products.getFirst().accept(List.of("PTM"));
        archive.coverage.getFirst().accept(DAY);
        PunchSearch search = next(archive.searches);
        check(search.start == start && search.end == end && search.product.equals("PTM"), "User range: " + search);
        checkNoSearch(archive.searches);
        archive = new PunchArchive();
        catalog = quick(new PunchCatalog(archive));
        catalog.show();
        archive.products.getFirst().accept(List.of("PTM"));
        archive.coverage.getFirst().accept(0);
        check("No data for this product".equals(catalog.status()), catalog.status());
        checkNoSearch(archive.searches);
    }

    private static void checkPunchFailures() throws Exception {
        PunchArchive archive = new PunchArchive();
        PunchCatalog catalog = quick(new PunchCatalog(archive));
        catalog.show();
        catalog.choose(0, 2);
        archive.failures.getFirst().accept(new Exception("late"));
        check("Checking products…".equals(catalog.status()), "Late failure shown: " + catalog.status());
        archive.failures.getLast().accept(new Exception("no route"));
        check("Listing failed: no route".equals(catalog.status()), catalog.status());

        catalog.show(); // tries again
        check(archive.products.size() == 3, "Products not requested again");
        archive.products.getLast().accept(List.of("PTM"));
        archive.failures.getLast().accept(new Exception("no route"));
        check("Listing failed: no route".equals(catalog.status()), catalog.status());

        // The user can still search a range, and its results stay.
        catalog.times().setTime(DAY, DAY + TimeUtils.DAY_IN_MILLIS);
        next(archive.searches).onResult.accept(punchItems(2));
        archive.failures.getLast().accept(new Exception("late"));
        check("2 found, all selected".equals(catalog.status()), catalog.status());
    }

    private static void checkPunchDownload() throws Exception {
        PunchArchive archive = new PunchArchive();
        PunchCatalog catalog = quick(new PunchCatalog(archive));
        View view = new View();
        catalog.attach(view);
        catalog.show();
        archive.products.getFirst().accept(List.of("PTM"));
        archive.coverage.getFirst().accept(DAY);
        next(archive.searches).onResult.accept(punchItems(PunchClient.MAX_FILES + 1));
        check(!catalog.canAdd() && catalog.status().startsWith("Select at most 5000 files"), catalog.status());
        catalog.add();
        check(archive.loaded.isEmpty() && view.question == null, "Refused selection loaded");

        catalog.setSelectedIndices(range(PunchClient.CONFIRM_FILES + 1));
        catalog.add();
        check(archive.loaded.isEmpty() && view.question != null && view.question.text().contains("201") && !view.hidden, "No question before a large download");
        view.ok.run();
        check(archive.loaded.size() == 201 && view.hidden, "Confirmed download: " + archive.loaded.size());

        archive.loaded.clear();
        view.question = null;
        catalog.setSelectedIndices(new int[]{4, 1, -1, 999_999});
        check("Add 2".equals(catalog.addText()) && catalog.status().equals("5001 found, 2 selected"), catalog.addText() + ", " + catalog.status());
        catalog.add();
        check(view.question == null && archive.loaded.equals(List.of(punchItem(1), punchItem(4))), "Loaded: " + archive.loaded);
    }

    private static void checkSoarSearch() throws Exception {
        SoarArchive archive = new SoarArchive();
        SoarCatalog catalog = quick(new SoarCatalog(archive));
        catalog.show();
        SoarSearch search = next(archive.searches);
        check(search.level.equals("L2") && search.soop == null && search.start == catalog.times().start() && search.end == catalog.times().end(), "Searched " + search);
        check(search.descriptors.equals(SoarClient.DATASETS.values().iterator().next()), "Descriptors: " + search.descriptors);
        long gib = 1024 * 1024 * 1024;
        search.onResult.accept(List.of(new SoarClient.DataItem("a", SoarClient.SoarFileFormat.FITS, gib), new SoarClient.DataItem("b", SoarClient.SoarFileFormat.CDF, gib + gib / 2)));
        check(!catalog.canAdd() && catalog.status().equals("Select at most 2.0GiB (2.5GiB selected)"), catalog.status());
        catalog.setSelectedIndices(new int[]{1});
        check(catalog.canAdd() && catalog.status().equals("2 found, 1 selected (1.5GiB)"), catalog.status());
        catalog.add();
        check(archive.loaded.size() == 1 && archive.loaded.getFirst().id().equals("b"), "Loaded: " + archive.loaded);

        // A dismissed dialog drops the search in flight.
        catalog.choose(1, 0);
        search = next(archive.searches);
        check(search.level.equals("L1"), "Level: " + search.level);
        catalog.dismissed();
        search.onResult.accept(List.of(new SoarClient.DataItem("c", SoarClient.SoarFileFormat.FITS, 1)));
        check(catalog.results().isEmpty(), "Results after dismissal");
    }

    private static void checkSoarSoops() throws Exception {
        SoarArchive archive = new SoarArchive();
        SoarCatalog catalog = quick(new SoarCatalog(archive));
        catalog.show();
        next(archive.searches);
        catalog.choose(2, 1);
        check(!catalog.timeEnabled() && archive.soops.size() == 1, "SOOP list not requested");
        checkNoSearch(archive.searches);
        archive.soops.getFirst().accept(List.of("R_FULL", "L_SMALL"));
        check("R_FULL".equals(next(archive.searches).soop), "First SOOP not searched");
        catalog.choose(3, 1);
        check("L_SMALL".equals(next(archive.searches).soop), "Chosen SOOP not searched");

        catalog = quick(new SoarCatalog(archive));
        catalog.show();
        next(archive.searches);
        catalog.choose(2, 1);
        catalog.dismissed();
        archive.soops.getLast().accept(List.of("R_FULL"));
        checkNoSearch(archive.searches);
        catalog.show();
        check("R_FULL".equals(next(archive.searches).soop), "Reopened dialog does not search");
    }

    private record PunchSearch(Consumer<List<PunchClient.DataItem>> onResult, Consumer<Throwable> onFailure, String level, String product, long start, long end, long cadence) {}

    private static final class PunchArchive implements PunchCatalog.Archive {
        final List<Consumer<List<String>>> products = new ArrayList<>();
        final List<LongConsumer> coverage = new ArrayList<>();
        final List<Consumer<Throwable>> failures = new ArrayList<>(); // of the products and the coverage
        final List<PunchSearch> searches = new ArrayList<>();
        final List<PunchClient.DataItem> loaded = new ArrayList<>();

        @Override
        public void products(Consumer<List<String>> onResult, Consumer<Throwable> onFailure, String level) {
            products.add(onResult);
            failures.add(onFailure);
        }

        @Override
        public void coverage(LongConsumer onResult, Consumer<Throwable> onFailure, String level, String product) {
            coverage.add(onResult);
            failures.add(onFailure);
        }

        @Override
        public void search(Consumer<List<PunchClient.DataItem>> onResult, Consumer<Throwable> onFailure, String level, String product, long start, long end, long cadence) {
            searches.add(new PunchSearch(onResult, onFailure, level, product, start, end, cadence));
        }

        @Override
        public void load(List<PunchClient.DataItem> items) {
            loaded.addAll(items);
        }
    }

    private record SoarSearch(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure, List<String> descriptors, String level, String soop, long start, long end) {}

    private static final class SoarArchive implements SoarCatalog.Archive {
        final List<Consumer<List<String>>> soops = new ArrayList<>();
        final List<SoarSearch> searches = new ArrayList<>();
        final List<SoarClient.DataItem> loaded = new ArrayList<>();

        @Override
        public void soops(Consumer<List<String>> onResult) {
            soops.add(onResult);
        }

        @Override
        public void time(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure, List<String> descriptors, String level, long start, long end) {
            searches.add(new SoarSearch(onResult, onFailure, descriptors, level, null, start, end));
        }

        @Override
        public void soop(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure, List<String> descriptors, String level, String soop) {
            searches.add(new SoarSearch(onResult, onFailure, descriptors, level, soop, 0, 0));
        }

        @Override
        public void load(List<SoarClient.DataItem> items) {
            loaded.addAll(items);
        }
    }

    private static final class View implements CatalogModel.View {
        CatalogModel.Question question;
        Runnable ok;
        boolean hidden;

        @Override
        public void changed() {}

        @Override
        public void selectionChanged() {}

        @Override
        public void hide() {
            hidden = true;
        }

        @Override
        public void confirm(CatalogModel.Question _question, Runnable _ok) {
            question = _question;
            ok = _ok;
        }
    }

    // Searches 20 ms after a change, rather than half a second.
    private static <T extends CatalogModel<?>> T quick(T catalog) throws Exception {
        Field timer = CatalogModel.class.getDeclaredField("searchTimer");
        timer.setAccessible(true);
        ((UiTimer) timer.get(catalog)).setDelay(20);
        return catalog;
    }

    // Runs the UI thread until the archive is searched.
    private static <T> T next(List<T> searches) throws Exception {
        while (searches.isEmpty()) {
            Runnable task = queue.poll(10, TimeUnit.SECONDS);
            check(task != null, "No search");
            task.run();
        }
        return searches.removeFirst();
    }

    private static void checkNoSearch(List<?> searches) throws Exception {
        for (Runnable task; (task = queue.poll(80, TimeUnit.MILLISECONDS)) != null;)
            task.run();
        check(searches.isEmpty(), "Unexpected search: " + searches);
    }

    private static int[] range(int count) {
        int[] indices = new int[count];
        for (int i = 0; i < count; i++)
            indices[i] = i;
        return indices;
    }

    private static List<PunchClient.DataItem> punchItems(int count) {
        List<PunchClient.DataItem> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++)
            items.add(punchItem(i));
        return items;
    }

    private static PunchClient.DataItem punchItem(int index) {
        return new PunchClient.DataItem("file" + index, URI.create("file:///file" + index), DAY + index);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
