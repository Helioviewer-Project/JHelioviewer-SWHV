package org.helioviewer.jhv.gui.status;

import javax.annotation.Nonnull;

import org.helioviewer.jhv.annotation.Annotations;
import org.helioviewer.jhv.astronomy.Carrington;
import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.math.FastFormat;
import org.helioviewer.jhv.math.MathUtils;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.opengl.GLRenderer;

// Shared scientific readouts; no widgets or UI subscriptions.
public final class StatusText {

    private static final int FIELD_WIDTH = 7;
    private static final String MISSING = String.format("%" + FIELD_WIDTH + "s", "--");
    private static final String NAN_DEGREES = MISSING + "°," + MISSING + "°";
    private static final String NAN_HPC = MISSING + "," + MISSING;
    private static final String NAN_POLAR = MISSING + "°," + MISSING + "☉";

    private final StringBuilder textBuffer = new StringBuilder(128);

    public String initialPosition() {
        return formatOrtho(Vec2.NAN, GridType.Viewpoint, 0, 0, 0, 0);
    }

    public String position(int x, int y) {
        return position(GLRenderer.getMapView(), Display.getActiveViewport(), x, y,
                GLRenderer.getDisplayedViewpoint(), DisplayController.getViewpointUpdate().dragAxis(), Annotations.getAnnotationData());
    }

    private String position(MapView mv, Viewport vp, int x, int y, Position viewpoint, Vec3 dragAxis, String annotation) {
        Vec2 coord = mv.mouseToMap(vp, x, y);

        if (mv.isHpc()) {
            return formatHpc(coord);
        } else if (mv.isLatitudinal()) {
            return formatLati(coord, mv.gridType());
        } else if (mv.isRadialWarp() || mv.isRectWarp()) {
            return formatAngleRadius(coord);
        } else {
            Vec3 v = mv.mouseToSky(vp, x, y);
            if (v == null) {
                return formatOrtho(Vec2.NAN, mv.gridType(), 0, 0, 0, 0);
            } else {
                String annStr = "";
                double r = Math.sqrt(v.x * v.x + v.y * v.y);

                String annData = annotation;
                if (annData != null)
                    annStr = annData;

                double zeta = viewpoint.distance - v.z;
                double px = (180 / Math.PI) * Math.atan2(v.x, zeta);
                double py = (180 / Math.PI) * Math.atan2(v.y, Math.sqrt(v.x * v.x + zeta * zeta));
                double pa = MathUtils.mapTo0To360((180 / Math.PI) * Math.atan2(v.y, v.x) - (dragAxis == Vec3.ZAxis ? 0 : 90)); // w.r.t. axis
                String ortho = formatOrtho(coord, mv.gridType(), r, pa, px, py);
                return annStr.isEmpty() ? ortho : annStr + " | " + ortho;
            }
        }
    }

    private static StringBuilder appendXY(StringBuilder sb, double p) {
        if (Math.abs(p) < 1) // accomodate SOLO
            FastFormat.appendInteger(sb, Math.round(3600 * p), FIELD_WIDTH, true).append('″');
        else
            appendDegrees(sb, p);
        return sb;
    }

    private static StringBuilder appendR(StringBuilder sb, double r) {
        if (r < 32 * Sun.Radius)
            FastFormat.appendFixed2(sb, r, FIELD_WIDTH, false).append("R☉");
        else
            FastFormat.appendFixed2(sb, r * Sun.MeanEarthDistanceInv, FIELD_WIDTH, false).append("au");
        return sb;
    }

    private static StringBuilder appendDegrees(StringBuilder sb, double value) {
        return FastFormat.appendFixed2(sb, value, FIELD_WIDTH, true).append('°');
    }

    private static void appendDegreePair(StringBuilder sb, Vec2 coord, GridType gridType) {
        appendDegrees(sb, gridType.displayLongitude(coord.x)).append(',');
        appendDegrees(sb, coord.y);
    }

    private String formatLati(@Nonnull Vec2 coord, GridType gridType) {
        StringBuilder sb = resetBuffer();
        sb.append("(φ,θ):(");
        if (coord == Vec2.NAN)
            sb.append(NAN_DEGREES);
        else
            appendDegreePair(sb, coord, gridType);
        return sb.append(')').toString();
    }

    private String formatHpc(@Nonnull Vec2 coord) {
        StringBuilder sb = resetBuffer();
        sb.append("(Tx,Ty):(");
        if (coord == Vec2.NAN) {
            sb.append(NAN_HPC);
        } else {
            appendXY(sb, coord.x).append(',');
            appendXY(sb, coord.y);
        }
        return sb.append(')').toString();
    }

    private String formatAngleRadius(@Nonnull Vec2 coord) {
        StringBuilder sb = resetBuffer();
        sb.append("(θ,ρ):(");
        if (coord == Vec2.NAN) {
            sb.append(NAN_POLAR);
        } else {
            appendDegrees(sb, coord.x).append(',');
            appendR(sb, coord.y);
        }
        return sb.append(')').toString();
    }

    private String formatOrtho(@Nonnull Vec2 coord, GridType gridType, double r, double pa, double px, double py) {
        StringBuilder sb = resetBuffer();
        sb.append("(ρ,ψ):(");
        appendR(sb, r).append(',');
        appendDegrees(sb, pa).append(") | (φ,θ):(");
        if (coord == Vec2.NAN)
            sb.append(NAN_DEGREES);
        else
            appendDegreePair(sb, coord, gridType);
        sb.append(") | (x,y):(");
        appendXY(sb, px).append(',');
        appendXY(sb, py);
        return sb.append(')').toString();
    }

    private StringBuilder resetBuffer() {
        textBuffer.setLength(0);
        return textBuffer;
    }

    public static String viewpoint(Position viewpoint) {
        StringBuilder sb = new StringBuilder(64);
        sb.append("CR: ");
        FastFormat.appendFixed2(sb, Carrington.time2CR(viewpoint.time), 0, false);
        sb.append(" D☉: ");
        FastFormat.appendFixed3(sb, viewpoint.distance * Sun.MeanEarthDistanceInv, 7, false);
        return sb.append("au |").toString();
    }

    public static String framerate(int fps) {
        return FastFormat.appendInteger(new StringBuilder("FPS: "), fps, 2, false).toString();
    }
}
