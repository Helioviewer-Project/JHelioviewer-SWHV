package org.helioviewer.jhv.layers.connect;

import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.opengl.DirectBufVertex;
import org.helioviewer.jhv.time.JHVTime;

public final class SunJSONTest {

    public static void main(String[] args) throws Exception {
        testAllGeometryTypesAndExactVertices();
        testInputStreamWithBomAndEscapes();
        testArbitraryKeyOrderAndUnknownFields();
        testFastPathStringBracesAndNestingBoundary();
        testRequiredFieldsEmptyColorsAndClamping();
        testColorIntegerBoundariesAndRejections();
        testTopLevelNameAndUnicode();
        testScientificNotationAndLongDecimals();
        testRandomDecimalExactness();
        testEmptyGeometry();
        testPerGeometryErrorIsolation();
        testParallelOrderPreservation();
        testDuplicateKeys();
        testRejections();
        System.out.println("SunJSONTest OK");
    }

    private static void testAllGeometryTypesAndExactVertices() throws Exception {
        String json = """
                {
                  "type": "SunJSON",
                  "time": "2024-05-08T00:14:00",
                  "geometry": [
                    {
                      "type": "line",
                      "thickness": 0.002,
                      "coordinates": [[1.1, 10.0, -20.0], [1.5, 25.5, 30.25], [2.0, 40.0, 0.0]],
                      "colors": [[255, 0, 128, 255], [0, 255, 64, 200], [10, 20, 30, 255]]
                    },
                    {
                      "type": "point",
                      "thickness": 0.01,
                      "coordinates": [[1.2, 15.0, 5.0], [1.8, 90.0, -45.0]],
                      "colors": [[255, 255, 0, 255]]
                    },
                    {
                      "type": "ellipse",
                      "thickness": 0.003,
                      "coordinates": [[1.1, 20.0, 10.0], [1.2, 25.0, 10.0], [1.1, 20.0, 15.0]],
                      "colors": [[0, 128, 255, 255]]
                    }
                  ]
                }
                """;
        SunJSONTypes.GeometryCollection actual = SunJSON.process(json);

        List<SunJSONTypes.GeometryBuffer> expectedBufs = List.of(
                SunJSONTypes.getGeometryBuffer("line",
                        List.of(SunJSONTypes.convertCoord(1.1, 10.0, -20.0),
                                SunJSONTypes.convertCoord(1.5, 25.5, 30.25),
                                SunJSONTypes.convertCoord(2.0, 40.0, 0.0)),
                        new ArrayList<>(List.of(
                                SunJSONTypes.convertColor(255, 0, 128, 255),
                                SunJSONTypes.convertColor(0, 255, 64, 200),
                                SunJSONTypes.convertColor(10, 20, 30, 255))),
                        0.002),
                SunJSONTypes.getGeometryBuffer("point",
                        List.of(SunJSONTypes.convertCoord(1.2, 15.0, 5.0),
                                SunJSONTypes.convertCoord(1.8, 90.0, -45.0)),
                        new ArrayList<>(List.of(SunJSONTypes.convertColor(255, 255, 0, 255))),
                        0.01),
                SunJSONTypes.getGeometryBuffer("ellipse",
                        List.of(SunJSONTypes.convertCoord(1.1, 20.0, 10.0),
                                SunJSONTypes.convertCoord(1.2, 25.0, 10.0),
                                SunJSONTypes.convertCoord(1.1, 20.0, 15.0)),
                        new ArrayList<>(List.of(SunJSONTypes.convertColor(0, 128, 255, 255))),
                        0.003)
        );
        SunJSONTypes.GeometryCollection expected = new SunJSONTypes.GeometryCollection(
                new JHVTime("2024-05-08T00:14:00"), null, expectedBufs);

        assertCollectionEqual(expected, actual);
    }

