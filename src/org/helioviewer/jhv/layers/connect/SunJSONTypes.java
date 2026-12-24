package org.helioviewer.jhv.layers.connect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.math.SphericalCoords;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.DirectBufVertex;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.opengl.GLSLPoint;
import org.helioviewer.jhv.time.JHVTime;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.Multimaps;

public class SunJSONTypes {

    public static class GeometryCollection {

        private final JHVTime time;
        private final @Nullable String name;
        private final HashMap<Double, DirectBufVertex> linesMap = new HashMap<>();
        private final DirectBufVertex pointsBuf;

        GeometryCollection(JHVTime _time, @Nullable String _name, List<GeometryBuffer> bufList) {
            time = _time;
            name = _name;

            // accelerate drawing by combining vertices
            List<BufVertex> pointsList = new ArrayList<>();
            ArrayListMultimap<Double, BufVertex> linesWidths = ArrayListMultimap.create();
            for (GeometryBuffer buf : bufList) {
                if (buf.type == BufType.line) { // lines separated into lists per thickness
                    linesWidths.put(buf.thickness, buf.vexBuf);
                } else { // points together in list
                    pointsList.add(buf.vexBuf);
                }
            }
            Multimaps.asMap(linesWidths).forEach((w, l) -> linesMap.put(w, new DirectBufVertex(l)));
            pointsBuf = pointsList.isEmpty() ? null : new DirectBufVertex(pointsList);
        }

        public JHVTime time() {
            return time;
        }

        @Nullable
        public String name() {
            return name;
        }

        public void render(GLSLLine lines, GLSLPoint points, Viewport vp, double factor) {
            linesMap.forEach((thickness, vexBuf) -> {
                lines.upload(vexBuf);
                lines.renderLine(vp, thickness * factor * 0.5e-2 /* TBD */);
            });
            if (pointsBuf != null) {
                points.upload(pointsBuf);
                points.renderPoints(vp, factor);
            }
        }
    }

    /**/
    record GeometryBuffer(BufType type, double thickness, BufVertex vexBuf) {}

    /**/
    private enum BufType {point, line} // type in BufVertex

    /**/
    static Vec3 convertCoord(double r, double lon, double lat) {
        if (r < 1)
            Log.warn("Radius < 1: " + r + ' ' + lon + ' ' + lat);
        return SphericalCoords.vec3(r, Math.toRadians(lon), Math.toRadians(lat));
    }

    /**/
    static byte[] convertColor(int r, int g, int b, int a) {
        return Colors.bytes(
                Math.clamp(r, 0, 255),
                Math.clamp(g, 0, 255),
                Math.clamp(b, 0, 255),
                Math.clamp(a, 0, 255));
    }

    private enum GeometryType {point, line, ellipse} // type in JSON

    /**/
    static GeometryBuffer getGeometryBuffer(String typeString, List<Vec3> coordinates, List<byte[]> colors, double thickness) {
        GeometryType type = GeometryType.valueOf(typeString);

        if (colors.isEmpty())
            colors.add(Colors.Green.bytes());
        validateCoordinates(type, coordinates);

        BufVertex vexBuf = getVertices(type, coordinates, colors, thickness);
        return new GeometryBuffer(type == GeometryType.point ? BufType.point : BufType.line, thickness, vexBuf);
    }

    private static void validateCoordinates(GeometryType type, List<Vec3> coords) {
        int coordsSize = coords.size();
        switch (type) {
            case point -> {
                if (coordsSize < 1)
                    throw new IllegalArgumentException("Point type needs at least one coordinate");
            }
            case line -> {
                if (coordsSize < 2)
                    throw new IllegalArgumentException("Line type needs at least two coordinates");
            }
            case ellipse -> {
                if (coordsSize != 3)
                    throw new IllegalArgumentException("Ellipse type needs exactly three coordinates");
            }
        }
    }

    private static BufVertex getVertices(GeometryType type, List<Vec3> coordinates, List<byte[]> colors, double thickness) {
        return switch (type) {
            case point -> getVerticesPoint(coordinates, colors, thickness);
            case line -> getVerticesLine(coordinates, colors);
            case ellipse -> getVerticesEllipse(coordinates, colors);
        };
    }

    private static BufVertex getVerticesPoint(List<Vec3> coordinates, List<byte[]> colors, double thickness) {
        int num = coordinates.size();
        BufVertex vexBuf = new BufVertex(num);

        float pointSize = (float) (2 * thickness);
        for (int i = 0; i < num; i++) {
            Vec3 v = coordinates.get(i);
            vexBuf.putVertex((float) v.x, (float) v.y, (float) v.z, pointSize, colors.get(Math.min(i, colors.size() - 1)));
        }
        return vexBuf;
    }

    private static BufVertex getVerticesLine(List<Vec3> coordinates, List<byte[]> colors) {
        int num = coordinates.size();
        BufVertex vexBuf = new BufVertex(num + 2);

        Vec3 v = coordinates.getFirst();
        vexBuf.startLine(v, colors.getFirst());
        for (int i = 1; i < num; i++) {
            vexBuf.putVertex(coordinates.get(i), colors.get(Math.min(i, colors.size() - 1)));
        }
        vexBuf.endLine();
        return vexBuf;
    }

    private static final int SUBDIVISIONS = 360;

    private static BufVertex getVerticesEllipse(List<Vec3> coordinates, List<byte[]> colors) {
        BufVertex vexBuf = new BufVertex(SUBDIVISIONS + 3);

        Vec3 c = coordinates.get(0);
        Vec3 u = coordinates.get(1);
        Vec3 v = coordinates.get(2);
        Vec3 du = new Vec3(u.x - c.x, u.y - c.y, u.z - c.z);
        Vec3 dv = new Vec3(v.x - c.x, v.y - c.y, v.z - c.z);
        byte[] color = colors.getFirst();

        for (int i = 0; i <= SUBDIVISIONS; i++) {
            double a = 2 * Math.PI * i / SUBDIVISIONS;
            double cost = Math.cos(a);
            double sint = Math.sin(a);

            double x = c.x + cost * du.x + sint * dv.x;
            double y = c.y + cost * du.y + sint * dv.y;
            double z = c.z + cost * du.z + sint * dv.z;
            if (i == 0)
                vexBuf.startLine((float) x, (float) y, (float) z, 1, color);
            else
                vexBuf.putVertex((float) x, (float) y, (float) z, 1, color);
        }
        vexBuf.endLine();
        return vexBuf;
    }

}
