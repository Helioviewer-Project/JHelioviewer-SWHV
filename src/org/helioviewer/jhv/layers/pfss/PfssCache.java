package org.helioviewer.jhv.layers.pfss;

import java.net.URI;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.thread.Task;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

public final class PfssCache {

    private final TreeMap<Long, URI> map = new TreeMap<>();
    private final Cache<URI, PfssLoader.Data> cache = Caffeine.newBuilder().softValues().build();
    private final Set<URI> inFlight = new HashSet<>();
    private int downloads;

    public void submitList(long start, long end) {
        downloads++;
        Task.submitBackground(new PfssLoader.ListLoader(start, end, map::putAll), result -> {
            getNearestData(start);
            downloads--;
        }, t -> {
            downloads--;
            Log.error(t);
        });
    }

    public boolean isDownloading() {
        return downloads != 0;
    }

    private PfssLoader.Data get(long time, URI uri) {
        PfssLoader.Data ret = cache.getIfPresent(uri);
        if (ret == null && inFlight.add(uri)) {
            downloads++;
            Task.submitBackground(new PfssLoader.DataLoader(time, uri), data -> {
                cache.put(uri, data);
                inFlight.remove(uri);
                downloads--;
                DisplayController.display();
            }, t -> {
                inFlight.remove(uri);
                map.remove(time, uri);
                downloads--;
                Log.error(t);
            });
        }
        return ret;
    }

    @Nullable
    public PfssLoader.Data getNearestData(long time) {
        Map.Entry<Long, URI> nearest = map.ceilingEntry(time);
        Map.Entry<Long, URI> floor = map.floorEntry(time);
        if (floor != null && (nearest == null || time - floor.getKey() < nearest.getKey() - time))
            nearest = floor;
        return nearest == null ? null : get(nearest.getKey(), nearest.getValue());
    }

}