    private static void testInputStreamWithBomAndEscapes() throws Exception {
        String json = "{\"type\":\"Sun\\u004aSON\",\"time\":\"2025-01-01T00:00:00\","
                + "\"name\":\"Sun \\uD83D\\uDE00 \\u03B1 \\\"quoted\\\"\","
                + "\"note\":\"escaped \\\"quote\\\" \\\\ \\/ \\b\\f\\n\\r\\t \\u03B1\","
                + "\"geometry\":[{\"type\":\"point\",\"thickness\":0.005,"
                + "\"coordinates\":[[1.5,0,0]],\"colors\":[[255.0,128.0,64,255]]}]}";
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        byte[] withBom = new byte[payload.length + 3];
        withBom[0] = (byte) 0xEF;
        withBom[1] = (byte) 0xBB;
        withBom[2] = (byte) 0xBF;
        System.arraycopy(payload, 0, withBom, 3, payload.length);

        SunJSONTypes.GeometryCollection col = SunJSON.process(new ByteArrayInputStream(withBom));
        assertTrue(col.time().equals(new JHVTime("2025-01-01T00:00:00")), "BOM time mismatch");
        assertTrue("Sun \uD83D\uDE00 \u03B1 \"quoted\"".equals(col.name()), "Surrogate/escape name mismatch: " + col.name());
        assertTrue(pointsBuffer(col) != null, "Expected point buffer");
        assertTrue(linesMap(col).isEmpty(), "Expected no lines");
    }

    private static void testArbitraryKeyOrderAndUnknownFields() throws Exception {
        String json = """
                {
                  "extra": {"nested": [1, true, false, null, "x \\"y\\""], "flag": false},
                  "geometry": [
                    {
                      "unknown": {"a": [1, 2, {"b": "c}d"}]},
                      "colors": [[10, 20, 30, 255]],
                      "coordinates": [[1.0, 0.0, 0.0], [2.0, 90.0, 15.0]],
                      "thickness": 0.004,
                      "type": "line"
                    }
                  ],
                  "time": "2024-06-01T12:00:00",
                  "type": "SunJSON"
                }
                """;
        SunJSONTypes.GeometryCollection col = SunJSON.process(json);
        assertTrue(col.time().equals(new JHVTime("2024-06-01T12:00:00")), "Key order time mismatch");
        assertTrue(linesMap(col).containsKey(0.004), "Expected line bucket 0.004");
    }

    private static void testFastPathStringBracesAndNestingBoundary() throws Exception {
        // Exercise geometry-last fast path with escaped quotes, backslashes, and braces inside strings,
        // plus exact document nesting depth 64 (root 1 + geometry array 2 + object 3 + 61 nested arrays = 64).
        String depth64 = "[".repeat(61) + "]".repeat(61);
        String fastJson = "{\"type\":\"SunJSON\",\"time\":\"2024-06-01T12:00:00\",\"geometry\":["
                + "{\"unknown\":\"x}\\\"y\\\\z}\",\"d\":" + depth64 + ","
                + "\"type\":\"line\",\"thickness\":0.004,"
                + "\"coordinates\":[[1.0,0.0,0.0],[2.0,90.0,15.0]],\"colors\":[[10,20,30,255]]}]}";
        SunJSONTypes.GeometryCollection fastCol = SunJSON.process(fastJson);
        assertTrue(linesMap(fastCol).containsKey(0.004), "Fast path failed with quoted braces or depth 64");

        // Same depth 64 via fallback path (geometry before time) must also succeed.
        String fallbackJson = "{\"type\":\"SunJSON\",\"geometry\":["
                + "{\"d\":" + depth64 + ","
                + "\"type\":\"line\",\"thickness\":0.004,"
                + "\"coordinates\":[[1.0,0.0,0.0],[2.0,90.0,15.0]],\"colors\":[[10,20,30,255]]}],"
                + "\"time\":\"2024-06-01T12:00:00\"}";
        SunJSONTypes.GeometryCollection fallbackCol = SunJSON.process(fallbackJson);
        assertTrue(linesMap(fallbackCol).containsKey(0.004), "Fallback path failed at depth 64");
    }

