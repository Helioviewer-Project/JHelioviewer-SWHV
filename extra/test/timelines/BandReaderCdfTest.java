package org.helioviewer.jhv.timelines.band;

import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.timelines.TimelineLayers;
import org.helioviewer.jhv.timelines.YAxis;

import org.json.JSONObject;

// Solar Orbiter files, against values read with cdflib. Arguments: a MAG and a SWA-PAS file.
// The MAG file has a value a minute: two hours of data, and fill for the rest of the day.
// The SWA-PAS file has 26 minutes, with a value every two seconds.
public final class BandReaderCdfTest {

    private static final int RECORDS = 1440;
    private static final int VALID = 120;

    public static void main(String[] args) throws Exception {
        URI uri = Path.of(args[0]).toUri();
        checkField(BandReaderCdf.read(uri));
        System.out.println("PASS: MAG bands, times, values, fill and field strength");
        checkPlasma(BandReaderCdf.read(Path.of(args[1]).toUri()));
        System.out.println("PASS: SWA-PAS density, speed and temperature, averaged over each minute");
        checkRebinning();
        System.out.println("PASS: rebinning to one minute, from finer and coarser samples");

        UiThread.install(new AwtUiThread());
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        BandImporter.loadCdf(uri);
        List<String> names = UiThread.postAndWait(() -> TimelineLayers.get().stream()
                .filter(Band.class::isInstance).map(layer -> ((Band) layer).getBandType().getName()).toList());
        check(names.equals(List.of("MAG B_RTN |B|", "MAG B_RTN B_r", "MAG B_RTN B_t", "MAG B_RTN B_n")), "Loaded bands: " + names);
        System.out.println("PASS: a loaded file gives its bands");
    }

    private static void checkField(List<BandData> bands) {
        String[] names = {"MAG B_RTN |B|", "MAG B_RTN B_r", "MAG B_RTN B_t", "MAG B_RTN B_n"};
        // First, middle and last valid records, then the sum of the valid ones.
        int[] records = {0, 60, 119};
        double[][] expected = {
                {2.625359833, 2.515616244, 3.378292571, 339.674007242},
                {0.566427231, 2.298560381, 2.556172848, 172.231243980},
                {-2.546866179, -0.196486399, -0.992466569, -81.866914050},
                {-0.291799784, -1.003164172, -1.973284364, -64.585773600}};
        check(bands.size() == names.length, "Bands: " + bands.size());
        for (int i = 0; i < names.length; i++) {
            BandData band = bands.get(i);
            checkType(band, names[i], "nT", "linear", -30, 30);

            long[] dates = band.dates();
            float[] values = band.values();
            check(dates.length == RECORDS && values.length == RECORDS, names[i] + " records: " + dates.length);
            checkTime(dates[0], "2020-10-06T00:00:29.999998211Z");
            checkTime(dates[60], "2020-10-06T01:00:30.000004917Z");
            checkTime(dates[RECORDS - 1], "2020-10-06T23:59:30.000001788Z");
            for (int k = 0; k < records.length; k++)
                checkValue(values[records[k]], expected[i][k], 1e-6, names[i] + " record " + records[k]);
            double sum = 0;
            for (int k = 0; k < RECORDS; k++) {
                check((values[k] == YAxis.BLANK) == (k >= VALID), names[i] + " fill at record " + k + ": " + values[k]);
                if (k < VALID)
                    sum += values[k];
            }
            checkValue(sum, expected[i][3], 1e-4, names[i] + " sum");
        }
        String label = type(bands.get(1)).getString("label");
        check("<html>MAG B<sub>RTN</sub> B<sub>r</sub>".equals(label), "Label: " + label);
    }

