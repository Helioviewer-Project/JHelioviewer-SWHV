package org.helioviewer.jhv.layers.pfss;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;

import org.helioviewer.jhv.app.AppInit;
import org.helioviewer.jhv.app.Platform;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.gui.AwtUiThread;
import org.helioviewer.jhv.io.Directories;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.thread.UiThread;
import org.helioviewer.jhv.time.JHVTime;
import org.helioviewer.jhv.time.TimeUtils;

import nom.tam.fits.BasicHDU;
import nom.tam.fits.BinaryTableHDU;
import nom.tam.fits.Fits;
import nom.tam.fits.FitsFactory;

// Magnetic field lines: the FITS table, and the vertices of the lines drawn.
public final class PfssTest {

    private static final String DATE = "2026-03-01T00:04:00";
    private static final int POINTS = 3;
    private static final int RED = 0xFF0000FF, BLUE = 0x0000FFFF, WHITE = 0xFFFFFFFF, BLACK = 0x000000FF;

    public static void main(String[] args) throws Exception {
        UiThread.install(new AwtUiThread());
        Platform.init();
        Directories.createPersistentDirs();
        Directories.createCacheDirs();
        AppInit.loadSpice();
        FitsFactory.setUseHierarch(true);
        checkTable();
        checkErrors();
        System.out.println("PASS: field line table, its orientation and its errors");
        checkVertices();
        checkDetail();
        System.out.println("PASS: field line vertices, colors, radius and detail");
    }

    private static void checkTable() throws Exception {
        // In the file, longitude 0 is Carrington's; in the scene, X points to the Earth.
        double earth = Sun.getEarth(new JHVTime(DATE)).lon;
        double[][] lines = {
                {Math.cos(earth), Math.sin(earth), 0, .5}, {2 * Math.cos(earth), 2 * Math.sin(earth), 0, 0}, {-Math.sin(earth), Math.cos(earth), 0, -.5},
                {0, 0, 1, 1}, {0, 0, 2, -1}, {0, 0, -2.5, 0}};
        double[][] expected = {{1, 0, 0}, {2, 0, 0}, {0, 1, 0}, {0, 0, 1}, {0, 0, 2}, {0, 0, -2.5}};
        PfssLoader.Data data = load(write("lines", lines, DATE, POINTS, "FIELDLINEs"));
        check(data.points() == POINTS && data.lineX().length == lines.length && data.dateObs().milli == TimeUtils.parse(DATE), "Table: " + data.lineX().length);
        for (int i = 0; i < lines.length; i++) {
            // The step of the 16-bit coordinates is 1e-4 solar radii.
            check(Math.abs(data.lineX()[i] - expected[i][0]) < 1e-4 && Math.abs(data.lineY()[i] - expected[i][1]) < 1e-4 &&
                    Math.abs(data.lineZ()[i] - expected[i][2]) < 1e-4 && Math.abs(data.lineS()[i] - lines[i][3]) < 4e-5,
                    "Point " + i + ": " + data.lineX()[i] + " " + data.lineY()[i] + " " + data.lineZ()[i] + " " + data.lineS()[i]);
        }
    }

    private static void checkErrors() throws Exception {
        double[][] lines = {{1, 0, 0, 0}, {2, 0, 0, 0}, {1, 1, 0, 0}, {1, 0, 1, 0}};
        checkError("Inconsistent PFSS table", write("rows", lines, DATE, POINTS, "FIELDLINEs"));
        checkError("Column not found: FIELDLINEs", write("column", lines, DATE, 2, "OTHER"));
        checkError("POINTS_PER_LINE not found", write("points", lines, DATE, 0, "FIELDLINEs"));
        checkError("DATE-OBS not found", write("undated", lines, null, 2, "FIELDLINEs"));
        checkError("Inconsistent DATE-OBS", write("date", lines, "2026-03-02T00:04:00", 2, "FIELDLINEs"));
    }

    private static void checkError(String expected, Path file) throws Exception {
        try {
            load(file);
        } catch (Exception e) {
            check(e.getMessage() != null && e.getMessage().startsWith(expected), "Expected \"" + expected + "\", got " + e);
            return;
        }
        throw new AssertionError("Accepted a table with \"" + expected + '"');
    }

    private static PfssLoader.Data load(Path file) throws Exception {
        return new PfssLoader.DataLoader(TimeUtils.parse(DATE), file.toUri()).call();
    }

