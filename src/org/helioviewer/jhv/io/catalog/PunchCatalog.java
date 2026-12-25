package org.helioviewer.jhv.io.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.state.Load;
import org.helioviewer.jhv.io.PunchClient;
import org.helioviewer.jhv.time.TimeUtils;

public final class PunchCatalog extends CatalogModel<PunchClient.DataItem> {

    public interface Archive {
        void products(Consumer<List<String>> onResult, Consumer<Throwable> onFailure, String level);
        void coverage(LongConsumer onResult, Consumer<Throwable> onFailure, String level, String product);
        void search(Consumer<List<PunchClient.DataItem>> onResult, Consumer<Throwable> onFailure, String level, String product, long start, long end, long cadence);
        void load(List<PunchClient.DataItem> items);
    }

    private static final List<String> CADENCES = cadences();

    private static List<String> cadences() {
        List<String> labels = new ArrayList<>(PunchClient.CADENCES.length);
        for (PunchClient.Cadence cadence : PunchClient.CADENCES)
            labels.add(cadence.label());
        return List.copyOf(labels);
    }

    @Nullable
    private static PunchCatalog instance;

    public static PunchCatalog instance() {
        if (instance == null)
            instance = new PunchCatalog(new Archive() {
                public void products(Consumer<List<String>> onResult, Consumer<Throwable> onFailure, String level) { PunchClient.submitGetProducts(onResult, onFailure, level); }
                public void coverage(LongConsumer onResult, Consumer<Throwable> onFailure, String level, String product) { PunchClient.submitGetCoverage(onResult, onFailure, level, product); }
                public void search(Consumer<List<PunchClient.DataItem>> onResult, Consumer<Throwable> onFailure, String level, String product, long start, long end, long cadence) {
                    PunchClient.submitSearchTime(onResult, onFailure, level, product, start, end, cadence);
                }
                public void load(List<PunchClient.DataItem> items) { Load.image(items.stream().map(PunchClient.DataItem::uri).toList()); }
            });
        return instance;
    }

    private final Archive archive;
    private int level;
    private List<String> products = List.of();
    private int product = -1;
    private int cadence;
    private int productsRequest;
    private int coverageRequest;
    private boolean productsDownloaded;
    private boolean rangeUserChanged; // true once the user has explicitly set a range
    private boolean settingCoverage;
    private long latestDay;

    public PunchCatalog(Archive _archive) {
        archive = _archive;
    }

    @Override
    public List<Query> queries() {
        List<String> productItems = new ArrayList<>(products.size());
        for (String name : products)
            productItems.add(PunchClient.productInfo(name));
        return List.of(new Query("Level", List.of(PunchClient.LEVELS), level, true),
                new Query("Product", productItems, product, true),
                new Query("Cadence", CADENCES, cadence, true));
    }

    @Override
    public void choose(int row, int index) {
        switch (row) {
            case 0 -> {
                if (index >= 0 && index < PunchClient.LEVELS.length) {
                    level = index;
                    loadProducts();
                }
            }
            case 1 -> {
                if (index >= 0 && index < products.size()) {
                    product = index;
                    loadCoverage();
                }
            }
            case 2 -> {
                if (index >= 0 && index < CADENCES.size()) {
                    cadence = index;
                    scheduleSearch();
                }
            }
            default -> {}
        }
    }

    @Override
    protected boolean startSearch(Consumer<List<PunchClient.DataItem>> onResult, Consumer<Throwable> onFailure) {
        if (product < 0)
            return false;
        archive.search(onResult, onFailure, PunchClient.LEVELS[level], products.get(product), times.start(), times.end(), PunchClient.CADENCES[cadence].milli());
        return true;
    }

    @Nullable
    @Override
    protected String refuse(List<PunchClient.DataItem> selected) {
        return selected.size() > PunchClient.MAX_FILES ? "Select at most " + PunchClient.MAX_FILES + " files, or choose a sparser cadence" : null;
    }

    @Nullable
    @Override
    protected Question confirm(List<PunchClient.DataItem> selected) {
        return selected.size() > PunchClient.CONFIRM_FILES ? new Question("Large PUNCH download",
                String.format("This will download %d native-resolution FITS files (typically a few MB each).%nSeveral files may be fetched in parallel.%nProceed?", selected.size())) : null;
    }

    @Override
    protected void load(List<PunchClient.DataItem> items) { archive.load(items); }

    @Override
    protected String nothingFound() {
        return latestDay == 0 ? "Nothing found" : "Nothing found; the latest day available is " + TimeUtils.formatDate(latestDay);
    }

    // Any explicit edit to the time fields counts as user-set, so the next coverage probe keeps it.
    @Override
    protected void timeChanged() {
        if (!settingCoverage)
            rangeUserChanged = true;
        super.timeChanged();
    }

    @Override
    public void show() {
        if (!productsDownloaded)
            loadProducts();
        changed();
    }

    // PUNCH continues its coverage search and keeps the selection across opens.
    @Override public void dismissed() {}

    private void loadProducts() {
        coverageRequest++;
        int request = ++productsRequest;
        productsDownloaded = false;
        latestDay = 0;
        products = List.of();
        product = -1;
        clearResults();
        setStatus("Checking products…");
        archive.products(found -> setProducts(request, found), t -> {
            if (request == productsRequest)
                setStatus("Listing failed: " + t.getMessage());
        }, PunchClient.LEVELS[level]);
    }

    private void setProducts(int request, List<String> found) {
        if (request != productsRequest)
            return;
        products = List.copyOf(found);
        product = products.contains("CAM") ? products.indexOf("CAM") : products.isEmpty() ? -1 : 0;
        productsDownloaded = true; // mark loaded only after successful callback
        loadCoverage();
    }

    private void loadCoverage() {
        int request = ++coverageRequest;
        latestDay = 0;
        if (product >= 0) {
            if (rangeUserChanged)
                scheduleSearch();
            else {
                clearResults();
                setStatus("Checking archive coverage…");
            }
            archive.coverage(latest -> setCoverage(request, latest), t -> {
                if (request == coverageRequest && !rangeUserChanged) // else the search has the status
                    setStatus("Listing failed: " + t.getMessage());
            }, PunchClient.LEVELS[level], products.get(product));
        } else {
            clearResults();
            setStatus("No products at this level");
        }
    }

    private void setCoverage(int request, long latestDayMilli) {
        if (request != coverageRequest)
            return;
        latestDay = latestDayMilli;
        if (latestDayMilli == 0)
            setStatus("No data for this product");
        else if (!rangeUserChanged) {
            // Default to the latest archived day; this is not a user edit.
            settingCoverage = true;
            try {
                times.setTime(latestDayMilli, latestDayMilli + TimeUtils.DAY_IN_MILLIS - 1);
            } finally {
                settingCoverage = false;
            }
        }
    }

}