    private static void testRequiredFieldsEmptyColorsAndClamping() throws Exception {
        String json = """
                {
                  "type": "SunJSON",
                  "time": "2024-05-08T00:00:00",
                  "geometry": [
                    {"type": "line", "coordinates": [[1.0, 0, 0], [2.0, 10, 5]], "colors": []},
                    {"type": "line", "thickness": 0.002, "coordinates": [[1.0, 0, 0], [2.0, 15, 5]]},
                    {"type": "line", "thickness": 0.002, "colors": null, "coordinates": [[1.0, 0, 0], [2.0, 16, 5]]},
                    {"type": "line", "thickness": 1e-9, "colors": [], "coordinates": [[1.0, 0, 0], [2.0, 20, 5]]},
                    {"type": "line", "thickness": 5.0, "colors": [], "coordinates": [[1.0, 0, 0], [2.0, 30, 5]]}
                  ]
                }
                """;
        SunJSONTypes.GeometryCollection col = SunJSON.process(json);
        HashMap<Double, DirectBufVertex> lines = linesMap(col);
        assertTrue(lines.size() == 2, "Expected only the two valid entries with all four fields");
        assertTrue(lines.containsKey(1e-5), "Missing lower-clamped thickness bucket");
        assertTrue(lines.containsKey(1e-1), "Missing upper-clamped thickness bucket");
    }

    private static void testColorIntegerBoundariesAndRejections() throws Exception {
        String json = """
                {
                  "type": "SunJSON",
                  "time": "2024-05-08T00:00:00",
                  "geometry": [
                    {
                      "type": "point",
                      "thickness": 0.01,
                      "coordinates": [[1.2, 10.0, 5.0], [1.3, 12.0, 6.0]],
                      "colors": [
                        [-2147483649, 2147483648, 1e10, 255.0],
                        [-99999999999999999999999999999, 99999999999999999999999999999, 0.0, 255]
                      ]
                    },
                    {
                      "type": "point",
                      "thickness": 0.01,
                      "coordinates": [[1.5, 20.0, 5.0]],
                      "colors": [[127.9, 0, 0, 255]]
                    },
                    {
                      "type": "point",
                      "thickness": 0.01,
                      "coordinates": [[1.6, 20.0, 5.0]],
                      "colors": [[127.00000000000000001, 0, 0, 255]]
                    },
                    {
                      "type": "point",
                      "thickness": 0.01,
                      "coordinates": [[1.7, 20.0, 5.0]],
                      "colors": [[1e-500, 0, 0, 255]]
                    }
                  ]
                }
                """;
        SunJSONTypes.GeometryCollection actual = SunJSON.process(json);
        SunJSONTypes.GeometryBuffer expectedBuf = SunJSONTypes.getGeometryBuffer("point",
                List.of(SunJSONTypes.convertCoord(1.2, 10.0, 5.0),
                        SunJSONTypes.convertCoord(1.3, 12.0, 6.0)),
                new ArrayList<>(List.of(
                        SunJSONTypes.convertColor(0, 255, 255, 255),
                        SunJSONTypes.convertColor(0, 255, 0, 255))),
                0.01);
        SunJSONTypes.GeometryCollection expected = new SunJSONTypes.GeometryCollection(
                new JHVTime("2024-05-08T00:00:00"), null, List.of(expectedBuf));
        assertCollectionEqual(expected, actual);
    }

    private static void testTopLevelNameAndUnicode() throws Exception {
        SunJSONTypes.GeometryCollection named = SunJSON.process(
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"name\":\"\u2003PFSS Field Lines \u03B1\u2003\",\"geometry\":[]}");
        assertTrue("PFSS Field Lines \u03B1".equals(named.name()), "Expected Unicode-stripped name");

        SunJSONTypes.GeometryCollection blank = SunJSON.process(
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"name\":\" \u2003 \",\"geometry\":[]}");
        assertTrue(blank.name() == null, "Expected null for blank name");

        SunJSONTypes.GeometryCollection nullName = SunJSON.process(
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"name\":null,\"geometry\":[]}");
        assertTrue(nullName.name() == null, "Expected null for JSON null name");

        SunJSONTypes.GeometryCollection omitted = SunJSON.process(
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[]}");
        assertTrue(omitted.name() == null, "Expected null when name is omitted");

        // Malformed UTF-8 bytes in name and in skipped unknown string must be rejected.
        byte[] badUtf8Name = "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"name\":\"X\",\"geometry\":[]}"
                .getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < badUtf8Name.length; i++) {
            if (badUtf8Name[i] == 'X')
                badUtf8Name[i] = (byte) 0xFF;
        }
        assertRejectedStream(badUtf8Name, "malformed UTF-8 in name");