    private static Path write(String name, double[][] lines, String date, int points, String lastColumn) throws Exception {
        short[][] columns = new short[4][lines.length];
        for (int i = 0; i < lines.length; i++) {
            for (int j = 0; j < 4; j++)
                columns[j][i] = (short) Math.round((lines[i][j] / (j < 3 ? 3 : 1) + 1) * 65535 / 2 - 32768);
        }
        BinaryTableHDU table = (BinaryTableHDU) Fits.makeHDU((Object) new Object[]{columns[0], columns[1], columns[2], columns[3]});
        String[] names = {"FIELDLINEx", "FIELDLINEy", "FIELDLINEz", lastColumn};
        for (int j = 0; j < names.length; j++)
            table.setColumnName(j, names[j], null);
        if (date != null)
            table.getHeader().addValue("DATE-OBS", date, "");
        if (points != 0)
            table.getHeader().addValue("HIERARCH.POINTS_PER_LINE", points, "");
        Path file = Files.createTempFile("pfss-" + name, ".fits");
        try (Fits fits = new Fits()) {
            fits.addHDU(BasicHDU.getDummyHDU());
            fits.addHDU(table);
            fits.write(file.toFile());
        }
        return file;
    }

    // Lines: closed, open with inward field, open with outward field.
    private static PfssLoader.Data lines() {
        return new PfssLoader.Data(new JHVTime(DATE),
                new float[]{1, 1.5f, 1, 1, 2, 2.5f, 0, 0, 0},
                new float[]{0, 0, 0, 0, 0, 0, 1, 2, 2.5f},
                new float[]{0, .25f, 0, 0, 0, 0, 0, 0, 0},
                new float[]{1, 0, -1, -.5f, -.5f, -.5f, .5f, .5f, .5f}, POINTS);
    }

    private static void checkVertices() {
        // Each line starts and ends with a repeated, invisible vertex.
        checkColors(PfssLine.build(lines(), PfssLine.MAX_DETAIL, true, 3, false),
                0, WHITE, WHITE, WHITE, 0, 0, BLUE, BLUE, BLUE, 0, 0, RED, RED, RED, 0);
        checkColors(PfssLine.build(lines(), PfssLine.MAX_DETAIL, true, 2.1, true),
                0, BLACK, BLACK, BLACK, 0, 0, BLUE, BLUE, 0, 0, 0, RED, RED, 0, 0);
        // By strength: red outward, blue inward, through white or black at zero.
        checkColors(PfssLine.build(lines(), 0, false, 3, false), 0, RED, WHITE, BLUE, 0);
        checkColors(PfssLine.build(lines(), 0, false, 3, true), 0, RED, BLACK, BLUE, 0);

        // Solar (x, y, z) is (x, z, -y) in the scene.
        ByteBuffer vertices = PfssLine.build(lines(), PfssLine.MAX_DETAIL, true, 3, false).toBuffer().order(ByteOrder.nativeOrder());
        checkPosition(vertices, 2, 1.5f, .25f, 0);
        checkPosition(vertices, 13, 0, 0, -2.5f);
        checkPosition(vertices, 14, 0, 0, -2.5f);
    }

    private static void checkDetail() {
        int lines = 20;
        float[] values = new float[lines * POINTS];
        PfssLoader.Data data = new PfssLoader.Data(new JHVTime(DATE), values, values, values, values, POINTS);
        // Lines 0, 9 and 18, then also 1, 10 and 19, up to all of them.
        int[] expected = {3, 6, 8, 10, 12, 14, 16, 18, 20};
        for (int detail = 0; detail <= PfssLine.MAX_DETAIL; detail++) {
            int count = PfssLine.build(data, detail, true, 3, false).getCount();
            check(count == expected[detail] * (POINTS + 2), "Detail " + detail + ": " + count + " vertices");
        }
    }

    private static void checkColors(BufVertex vertices, int... expected) {
        ByteBuffer buffer = vertices.toBuffer().order(ByteOrder.BIG_ENDIAN);
        check(vertices.getCount() == expected.length, "Vertices: " + vertices.getCount());
        int stride = buffer.limit() / expected.length;
        for (int i = 0; i < expected.length; i++) {
            int color = buffer.getInt(i * stride + 16);
            check(color == expected[i], String.format("Color of vertex %d: %08x, expected %08x", i, color, expected[i]));
        }
    }

    private static void checkPosition(ByteBuffer vertices, int index, float x, float y, float z) {
        int offset = index * 20;
        check(vertices.getFloat(offset) == x && vertices.getFloat(offset + 4) == y && vertices.getFloat(offset + 8) == z && vertices.getFloat(offset + 12) == 1,
                "Vertex " + index + ": " + vertices.getFloat(offset) + " " + vertices.getFloat(offset + 4) + " " + vertices.getFloat(offset + 8));
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
