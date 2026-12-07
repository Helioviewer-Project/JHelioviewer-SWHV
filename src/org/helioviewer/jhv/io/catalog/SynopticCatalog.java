package org.helioviewer.jhv.io.catalog;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nullable;

import org.helioviewer.jhv.io.SynopticClient;

public final class SynopticCatalog extends CatalogModel<SynopticClient.SynopticMap> {

    public interface Archive {
        void search(Consumer<List<SynopticClient.SynopticMap>> onResult, Consumer<Throwable> onFailure, SynopticClient.Channel channel, String mapType, long start, long end);
        void load(List<SynopticClient.SynopticMap> items);
    }

    private static final List<String> CHANNELS = channels();
    private static final List<String> MAP_TYPES = List.of(SynopticClient.MAP_TYPES);

    private static List<String> channels() {
        List<String> labels = new ArrayList<>(SynopticClient.CHANNELS.length);
        for (SynopticClient.Channel channel : SynopticClient.CHANNELS)
            labels.add(channel.label());
        return List.copyOf(labels);
    }

    @Nullable
    private static SynopticCatalog instance;

    public static SynopticCatalog instance() {
        if (instance == null)
            instance = new SynopticCatalog(new Archive() {
                public void search(Consumer<List<SynopticClient.SynopticMap>> onResult, Consumer<Throwable> onFailure, SynopticClient.Channel channel, String mapType, long start, long end) {
                    SynopticClient.submitSearch(onResult, onFailure, channel, mapType, start, end);
                }
                public void load(List<SynopticClient.SynopticMap> items) { SynopticClient.submitLoad(items); }
            });
        return instance;
    }

    private final Archive archive;
    private int channel;
    private int mapType;

    public SynopticCatalog(Archive _archive) {
        archive = _archive;
    }

    @Override
    public List<Query> queries() {
        return List.of(new Query("Channel", CHANNELS, channel, true), new Query("Map type", MAP_TYPES, mapType, true));
    }

    @Override
    public void choose(int row, int index) {
        if (row == 0 && index >= 0 && index < CHANNELS.size())
            channel = index;
        else if (row == 1 && index >= 0 && index < MAP_TYPES.size())
            mapType = index;
        else
            return;
        scheduleSearch();
    }

    @Override
    protected boolean startSearch(Consumer<List<SynopticClient.SynopticMap>> onResult, Consumer<Throwable> onFailure) {
        archive.search(onResult, onFailure, SynopticClient.CHANNELS[channel], MAP_TYPES.get(mapType), times.start(), times.end());
        return true;
    }

    @Override
    protected void load(List<SynopticClient.SynopticMap> items) { archive.load(items); }

    @Override
    public void show() {
        scheduleSearch();
        super.show();
    }

}