    private static void checkPlasma(List<BandData> bands) {
        // The other variables of the file, such as pressure and counts, are left out.
        check(bands.size() == 3, "Bands: " + bands.size());
        checkType(bands.get(0), "SWA-PAS Density", "cm^-3", "logarithmic", 1, 1e3);
        checkType(bands.get(1), "SWA-PAS Speed", "km/s", "linear", 200, 600);
        checkType(bands.get(2), "SWA-PAS Temperature", "K", "logarithmic", 1e3, 1e7);
        // Minutes 0, 12 and 25, then the sum of all. The speed is that of the averaged velocity; the file has eV.
        double[][] expected = {
                {30.3332822, 35.5217091, 40.3774355, 953.3897},
                {359.678286, 356.085009, 388.364428, 9671.99657},
                {78696.4798, 67483.5366, 116621.081, 2316132.84}};
        for (int i = 0; i < expected.length; i++) {
            BandData band = bands.get(i);
            String name = band.bandType().getName();
            float[] values = band.values();
            check(band.dates().length == 26 && values.length == 26, name + " minutes: " + values.length);
            checkTime(band.dates()[0], "2024-04-29T23:34:00Z");
            checkTime(band.dates()[25], "2024-04-29T23:59:00Z");
            double sum = 0;
            for (float value : values)
                sum += value;
            double[] actual = {values[0], values[12], values[25], sum};
            for (int k = 0; k < actual.length; k++)
                checkValue(actual[k], expected[i][k], 3e-6 * expected[i][k], name + " value " + k);
        }
    }

    private static JSONObject type(BandData band) {
        JSONObject json = new JSONObject();
        band.bandType().serialize(json);
        return json.getJSONObject("bandType");
    }

    private static void checkType(BandData band, String name, String unit, String scale, double min, double max) {
        JSONObject type = type(band);
        check(name.equals(band.bandType().getName()) && unit.equals(type.getString("unitLabel")) && scale.equals(type.getString("scale")) &&
                type.getJSONArray("range").getDouble(0) == min && type.getJSONArray("range").getDouble(1) == max, "Expected " + name + ", got " + type);
    }

    private static void checkRebinning() {
        long minute = 60_000;
        // Four samples a minute for three minutes; one of the second minute and all of the third are missing.
        long[] fineDates = new long[12];
        float[] fine = {1, 2, 3, 6, 10, YAxis.BLANK, 20, 30, YAxis.BLANK, YAxis.BLANK, YAxis.BLANK, YAxis.BLANK};
        for (int i = 0; i < fineDates.length; i++)
            fineDates[i] = 5 * minute + i * 15_000;
        DatesValues binned = new DatesValues(fineDates, new float[][]{fine}).rebin();
        checkArrays(binned, new long[]{5 * minute, 6 * minute, 7 * minute}, new float[]{3, 20, YAxis.BLANK});

        // A sample every four minutes: each minute takes the nearest one.
        DatesValues spread = new DatesValues(new long[]{0, 4 * minute, 8 * minute}, new float[][]{{1, YAxis.BLANK, 3}}).rebin();
        long[] dates = new long[9];
        for (int i = 0; i < dates.length; i++)
            dates[i] = i * minute;
        checkArrays(spread, dates, new float[]{1, 1, YAxis.BLANK, YAxis.BLANK, YAxis.BLANK, YAxis.BLANK, 3, 3, 3});
    }

    private static void checkArrays(DatesValues actual, long[] dates, float[] values) {
        check(Arrays.equals(actual.dates(), dates), "Rebinned dates: " + Arrays.toString(actual.dates()));
        check(Arrays.equals(actual.values()[0], values), "Rebinned values: " + Arrays.toString(actual.values()[0]));
    }

    private static void checkTime(long actual, String expected) {
        check(Math.abs(actual - Instant.parse(expected).toEpochMilli()) <= 1, "Time " + Instant.ofEpochMilli(actual) + ", expected " + expected);
    }

    private static void checkValue(double actual, double expected, double tolerance, String what) {
        check(Math.abs(actual - expected) <= tolerance, what + ": " + actual + ", expected " + expected);
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
