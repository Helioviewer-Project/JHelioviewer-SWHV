package org.helioviewer.jhv.timelines.band;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

import org.helioviewer.jhv.time.TimeUtils;
import org.helioviewer.jhv.timelines.YAxis;

import org.json.JSONArray;
import org.json.JSONObject;

class BandCacheMinute implements BandCache {

    private static final long DAYS_PER_CHUNK = 8;
    private static final long MILLIS_PER_TICK = 60000;
    private static final long CHUNKED_SIZE = TimeUtils.DAY_IN_MILLIS / MILLIS_PER_TICK * DAYS_PER_CHUNK;
    private static final long MILLIS_PER_CHUNK = TimeUtils.DAY_IN_MILLIS * DAYS_PER_CHUNK;
    private static final int MAX_LEVEL = 12;
    private static final int FACTOR_STEP = 2;

    private final HashMap<Long, DataChunk> cacheMap = new HashMap<>();

    private static long date2key(long date) {
        return date / MILLIS_PER_CHUNK;
    }

    @Override
    public boolean hasData() {
        return !cacheMap.isEmpty();
    }

    @Override
    public void addToCache(YAxis yAxis, float[] values, long[] dates) {
        int len = values.length;
        boolean max = yAxis.preferMax();
        for (int i = 0; i < len; i++) {
            float value = yAxis.clip(values[i]);
            if (value == YAxis.BLANK) // chunks start blank; writing it would erase valid samples at coarser levels
                continue;
            long key = date2key(dates[i]);
            DataChunk cache = cacheMap.computeIfAbsent(key, DataChunk::new);
            cache.setValue(max, (int) ((dates[i] % MILLIS_PER_CHUNK) / MILLIS_PER_TICK), value);
        }
    }

    // Coarser samples also hold neighboring minutes, so rebuild each chunk from what remains.
    @Override
    public void clear(YAxis yAxis, long start, long end) {
        boolean max = yAxis.preferMax();
        long first = start / MILLIS_PER_TICK;
        long last = end / MILLIS_PER_TICK;
        for (long key = date2key(start); key <= date2key(end); key++) {
            DataChunk old = cacheMap.remove(key);
            if (old == null)
                continue;
            float[] minutes = old.getValues(0);
            for (int i = 0; i < minutes.length; i++) {
                long minute = key * CHUNKED_SIZE + i;
                if ((minute < first || minute > last) && minutes[i] != YAxis.BLANK)
                    cacheMap.computeIfAbsent(key, DataChunk::new).setValue(max, i, minutes[i]);
            }
        }
    }

    @Override
    public float[] getBounds(long start, long end) {
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;

        long key = date2key(start);
        long keyEnd = date2key(end);
        while (key <= keyEnd) {
            DataChunk cache = cacheMap.get(key);
            key++;
            if (cache == null) {
                continue;
            }
            float[] values = cache.getValues(0);

            for (int i = 0; i < values.length; i++) {
                float value = values[i];
                long date = cache.getDate(0, i);
                if (value != YAxis.BLANK && start <= date && date <= end) {
                    min = Math.min(value, min);
                    max = Math.max(value, max);
                }
            }
        }
        return new float[]{min, max};
    }

    @Override
    public List<List<DateValue>> getValues(double graphWidth, long start, long end) {
        int level = 0;
        double factor = 1;
        double millisPerSample = (double) MILLIS_PER_CHUNK / CHUNKED_SIZE;
        long duration = end - start;

        while (level < MAX_LEVEL - 1 && duration / (millisPerSample * factor) > graphWidth) {
            level++;
            factor *= FACTOR_STEP;
        }

        // Round out to adjacent samples, including the first sample of the next chunk
        // when the visible interval reaches beyond the last bin of this one.
        long step = MILLIS_PER_TICK << level;
        long keyEnd = date2key(end);
        if (end % MILLIS_PER_CHUNK > ((CHUNKED_SIZE >> level) - 1) * step)
            keyEnd++;

        List<List<DateValue>> ret = new ArrayList<>();
        List<DateValue> run = null;
        for (long key = date2key(start); key <= keyEnd; key++) {
            DataChunk cache = cacheMap.get(key);
            if (cache == null) {
                run = null;
                continue;
            }
            float[] values = cache.getValues(level);
            int first = Math.clamp((start - cache.startDate) / step, 0, values.length - 1);
            int last = Math.clamp(Math.ceilDiv(end - cache.startDate, step), 0, values.length - 1);
            for (int i = first; i <= last; i++) {
                if (values[i] == YAxis.BLANK) {
                    run = null;
                    continue;
                }
                if (run == null) {
                    run = new ArrayList<>();
                    ret.add(run);
                }
                run.add(new DateValue(cache.getDate(level, i), values[i]));
            }
        }
        // A neighbor on its own cannot contribute a visible segment.
        if (!ret.isEmpty() && ret.getFirst().getLast().milli < start)
            ret.removeFirst();
        if (!ret.isEmpty() && ret.getLast().getFirst().milli > end)
            ret.removeLast();
        return ret;
    }

    @Override
    public float getValue(long ts) {
        // Round before choosing the chunk so a tie at the boundary uses the next minute.
        long minute = (ts + MILLIS_PER_TICK / 2) / MILLIS_PER_TICK;
        DataChunk cache = cacheMap.get(minute / CHUNKED_SIZE);
        return cache == null ? YAxis.BLANK : cache.getValues(0)[(int) (minute % CHUNKED_SIZE)];
    }

    @Override
    public void serialize(JSONObject jo, double f) {
        JSONArray ja = new JSONArray();
        cacheMap.values().forEach(chunk -> chunk.serialize(ja, f));
        jo.put("data", ja);
    }

    private static class DataChunk {

        private final float[][] values = new float[MAX_LEVEL][];
        private final long startDate;

        DataChunk(long key) {
            startDate = key * MILLIS_PER_CHUNK;
            int factor = 1;
            for (int i = 0; i < MAX_LEVEL; i++) {
                values[i] = new float[(int) CHUNKED_SIZE / factor];
                Arrays.fill(values[i], YAxis.BLANK);
                factor *= FACTOR_STEP;
            }
        }

        void setValue(boolean max, int minuteOfDay, float value) {
            int factor = 1;
            for (int i = 0; i < values.length; i++) {
                //if (values[i].length == 0) -- if ever MILLIS_PER_TICK > 5min
                //    continue;
                int idx = minuteOfDay / factor;
                if (idx >= values[i].length) {
                    idx = values[i].length - 1;
                }
                values[i][idx] = max ? Math.max(values[i][idx], value) : value;
                factor *= FACTOR_STEP;
            }

        }

        float[] getValues(int level) {
            return values[level];
        }

        long getDate(int level, int index) {
            return startDate + index * MILLIS_PER_TICK * (1L << level);
        }

        void serialize(JSONArray ja, double f) {
            float[] v = values[0];
            for (int i = 0; i < v.length; i++)
                ja.put(new JSONArray().put(getDate(0, i) / 1000L).put(f * v[i]));
        }

    }

}
