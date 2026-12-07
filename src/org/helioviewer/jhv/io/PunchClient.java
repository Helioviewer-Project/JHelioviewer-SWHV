package org.helioviewer.jhv.io;

import java.net.URI;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.time.TimeUtils;

// Lists and loads native FITS files from the PUNCH archive at the Solar Data
// Analysis Center (public, no auth). The archive is a plain directory tree:
// {BASE}/{level}/{product}/{YYYY}/{MM}/{DD}/PUNCH_L{lvl}_{code}_{YYYYMMDDhhmmss}_v{ver}.fits
public final class PunchClient {

    // Generous cap with a confirmation prompt past CONFIRM_FILES; multi-URI image
    // loads can resolve files concurrently, so very large selections need a hard limit
    public static final int MAX_FILES = 5000;
    public static final int CONFIRM_FILES = 200;
    public static final String[] LEVELS = {"3", "Q", "2", "1", "0"};
    private static final Map<String, String> PRODUCT_INFO = Map.ofEntries(
            Map.entry("PTM", "polarized trefoil mosaic (high cadence)"),
            Map.entry("CTM", "clear trefoil mosaic (high cadence)"),
            Map.entry("PAM", "polarized average / low-noise mosaic"),
            Map.entry("CAM", "clear average / low-noise mosaic"),
            Map.entry("PNN", "polarized NFI image"),
            Map.entry("CNN", "clear NFI image"),
            Map.entry("PFM", "polarized F-corona mosaic"),
            Map.entry("CFM", "clear F-corona mosaic"),
            Map.entry("PIM", "polarized instrumental mosaic"),
            Map.entry("CIM", "clear instrumental mosaic"),
            Map.entry("PSM", "polarized starfield mosaic"),
            Map.entry("CSM", "clear starfield mosaic"),
            Map.entry("CQM", "quickPUNCH clear mosaic"));

    public record Cadence(String label, long milli) {
        @Override
        public String toString() {
            return label;
        }
    }

    public static final Cadence[] CADENCES = {
            new Cadence("native", 0),
            new Cadence("every 10 minutes", 10 * TimeUtils.MINUTE_IN_MILLIS),
            new Cadence("every 30 minutes", 30 * TimeUtils.MINUTE_IN_MILLIS),
            new Cadence("every hour", 60 * TimeUtils.MINUTE_IN_MILLIS),
            new Cadence("every 3 hours", 3 * 60 * TimeUtils.MINUTE_IN_MILLIS),
            new Cadence("every 6 hours", 6 * 60 * TimeUtils.MINUTE_IN_MILLIS),
            new Cadence("every day", TimeUtils.DAY_IN_MILLIS)};

    public static String productInfo(String product) {
        return product + ", " + PRODUCT_INFO.getOrDefault(product, "PUNCH data product");
    }

    private static final String BASE_URL = "https://umbra.nascom.nasa.gov/punch";
    private static final Pattern FILE_PATTERN = Pattern.compile("href=\"(PUNCH_L[0-9A-Z]_[A-Z0-9]{3}_(\\d{14})_v[0-9A-Za-z]+\\.fits)\"");
    private static final Pattern DIR_PATTERN = Pattern.compile("href=\"([A-Z0-9]{2,4})/\"");
    private static final Pattern NUM_DIR_PATTERN = Pattern.compile("href=\"(\\d{2,4})/\"");
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    public record DataItem(String file, URI uri, long milli) {
        @Override
        public String toString() {
            return TimeUtils.format(milli) + "  " + file;
        }
    }

    public static void submitSearchTime(@Nonnull Consumer<List<DataItem>> onResult, @Nonnull Consumer<Throwable> onFailure,
                                        @Nonnull String level, @Nonnull String product, long start, long end, long cadence) {
        Task.submitBackground("punch", new QueryItems(level, product, start, end, cadence), onResult, (logContext, t) -> {
            Log.error(logContext, t);
            onFailure.accept(t);
        });
    }

    public static void submitGetProducts(@Nonnull Consumer<List<String>> onResult, @Nonnull String level) {
        Task.submitBackground("punch", new QueryProducts(level), onResult, "Error listing the PUNCH archive");
    }

