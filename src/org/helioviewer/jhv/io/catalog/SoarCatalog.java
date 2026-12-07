package org.helioviewer.jhv.io.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.io.SoarClient;

public final class SoarCatalog extends CatalogModel<SoarClient.DataItem> {

    public interface Archive {
        void soops(Consumer<List<String>> onResult);
        void time(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure, List<String> descriptors, String level, long start, long end);
        void soop(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure, List<String> descriptors, String level, String soop);
        void load(List<SoarClient.DataItem> items);
    }

    private static final double MAX_SIZE = 2;
    private static final List<String> DATASETS = List.copyOf(SoarClient.DATASETS.keySet());
    private static final List<String> SEARCH_BY = List.of("Time", "SOOP");

    @Nullable
    private static SoarCatalog instance;

    public static SoarCatalog instance() {
        if (instance == null)
            instance = new SoarCatalog(new Archive() {
                public void soops(Consumer<List<String>> onResult) { SoarClient.submitGetSoops(onResult); }
                public void time(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure, List<String> descriptors, String level, long start, long end) {
                    SoarClient.submitSearchTime(onResult, onFailure, descriptors, level, start, end);
                }
                public void soop(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure, List<String> descriptors, String level, String soop) {
                    SoarClient.submitSearchSoop(onResult, onFailure, descriptors, level, soop);
                }
                public void load(List<SoarClient.DataItem> items) { SoarClient.submitLoad(items); }
            });
        return instance;
    }

    private final Archive archive;
    private int dataset;
    private int level = List.of(SoarClient.LEVELS).indexOf("L2");
    private boolean bySoop;
    private List<String> soops = List.of();
    private int soop = -1;
    private boolean soopsDownloaded;

    public SoarCatalog(Archive _archive) {
        archive = _archive;
    }

    @Override
    public List<Query> queries() {
        return List.of(new Query("Dataset", DATASETS, dataset, true),
                new Query("Level", List.of(SoarClient.LEVELS), level, true),
                new Query("Search by", SEARCH_BY, bySoop ? 1 : 0, true),
                new Query("SOOP", soops, soop, bySoop));
    }

    @Override
    public void choose(int row, int index) {
        switch (row) {
            case 0 -> { if (index >= 0 && index < DATASETS.size()) dataset = index; else return; }
            case 1 -> { if (index >= 0 && index < SoarClient.LEVELS.length) level = index; else return; }
            case 2 -> {
                bySoop = index == 1;
                if (bySoop && !soopsDownloaded)
                    archive.soops(this::setSoops);
            }
            case 3 -> { if (index >= 0 && index < soops.size()) soop = index; else return; }
            default -> { return; }
        }
        scheduleSearch();
    }

    @Override public boolean timeEnabled() { return !bySoop; }

    @Override
    protected boolean startSearch(Consumer<List<SoarClient.DataItem>> onResult, Consumer<Throwable> onFailure) {
        List<String> descriptors = SoarClient.DATASETS.get(DATASETS.get(dataset));
        String levelName = SoarClient.LEVELS[level];
        if (!bySoop) {
            archive.time(onResult, onFailure, descriptors, levelName, times.start(), times.end());
            return true;
        }
        if (soop >= 0) {
            archive.soop(onResult, onFailure, descriptors, levelName, soops.get(soop));
            return true;
        }
        return false;
    }

    private static double total(List<SoarClient.DataItem> items) {
        long bytes = 0;
        for (SoarClient.DataItem item : items)
            bytes += item.size();
        return bytes / (1024. * 1024. * 1024.);
    }

    @Nullable
    @Override
    protected String refuse(List<SoarClient.DataItem> selected) {
        double size = total(selected);
        return size > MAX_SIZE ? String.format("Select at most %.1fGiB (%.1fGiB selected)", MAX_SIZE, size) : null;
    }

    @Override
    protected String describe(List<SoarClient.DataItem> selected) { return String.format(" (%.1fGiB)", total(selected)); }

    @Override
    protected void load(List<SoarClient.DataItem> items) { archive.load(items); }

    @Override
    public void show() {
        scheduleSearch();
        super.show();
    }

    // JComboBox with the first SOOP selected fires its action listener.
    private void setSoops(List<String> found) {
        soops = new ArrayList<>(found);
        soopsDownloaded = true;
        if (!soops.isEmpty()) {
            soop = 0;
            if (bySoop)
                scheduleSearch();
            else
                changed();
        } else
            changed();
    }

}
