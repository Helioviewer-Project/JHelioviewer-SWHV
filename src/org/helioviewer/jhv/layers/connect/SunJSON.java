package org.helioviewer.jhv.layers.connect;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.time.JHVTime;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.ObjectReadContext;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.TokenStreamFactory;
import tools.jackson.core.json.JsonFactory;

// Parallel streaming parser for SunJSON geometry payloads backed by jackson-core.
final class SunJSON {

    private static final int MAX_DEPTH = 64;
    private static final BigDecimal COLOR_MAX = BigDecimal.valueOf(255);
    private static final JsonFactory ROOT_FACTORY = factory(MAX_DEPTH);
    // Geometry slices omit the enclosing root object and geometry array (depth 2).
    private static final JsonFactory SLICE_FACTORY = factory(MAX_DEPTH - 2);

    private static JsonFactory factory(int maxDepth) {
        return JsonFactory.builder()
                .disable(TokenStreamFactory.Feature.CHARSET_DETECTION)
                .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(maxDepth).build())
                .build();
    }

    private SunJSON() {}

    static SunJSONTypes.GeometryCollection process(String string) {
        return parseBytes(string.getBytes(StandardCharsets.UTF_8));
    }

    static SunJSONTypes.GeometryCollection process(InputStream input) throws IOException {
        return parseBytes(input.readAllBytes());
    }

    private static SunJSONTypes.GeometryCollection parseBytes(byte[] raw) {
        byte[] data = raw.length >= 3 && raw[0] == (byte) 0xEF && raw[1] == (byte) 0xBB && raw[2] == (byte) 0xBF
                ? Arrays.copyOfRange(raw, 3, raw.length)
                : raw;

        String type = null;
        String time = null;
        String name = null;
        int[] slices = null;
        int sliceCount = 0;

        try (JsonParser p = ROOT_FACTORY.createParser(ObjectReadContext.empty(), data)) {
            if (p.nextToken() != JsonToken.START_OBJECT)
                throw new IllegalArgumentException("Expected root object");

            while (p.nextToken() != JsonToken.END_OBJECT) {
                String field = p.currentName();
                JsonToken tok = p.nextToken();
                switch (field) {
                    case "type" -> type = readNullableString(p, tok, "type");
                    case "time" -> time = readNullableString(p, tok, "time");
                    case "name" -> name = readNullableString(p, tok, "name");
                    case "geometry" -> {
                        if (tok == JsonToken.VALUE_NULL) {
                            slices = null;
                            sliceCount = 0;
                        } else if (tok == JsonToken.START_ARRAY) {
                            int arrStart = (int) p.currentTokenLocation().getByteOffset();
                            int[] fast = scanTrailingGeometryArray(data, arrStart + 1);
                            if (fast != null)
                                return buildCollection(data, type, time, name, fast, fast.length / 2);

                            // Fallback when keys follow geometry or an element is not an object.
                            slices = new int[64];
                            sliceCount = 0;
                            while (p.nextToken() != JsonToken.END_ARRAY) {
                                if (p.currentToken() != JsonToken.START_OBJECT) {
                                    p.skipChildren();
                                    Log.error(new IllegalArgumentException("Expected geometry object"));
                                    continue;
                                }
                                int start = (int) p.currentTokenLocation().getByteOffset();
                                p.skipChildren();
                                int end = (int) p.currentLocation().getByteOffset();
                                if (sliceCount * 2 + 2 > slices.length)
                                    slices = Arrays.copyOf(slices, slices.length * 2);
                                slices[sliceCount * 2] = start;
                                slices[sliceCount * 2 + 1] = end;
                                sliceCount++;
                            }
                        } else {
                            throw new IllegalArgumentException("Expected geometry array");
                        }
                    }
                    default -> p.skipChildren();
                }
            }
            if (p.nextToken() != null)
                throw new IllegalArgumentException("Unexpected trailing content");
        } catch (JacksonException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }

        return buildCollection(data, type, time, name, slices, sliceCount);
    }

    // Fast structural scan for the common case where "geometry" is the final root key and holds objects.
    // Returns packed [start, end, ...] pairs if it reaches the closing root '}' cleanly, else null.
    @Nullable
    private static int[] scanTrailingGeometryArray(byte[] data, int pos) {
        int n = data.length;
        int[] slices = new int[64];
        int count = 0;

        pos = skipWs(data, pos);
        if (pos < n && data[pos] == ']') {
            pos++;
        } else {
            while (true) {
                pos = skipWs(data, pos);
                if (pos >= n || data[pos] != '{')
                    return null;
                int start = pos;
                int depth = 0;
                while (pos < n) {
                    byte b = data[pos++];
                    if (b == '"') {
                        boolean closed = false;
                        while (pos < n) {
                            byte c = data[pos++];
                            if (c == '"') {
                                closed = true;
                                break;
                            }
                            if (c == '\\') {
                                if (pos >= n)
                                    return null;
                                pos++;
                            }
                        }
                        if (!closed)
                            return null;
                    } else if (b == '{') {
                        depth++;
                    } else if (b == '}') {
                        if (--depth == 0)
                            break;
                    }
                }
                if (depth != 0)
                    return null;
                if (count * 2 + 2 > slices.length)
                    slices = Arrays.copyOf(slices, slices.length * 2);
                slices[count * 2] = start;
                slices[count * 2 + 1] = pos;
                count++;

                pos = skipWs(data, pos);
                if (pos < n && data[pos] == ',') {
                    pos++;
                } else if (pos < n && data[pos] == ']') {
                    pos++;
                    break;
                } else {
                    return null;
                }
            }
        }

        pos = skipWs(data, pos);
        if (pos >= n || data[pos] != '}')
            return null;
        if (skipWs(data, pos + 1) != n)
            return null;
        return Arrays.copyOf(slices, count * 2);
    }

    private static int skipWs(byte[] data, int pos) {
        while (pos < data.length) {
            byte b = data[pos];
            if (b == ' ' || b == '\n' || b == '\r' || b == '\t')
                pos++;
            else
                break;
        }
        return pos;
    }

    private static SunJSONTypes.GeometryCollection buildCollection(
            byte[] data, @Nullable String type, @Nullable String time, @Nullable String name,
            @Nullable int[] slices, int sliceCount) {
        if (!"SunJSON".equals(type))
            throw new IllegalArgumentException("Unknown type: " + type);
        if (time == null)
            throw new IllegalArgumentException("Missing time");
        if (slices == null)
            throw new IllegalArgumentException("Missing geometry");

        JHVTime jhvTime = new JHVTime(time);
        String resolvedName = name == null || name.isBlank() ? null : name.strip();
        if (sliceCount == 0)
            return new SunJSONTypes.GeometryCollection(jhvTime, resolvedName, List.of());

        SunJSONTypes.GeometryBuffer[] buffers = new SunJSONTypes.GeometryBuffer[sliceCount];
        AtomicReference<JacksonException> syntaxError = new AtomicReference<>();
        if (sliceCount == 1) {
            buffers[0] = parseSlice(data, slices[0], slices[1], syntaxError);
        } else {
            IntStream.range(0, sliceCount).parallel().forEach(i -> {
                if (syntaxError.get() == null)
                    buffers[i] = parseSlice(data, slices[i * 2], slices[i * 2 + 1], syntaxError);
            });
        }
        JacksonException syntax = syntaxError.get();
        if (syntax != null)
            throw new IllegalArgumentException(syntax.getMessage(), syntax);

        List<SunJSONTypes.GeometryBuffer> list = new ArrayList<>(sliceCount);
        for (SunJSONTypes.GeometryBuffer buffer : buffers) {
            if (buffer != null)
                list.add(buffer);
        }
        return new SunJSONTypes.GeometryCollection(jhvTime, resolvedName, list);
    }

    @Nullable
    private static SunJSONTypes.GeometryBuffer parseSlice(
            byte[] data, int start, int end, AtomicReference<JacksonException> syntaxError) {
        try (JsonParser p = SLICE_FACTORY.createParser(ObjectReadContext.empty(), data, start, end - start)) {
            p.nextToken();
            try {
                SunJSONTypes.GeometryBuffer buffer = parseGeometry(p);
                if (p.nextToken() != null)
                    throw new IllegalArgumentException("Unexpected trailing content in geometry object");
                return buffer;
            } catch (IllegalArgumentException e) {
                // Drain remaining tokens so malformed JSON after an early semantic error still fails the document.
                while (p.nextToken() != null) {
                    // Drain only; JacksonException escapes to the outer catch.
                }
                Log.error(e);
                return null;
            }
        } catch (JacksonException e) {
            syntaxError.compareAndSet(null, e);
            return null;
        } catch (Exception e) {
            Log.error(e);
            return null;
        }
    }

    private static SunJSONTypes.GeometryBuffer parseGeometry(JsonParser p) {
        if (p.currentToken() != JsonToken.START_OBJECT)
            throw new IllegalArgumentException("Expected geometry object");

        String type = null;
        List<Vec3> coords = null;
        List<byte[]> colors = null;
        double thickness = 0;
        boolean hasThickness = false;

        while (p.nextToken() != JsonToken.END_OBJECT) {
            String field = p.currentName();
            JsonToken tok = p.nextToken();
            switch (field) {
                case "type" -> type = readNullableString(p, tok, "geometry type");
                case "coordinates" -> coords = parseCoordinates(p, tok);
                case "colors" -> colors = parseColors(p, tok);
                case "thickness" -> {
                    if (tok == JsonToken.VALUE_NULL) {
                        hasThickness = false;
                    } else if (tok == JsonToken.VALUE_NUMBER_FLOAT || tok == JsonToken.VALUE_NUMBER_INT) {
                        thickness = p.getDoubleValue();
                        if (!Double.isFinite(thickness))
                            throw new IllegalArgumentException("Non-finite thickness");
                        hasThickness = true;
                    } else {
                        throw new IllegalArgumentException("Expected numeric thickness");
                    }
                }
                default -> p.skipChildren();
            }
        }

        if (type == null)
            throw new IllegalArgumentException("Missing geometry type");
        if (coords == null)
            throw new IllegalArgumentException("Missing coordinates");
        if (colors == null)
            throw new IllegalArgumentException("Missing colors");
        if (!hasThickness)
            throw new IllegalArgumentException("Missing thickness");

        return SunJSONTypes.getGeometryBuffer(type, coords, colors, Math.clamp(thickness, 1e-5, 1e-1));
    }

    @Nullable
    private static List<Vec3> parseCoordinates(JsonParser p, JsonToken tok) {
        if (tok == JsonToken.VALUE_NULL)
            return null;
        if (tok != JsonToken.START_ARRAY)
            throw new IllegalArgumentException("Expected coordinates array");

        List<Vec3> coords = new ArrayList<>();
        while (p.nextToken() != JsonToken.END_ARRAY) {
            if (p.currentToken() != JsonToken.START_ARRAY)
                throw new IllegalArgumentException("Coordinate length not 3");
            double r = nextFiniteDouble(p);
            double lon = nextFiniteDouble(p);
            double lat = nextFiniteDouble(p);
            if (p.nextToken() != JsonToken.END_ARRAY)
                throw new IllegalArgumentException("Coordinate length not 3");
            coords.add(SunJSONTypes.convertCoord(r, lon, lat));
        }
        return coords;
    }

    @Nullable
    private static List<byte[]> parseColors(JsonParser p, JsonToken tok) {
        if (tok == JsonToken.VALUE_NULL)
            return null;
        if (tok != JsonToken.START_ARRAY)
            throw new IllegalArgumentException("Expected colors array");

        List<byte[]> colors = new ArrayList<>();
        while (p.nextToken() != JsonToken.END_ARRAY) {
            if (p.currentToken() != JsonToken.START_ARRAY)
                throw new IllegalArgumentException("Color length not 4");
            int r = nextColorInt(p);
            int g = nextColorInt(p);
            int b = nextColorInt(p);
            int a = nextColorInt(p);
            if (p.nextToken() != JsonToken.END_ARRAY)
                throw new IllegalArgumentException("Color length not 4");
            colors.add(SunJSONTypes.convertColor(r, g, b, a));
        }
        return colors;
    }

    @Nullable
    private static String readNullableString(JsonParser p, JsonToken tok, String field) {
        if (tok == JsonToken.VALUE_NULL)
            return null;
        if (tok != JsonToken.VALUE_STRING)
            throw new IllegalArgumentException("Expected string for " + field);
        return p.getString();
    }

    private static double nextFiniteDouble(JsonParser p) {
        JsonToken tok = p.nextToken();
        if (tok == JsonToken.END_ARRAY)
            throw new IllegalArgumentException("Coordinate length not 3");
        if (tok != JsonToken.VALUE_NUMBER_FLOAT && tok != JsonToken.VALUE_NUMBER_INT)
            throw new IllegalArgumentException("Expected numeric coordinate");
        double v = p.getDoubleValue();
        if (!Double.isFinite(v))
            throw new IllegalArgumentException("Non-finite coordinate");
        return v;
    }

    private static int nextColorInt(JsonParser p) {
        JsonToken tok = p.nextToken();
        if (tok == JsonToken.END_ARRAY)
            throw new IllegalArgumentException("Color length not 4");
        if (tok == JsonToken.VALUE_NUMBER_INT) {
            return switch (p.getNumberType()) {
                case INT -> p.getIntValue();
                case LONG -> {
                    long v = p.getLongValue();
                    yield v <= 0 ? 0 : (v >= 255 ? 255 : (int) v);
                }
                default -> p.getBigIntegerValue().signum() <= 0 ? 0 : 255;
            };
        }
        if (tok == JsonToken.VALUE_NUMBER_FLOAT) {
            BigDecimal bd = p.getDecimalValue();
            if (bd.stripTrailingZeros().scale() > 0)
                throw new IllegalArgumentException("Color component is not an integer: " + bd);
            if (bd.signum() <= 0)
                return 0;
            if (bd.compareTo(COLOR_MAX) >= 0)
                return 255;
            return bd.intValue();
        }
        throw new IllegalArgumentException("Expected integer color component");
    }

}