    // Latest day with data, in UTC epoch ms; 0 if the archive has nothing for this product.
    public static void submitGetCoverage(@Nonnull LongConsumer onResult, @Nonnull String level, @Nonnull String product) {
        Task.submitBackground("punch", new QueryCoverage(level, product), onResult::accept, "Error listing the PUNCH archive");
    }

    public static void submitLoad(@Nonnull List<DataItem> items) {
        Load.image(items.stream().map(DataItem::uri).toList());
    }

    private static String readIndex(String url) throws Exception {
        try (NetClient nc = NetClient.of(new URI(url), true, NetClient.NetCache.NETWORK)) {
            boolean ok = nc.isSuccessful();
            String body = ok ? nc.getSource().readUtf8() : null;
            // Log.info("PUNCH " + url + " -> " + (ok ? body.length() + " bytes" : "not ok"));
            if (!ok)
                Log.info("PUNCH " + url + " -> not ok");

            return body;
        }
    }

    private record QueryProducts(String level) implements Callable<List<String>> {
        @Override
        public List<String> call() throws Exception {
            String html = readIndex(BASE_URL + '/' + level + '/');
            List<String> products = new ArrayList<>();
            if (html != null) {
                Matcher m = DIR_PATTERN.matcher(html);
                while (m.find())
                    products.add(m.group(1));
            }
            return products;
        }
    }

    private record QueryCoverage(String level, String product) implements Callable<Long> {
        @Override
        public Long call() throws Exception {
            // Walk year -> month -> day, picking the lexicographically largest at each level
            String latestYear = latestNumeric(BASE_URL + '/' + level + '/' + product + '/');
            if (latestYear == null)
                return 0L;
            String latestMonth = latestNumeric(BASE_URL + '/' + level + '/' + product + '/' + latestYear + '/');
            if (latestMonth == null)
                return 0L;
            String latestDay = latestNumeric(BASE_URL + '/' + level + '/' + product + '/' + latestYear + '/' + latestMonth + '/');
            if (latestDay == null)
                return 0L;
            return TimeUtils.parseDate(latestYear + "-" + latestMonth + "-" + latestDay);
        }

        private static String latestNumeric(String url) throws Exception {
            String html = readIndex(url);
            if (html == null)
                return null;
            String latest = null;
            Matcher m = NUM_DIR_PATTERN.matcher(html);
            while (m.find()) {
                String s = m.group(1);
                if (latest == null || s.compareTo(latest) > 0)
                    latest = s;
            }
            return latest;
        }
    }

    private record QueryItems(String level, String product, long start, long end,
                              long cadence) implements Callable<List<DataItem>> {
        @Override
        public List<DataItem> call() throws Exception {
            // Newer versions of the same timestamp overwrite older ones (index is name-sorted)
            TreeMap<Long, DataItem> found = new TreeMap<>();
            for (long day = TimeUtils.floorDay(start); day <= end; day += TimeUtils.DAY_IN_MILLIS)
                listDay(found, day);

            List<DataItem> result = new ArrayList<>(found.size());
            for (DataItem item : found.values()) {
                if (result.isEmpty() || item.milli - result.getLast().milli >= cadence) {
                    result.add(item);
                }
            }
            return result;
        }

        private void listDay(TreeMap<Long, DataItem> found, long day) throws Exception {
            LocalDateTime date = LocalDateTime.ofEpochSecond(day / 1000, 0, ZoneOffset.UTC);
            String dirUrl = String.format("%s/%s/%s/%04d/%02d/%02d/", BASE_URL, level, product, date.getYear(), date.getMonthValue(), date.getDayOfMonth());
            String html = readIndex(dirUrl);
            if (html == null)
                return;

            int matched = 0;
            Matcher m = FILE_PATTERN.matcher(html);
            while (m.find()) {
                String file = m.group(1);
                long milli = TimeUtils.parse(FILE_TIME, m.group(2));
                if (milli >= start && milli <= end)
                    found.put(milli, new DataItem(file, URI.create(dirUrl + file), milli));
                matched++;
            }
            Log.info("PUNCH parsed " + matched + " files from " + dirUrl);
        }
    }

    private PunchClient() {}
}