        byte[] badUtf8Skipped = "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":\"X\",\"geometry\":[]}"
                .getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < badUtf8Skipped.length; i++) {
            if (badUtf8Skipped[i] == 'X')
                badUtf8Skipped[i] = (byte) 0xC3; // truncated 2-byte sequence
        }
        assertRejectedStream(badUtf8Skipped, "truncated UTF-8 in skipped string");
    }

    private static void testScientificNotationAndLongDecimals() throws Exception {
        String json = """
                {
                  "type": "SunJSON",
                  "time": "2024-05-08T00:00:00",
                  "geometry": [
                    {
                      "type": "line",
                      "thickness": 2.5E-3,
                      "coordinates": [
                        [1.000600708107857812345, 1.319661889679469e+2, -3.5389091347571885E1],
                        [2.5e0, -0.0, 0.00000000000000000000001]
                      ],
                      "colors": [[255, 0, 0, 255]]
                    }
                  ]
                }
                """;
        SunJSONTypes.GeometryCollection actual = SunJSON.process(json);
        SunJSONTypes.GeometryBuffer expectedBuf = SunJSONTypes.getGeometryBuffer("line",
                List.of(SunJSONTypes.convertCoord(1.000600708107857812345, 131.9661889679469, -35.389091347571885),
                        SunJSONTypes.convertCoord(2.5, -0.0, 1e-23)),
                new ArrayList<>(List.of(SunJSONTypes.convertColor(255, 0, 0, 255))),
                2.5e-3);
        SunJSONTypes.GeometryCollection expected = new SunJSONTypes.GeometryCollection(
                new JHVTime("2024-05-08T00:00:00"), null, List.of(expectedBuf));
        assertCollectionEqual(expected, actual);
    }

    private static void testRandomDecimalExactness() throws Exception {
        Random rng = new Random(42);
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[{\"type\":\"line\",\"thickness\":0.002,\"coordinates\":[");
        List<Vec3> expectedCoords = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            if (i > 0)
                sb.append(',');
            String rStr = String.format("%d.%012d", 1 + rng.nextInt(4), Math.abs(rng.nextLong()) % 1_000_000_000_000L);
            String lonStr = String.format("%d.%09d", rng.nextInt(360), rng.nextInt(1_000_000_000));
            String latStr = String.format("%s%d.%014d", rng.nextBoolean() ? "-" : "", rng.nextInt(89), Math.abs(rng.nextLong()) % 100_000_000_000_000L);
            sb.append('[').append(rStr).append(',').append(lonStr).append(',').append(latStr).append(']');
            expectedCoords.add(SunJSONTypes.convertCoord(
                    Double.parseDouble(rStr), Double.parseDouble(lonStr), Double.parseDouble(latStr)));
        }
        sb.append("],\"colors\":[[200,100,50,255]]}]}");

        SunJSONTypes.GeometryCollection actual = SunJSON.process(sb.toString());
        SunJSONTypes.GeometryBuffer expectedBuf = SunJSONTypes.getGeometryBuffer("line",
                expectedCoords, new ArrayList<>(List.of(SunJSONTypes.convertColor(200, 100, 50, 255))), 0.002);
        SunJSONTypes.GeometryCollection expected = new SunJSONTypes.GeometryCollection(
                new JHVTime("2024-05-08T00:00:00"), null, List.of(expectedBuf));
        assertCollectionEqual(expected, actual);
    }

    private static void testEmptyGeometry() throws Exception {
        SunJSONTypes.GeometryCollection empty = SunJSON.process("{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[]}");
        assertTrue(linesMap(empty).isEmpty() && pointsBuffer(empty) == null, "Expected empty geometry");
    }

    private static void testPerGeometryErrorIsolation() throws Exception {
        String json = """
                {
                  "type": "SunJSON",
                  "time": "2024-05-08T00:00:00",
                  "geometry": [
                    {"type": "line", "thickness": 0.001, "coordinates": [[1.0, 0.0]], "colors": [[255, 0, 0, 255]]},
                    {"type": "line", "thickness": 0.001, "coordinates": [[1.0, 0.0, 0.0], [2.0, 10.0, 5.0]], "colors": [[255, 0, 0]]},
                    {"type": "line", "thickness": 1e500, "coordinates": [[1.0, 0.0, 0.0], [2.0, 10.0, 5.0]], "colors": []},
                    {"type": "bogus", "thickness": 0.001, "coordinates": [[1.0, 0.0, 0.0]], "colors": [[255, 0, 0, 255]]},
                    "not-an-object",
                    {"type": "line", "thickness": 0.002, "coordinates": [[1.0, 0.0, 0.0], [2.0, 10.0, 5.0]], "colors": [[0, 255, 0, 255]]}
                  ]
                }
                """;
        SunJSONTypes.GeometryCollection col = SunJSON.process(json);
        HashMap<Double, DirectBufVertex> lines = linesMap(col);
        assertTrue(lines.size() == 1 && lines.containsKey(0.002), "Expected only valid sibling line");
    }

    private static void testParallelOrderPreservation() throws Exception {
        int count = 200;
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[");
        List<SunJSONTypes.GeometryBuffer> expectedBufs = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (i > 0)
                sb.append(',');
            double t = (i % 2 == 0) ? 0.001 : 0.002;
            double r0 = 1.0 + i * 0.01;
            double lon0 = i * 1.5;
            double lat0 = -50.0 + (i % 100);
            double r1 = r0 + 0.5;
            double lon1 = lon0 + 10.0;
            double lat1 = lat0 + 5.0;
            int cr = i & 255;
            int cg = (i * 3) & 255;
            sb.append("{\"type\":\"line\",\"thickness\":").append(t)
                    .append(",\"coordinates\":[[").append(r0).append(',').append(lon0).append(',').append(lat0)
                    .append("],[").append(r1).append(',').append(lon1).append(',').append(lat1)
                    .append("]],\"colors\":[[").append(cr).append(',').append(cg).append(",128,255]]}");

            List<Vec3> coords = List.of(
                    SunJSONTypes.convertCoord(r0, lon0, lat0),
                    SunJSONTypes.convertCoord(r1, lon1, lat1));
            List<byte[]> colors = new ArrayList<>(List.of(SunJSONTypes.convertColor(cr, cg, 128, 255)));
            expectedBufs.add(SunJSONTypes.getGeometryBuffer("line", coords, colors, t));
        }
        sb.append("]}");

        SunJSONTypes.GeometryCollection actual = SunJSON.process(sb.toString());
        SunJSONTypes.GeometryCollection expected = new SunJSONTypes.GeometryCollection(
                new JHVTime("2024-05-08T00:00:00"), null, expectedBufs);
        assertCollectionEqual(expected, actual);
    }

    private static void testDuplicateKeys() throws Exception {
        String json = """
                {
                  "type": "SunJSON",
                  "time": "2024-05-08T00:00:00",
                  "name": "first",
                  "name": "second",
                  "geometry": [
                    {"type": "line", "thickness": 0.001, "thickness": null, "coordinates": [[1.0, 0, 0], [2.0, 1, 1]], "colors": []},
                    {"type": "line", "thickness": 0.001, "thickness": 0.005, "coordinates": [[1.0, 0, 0], [2.0, 1, 1]], "colors": []}
                  ]
                }
                """;
        SunJSONTypes.GeometryCollection col = SunJSON.process(json);
        assertTrue("second".equals(col.name()), "Expected last duplicate name");
        HashMap<Double, DirectBufVertex> lines = linesMap(col);
        assertTrue(lines.size() == 1 && lines.containsKey(0.005), "Duplicate thickness: null must clear previous thickness");
    }

    private static void testRejections() throws Exception {
        String depth65 = "[".repeat(62) + "]".repeat(62);
        String[] invalid = {
                "{\"type\":\"Other\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\"}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":null}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"name\":123,\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[]} trailing",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08\n00:00:00\",\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":\"\\x\",\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":\"\\u123G\",\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":\"unterminated}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":01,\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":1.,\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":.5,\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":+1,\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":NaN,\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":-,\"geometry\":[]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"extra\":" + "[".repeat(70) + "]".repeat(70) + ",\"geometry\":[]}",
                // Malformed JSON syntax inside geometry objects must reject the whole document,
                // even after an early semantic error and regardless of root key order.
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[{\"type\":bogus}]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[{\"a\":[}]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[{\"coordinates\":false,\"extra\":bogus}]}",
                "{\"type\":\"SunJSON\",\"geometry\":[{\"coordinates\":false,\"extra\":bogus}],\"time\":\"2024-05-08T00:00:00\"}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[{\"type\":\"line\",\"thickness\":\"x\",\"coordinates\":[}]}",
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[{\"coordinates\":false,\"extra\":\"\\x\"}]}",
                // Document depth 65 rejected identically on both fast and fallback paths.
                "{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[{\"extra\":" + depth65 + "}]}",
                "{\"type\":\"SunJSON\",\"geometry\":[{\"extra\":" + depth65 + "}],\"time\":\"2024-05-08T00:00:00\"}",
                "[]",
        };
        for (String input : invalid) {
            boolean threw = false;
            try {
                SunJSON.process(input);
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            assertTrue(threw, "Expected rejection for: " + input);
        }

        // Non-UTF-8 (UTF-16BE with BOM) must be rejected consistently.
        byte[] utf16 = "\uFEFF{\"type\":\"SunJSON\",\"time\":\"2024-05-08T00:00:00\",\"geometry\":[]}"
                .getBytes(StandardCharsets.UTF_16BE);
        assertRejectedStream(utf16, "UTF-16BE input");
    }

    private static void assertRejectedStream(byte[] bytes, String label) throws Exception {
        boolean threw = false;
        try {
            SunJSON.process(new ByteArrayInputStream(bytes));
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue(threw, "Expected rejection for " + label);
    }

    private static void assertCollectionEqual(SunJSONTypes.GeometryCollection expected, SunJSONTypes.GeometryCollection actual) throws Exception {
        assertTrue(expected.time().equals(actual.time()), "Timestamp mismatch");
        HashMap<Double, DirectBufVertex> expLines = linesMap(expected);
        HashMap<Double, DirectBufVertex> actLines = linesMap(actual);
        assertTrue(expLines.keySet().equals(actLines.keySet()), "Line thickness buckets mismatch");
        for (Map.Entry<Double, DirectBufVertex> entry : expLines.entrySet()) {
            assertVertexBufferEqual(entry.getValue(), actLines.get(entry.getKey()), "line " + entry.getKey());
        }
        DirectBufVertex expPts = pointsBuffer(expected);
        DirectBufVertex actPts = pointsBuffer(actual);
        assertTrue((expPts == null) == (actPts == null), "Points presence mismatch");
        if (expPts != null)
            assertVertexBufferEqual(expPts, actPts, "points");
    }

    private static void assertVertexBufferEqual(DirectBufVertex expected, DirectBufVertex actual, String label) throws Exception {
        Field bufField = DirectBufVertex.class.getDeclaredField("buffer");
        bufField.setAccessible(true);
        ByteBuffer a = ((ByteBuffer) bufField.get(expected)).duplicate();
        ByteBuffer b = ((ByteBuffer) bufField.get(actual)).duplicate();
        assertTrue(a.limit() == b.limit(), label + " byte length mismatch: " + a.limit() + " vs " + b.limit());
        for (int i = 0; i < a.limit(); i++) {
            if (a.get(i) != b.get(i))
                throw new AssertionError(label + " differs at byte " + i + ": " + a.get(i) + " vs " + b.get(i));
        }
    }

    @SuppressWarnings("unchecked")
    private static HashMap<Double, DirectBufVertex> linesMap(SunJSONTypes.GeometryCollection col) throws Exception {
        Field field = SunJSONTypes.GeometryCollection.class.getDeclaredField("linesMap");
        field.setAccessible(true);
        return (HashMap<Double, DirectBufVertex>) field.get(col);
    }

    private static DirectBufVertex pointsBuffer(SunJSONTypes.GeometryCollection col) throws Exception {
        Field field = SunJSONTypes.GeometryCollection.class.getDeclaredField("pointsBuf");
        field.setAccessible(true);
        return (DirectBufVertex) field.get(col);
    }

    private static void assertTrue(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }

}
