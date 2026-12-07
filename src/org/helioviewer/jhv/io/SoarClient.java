package org.helioviewer.jhv.io;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nonnull;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.base.NaturalSort;
import org.helioviewer.jhv.thread.Task;
import org.helioviewer.jhv.time.TimeUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import com.google.common.collect.ImmutableSortedMap;

public final class SoarClient {

    public static final String[] LEVELS = {/* "LL01", "LL02", "LL03",*/ "L1", "L2", "L3"};
    public static final ImmutableSortedMap<String, List<String>> DATASETS = new ImmutableSortedMap.Builder<String, List<String>>(NaturalSort.comparator).
            put("EUI FSI 174", List.of("eui-fsi174-image", "eui-fsi174-image-occulter", "eui-fsi174-image-short")).
            put("EUI FSI 304", List.of("eui-fsi304-image", "eui-fsi304-image-occulter", "eui-fsi304-image-short")).
            put("EUI HRI 174", List.of("eui-hrieuv174-image", "eui-hrieuvnon-image")).
            put("EUI HRI LYA", List.of("eui-hrilya1216-image")).
            put("PHI FDT", List.of("phi-fdt-blos", "phi-fdt-icnt")).
            put("PHI HRT", List.of("phi-hrt-bazi", "phi-hrt-binc", "phi-hrt-blos", "phi-hrt-bmag", "phi-hrt-icnt", /* "phi-hrt-stokes",*/ "phi-hrt-vlos")).
            put("Metis", List.of("metis-uv-image", "metis-vl-image", "metis-vl-pb", "metis-vl-pol-angle", "metis-vl-stokes", "metis-vl-tb")).
            put("SoloHI", List.of("solohi-11t", "solohi-12t", "solohi-1ft",
                    "solohi-21s", "solohi-21t", "solohi-22t", "solohi-23t", "solohi-24t", "solohi-2ft",
                    "solohi-31t", "solohi-32t", "solohi-3fg", "solohi-3ft",
                    "solohi-41t", "solohi-42t", "solohi-4fg", "solohi-4ft")).
            put("MAG RTN", List.of("mag-rtn-normal", "mag-rtn-normal-1-minute"/*, "mag-rtn-burst"*/)).
            // put("MAG SRF", List.of("mag-srf-normal" /*, "mag-srf-burst" */)).
            // put("MAG VSO", List.of("mag-vso-normal", "mag-vso-normal-1-minute"/*, "mag-vso-burst"*/)).
                    put("SWA PAS", List.of("swa-pas-grnd-mom")).
            build();

    private static final String querySoops = "SELECT DISTINCT soop_name FROM soop ORDER BY soop_name";
    private static final UriTemplate queryTemplate = new UriTemplate("https://soar.esac.esa.int/soar-sl-tap/tap/sync",
            UriTemplate.vars().set("REQUEST", "doQuery").set("LANG", "ADQL").set("FORMAT", "json"));
    private static final UriTemplate loadTemplate = new UriTemplate("https://soar.esac.esa.int/soar-sl-tap/data",
            UriTemplate.vars().set("retrieval_type", "LAST_PRODUCT").set("product_type", "SCIENCE"));

    enum SoarFileFormat {CDF, FITS, JP2}

    public record DataItem(String id, SoarFileFormat format, long size) {
        @Override
        public String toString() {
            return id;
        }
    }

    private static void doDataSearch(@Nonnull Consumer<List<DataItem>> onResult, @Nonnull Consumer<Throwable> onFailure, String adql) {
        Task.submitBackground("soar", () -> toDataItems(query(adql)), onResult, (logContext, t) -> {
            Log.error(logContext, t);
            onFailure.accept(t);
        });
    }

    public static void submitSearchTime(@Nonnull Consumer<List<DataItem>> onResult, @Nonnull Consumer<Throwable> onFailure,
                                        @Nonnull List<String> descriptors, @Nonnull String level, long start, long end) {
        doDataSearch(onResult, onFailure, adqlSearchTime(descriptors, level, start, end));
    }

    public static void submitSearchSoop(@Nonnull Consumer<List<DataItem>> onResult, @Nonnull Consumer<Throwable> onFailure,
                                        @Nonnull List<String> descriptors, @Nonnull String level, String soop) {
        doDataSearch(onResult, onFailure, adqlSearchSoop(descriptors, level, soop));
    }

    public static void submitGetSoops(@Nonnull Consumer<List<String>> onResult) {
        Task.submitBackground("soar", () -> toSoops(query(querySoops)), onResult,
                "An error occurred querying the server");
    }

    public static void submitLoad(@Nonnull List<DataItem> items) {
        List<URI> imageUris = new ArrayList<>(items.size());
        List<URI> cdfUris = new ArrayList<>(items.size());

        for (DataItem item : items) {
            try {
                URI uri = new URI(loadTemplate.expand(UriTemplate.vars().set("data_item_id", item.id)));
                switch (item.format) {
                    case FITS, JP2 -> imageUris.add(uri);
                    case CDF -> cdfUris.add(uri);
                }
            } catch (Exception e) {
                Log.warn(e);
            }
        }
        Load.cdf(cdfUris);
        Load.image(imageUris);
    }

    static void submitTable(@Nonnull URI uri) {
        Task.submitBackground(uri.toString(), () -> SoarTable.get(uri), SoarClient::submitLoad, "An error occurred querying the server");
    }

    private static String adqlSearchTime(List<String> descriptors, String level, long start, long end) {
        String desc = String.join("' OR descriptor='", descriptors);
        return "SELECT data_item_id,file_format,filesize FROM v_sc_data_item WHERE " +
                "(descriptor='" + desc + "') AND " +
                "begin_time >= '" + TimeUtils.format(start) + "' AND end_time <= '" + TimeUtils.format(end) + "' AND " +
                "level='" + level + "' ORDER BY begin_time";
    }

    private static String adqlEscape(String value) {
        return value.replace("'", "''");
    }

    private static String adqlSearchSoop(List<String> descriptors, String level, String soop) {
        String desc = String.join("' OR descriptor='", descriptors);
        String escapedSoop = adqlEscape(soop);
        return "SELECT data_item_id,file_format,filesize FROM v_sc_data_item WHERE " +
                "(descriptor='" + desc + "') AND " +
                "soop_name LIKE '%" + escapedSoop + "%' AND " +
                "level='" + level + "' ORDER BY begin_time";
    }

    private static List<DataItem> toDataItems(JSONObject jo) {
        JSONArray data = jo.getJSONArray("data");
        int length = data.length();
        List<DataItem> result = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            JSONArray item = data.getJSONArray(i);
            try {
                result.add(new DataItem(item.getString(0), SoarFileFormat.valueOf(item.getString(1)), item.getLong(2)));
            } catch (Exception ignore) { // ignore unknown formats
            }
        }
        return result;
    }

    private static List<String> toSoops(JSONObject jo) {
        JSONArray data = jo.getJSONArray("data");
        int length = data.length();
        List<String> result = new ArrayList<>(length);
        for (int i = 0; i < length; i++) {
            JSONArray item = data.getJSONArray(i);
            result.add(item.getString(0));
        }
        return result;
    }

    private static JSONObject query(String adql) throws Exception {
        URI uri = new URI(queryTemplate.expand(UriTemplate.vars().set("QUERY", adql)));
        return JSONUtils.get(uri);
    }

    private SoarClient() {}
}
