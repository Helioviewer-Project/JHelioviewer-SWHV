package org.helioviewer.jhv.layers.viewpoint;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.PositionLoad;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.opengl.GLText;
import org.helioviewer.jhv.opengl.SdfTextRenderer;

import org.joml.Intersectionf;
import org.joml.Vector2f;

public final class ViewpointObjectNames {

    private static final float[] DARK_TEXT = {.15f, .15f, .15f, 1};
    private static final float[] LIGHT_TEXT = {.92f, .92f, .92f, 1};
    private static final float[] LIGHT_SHADOW = {.7f, .7f, .7f, .7f};
    private static final byte[] DARK_LEADER = Colors.bytes(64, 64, 64, 128);
    private static final byte[] LIGHT_LEADER = Colors.bytes(192, 192, 192, 145);
    private static final int PLACEMENT_BANDS = 6;

    private record Anchor(String name, float x, float y, boolean reference) {}
    private record Label(Anchor anchor, float x, float y, float width, boolean displaced) {}

    private final GLSLLine leaders = new GLSLLine(true);
    private final BufVertex leaderBuf = new BufVertex();
    private final ArrayList<Anchor> anchors = new ArrayList<>();
    private final ArrayList<Label> labels = new ArrayList<>();
    private final Vector2f hit = new Vector2f();
    private Viewport drawnViewport;
    private float markerRadius;

    public void init() {
        leaders.init();
    }

    public void dispose() {
        clear();
        leaders.dispose();
    }

    public void clear() {
        drawnViewport = null;
        anchors.clear();
        labels.clear();
    }

    public void prepare(List<ViewpointOrbitGeometry.Marker> markers, @Nullable PositionLoad reference, MapView mv, Viewport vp,
                        Quat orbitFrameRotation, double pointFactor) {
        clear();
        if (!mv.isOrthographic())
            return;

        Quat rotation = Quat.rotateWithConjugate(mv.viewRotation(), orbitFrameRotation);
        double width = mv.cameraWidth(vp);
        double scale = vp.height / width;
        // Match Transform.ortho's depth clip for point centers.
        double clip = (float) (width < 32 ? 32 * Sun.Radius : 50 * Sun.MeanEarthDistance);
        // Match point.vert's 1 px minimum radius floor.
        markerRadius = Math.max(1f, (float) (0.5 * ViewpointOrbitGeometry.SIZE_PLANET * pointFactor));
        // At the edge the point shader can round the outer antialiased fringe to zero.
        double visibleRadius = markerRadius - 0.125;
        double radiusSquared = visibleRadius * visibleRadius;
        double[] point = new double[3];
        for (ViewpointOrbitGeometry.Marker marker : markers) {
            point[0] = marker.x();
            point[1] = marker.y();
            point[2] = marker.z();
            rotation.qxv(point, point);
            double x = vp.width / 2.0 + (point[0] + mv.cameraTranslationX()) * scale;
            double y = vp.height / 2.0 + (point[1] + mv.cameraTranslationY()) * scale;
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(point[2]) || Math.abs(point[2]) > clip)
                continue;
            if (x < 0 || x > vp.width || y < 0 || y > vp.height) {
                // A marker centered outside the viewport must still cover a pixel inside it.
                double pixelDx = x - Math.clamp(Math.floor(x) + 0.5, 0.5, vp.width - 0.5);
                double pixelDy = y - Math.clamp(Math.floor(y) + 0.5, 0.5, vp.height - 0.5);
                if (pixelDx * pixelDx + pixelDy * pixelDy >= radiusSquared)
                    continue;
            }
            anchors.add(new Anchor(marker.load().target().toString(), (float) x, (float) y, marker.load() == reference));
        }
        drawnViewport = vp;
    }

    public void render(Viewport vp, float pixelScale) {
        if (drawnViewport != vp || anchors.isEmpty()) {
            clear();
            return;
        }

        SdfTextRenderer text = GLText.renderer();
        float size = 12 * pixelScale;
        float textScale = size / text.getFontSize();
        float height = 1.1f * size + 2 * pixelScale;
        labels.clear();
        byte[] leaderColor = Display.whiteBackground ? DARK_LEADER : LIGHT_LEADER;
        for (Anchor anchor : anchors) {
            float width = text.measureWidth(anchor.name) * textScale + 2 * pixelScale;
            labels.add(place(anchor, width, height, pixelScale, vp));
            if (anchor.reference)
                putReferenceRing(anchor, markerRadius + 2 * pixelScale, leaderColor);
        }

        for (Label label : labels) {
            if (!label.displaced)
                continue;
            float endX = Math.clamp(label.anchor.x, label.x, label.x + label.width);
            float endY = Math.clamp(label.anchor.y, label.y, label.y + height);
            float dx = endX - label.anchor.x;
            float dy = endY - label.anchor.y;
            float distance = (float) Math.hypot(dx, dy);
            if (distance <= markerRadius + 4 * pixelScale)
                continue;
            float start = (markerRadius + (label.anchor.reference ? 3 : 1) * pixelScale) / distance;
            float startX = label.anchor.x + dx * start;
            float startY = label.anchor.y + dy * start;
            if (crossesOtherName(label, height, pixelScale, startX, startY, endX, endY))
                continue;
            leaderBuf.startLine(startX, startY, 0, 1, leaderColor);
            leaderBuf.putVertex(endX, endY, 0, 1, leaderColor);
            leaderBuf.endLine();
        }
        leaders.uploadAndClear(leaderBuf);

        text.beginRendering(vp.width, vp.height);
        leaders.renderLine(vp, 2 * pixelScale / vp.height);
        text.setColor(Display.whiteBackground ? LIGHT_SHADOW : GLText.SHADOW_COLOR);
        for (Label label : labels)
            text.draw(label.anchor.name, label.x + 2 * pixelScale, label.y + .25f * size, 0, textScale);
        text.setColor(Display.whiteBackground ? DARK_TEXT : LIGHT_TEXT);
        for (Label label : labels)
            text.draw(label.anchor.name, label.x + pixelScale, label.y + pixelScale + .25f * size, 0, textScale);
        text.endRendering();
        clear();
    }

    private void putReferenceRing(Anchor anchor, float radius, byte[] color) {
        int segments = 32;
        leaderBuf.startLine(anchor.x + radius, anchor.y, 0, 1, color);
        for (int i = 1; i < segments; i++) {
            double angle = 2 * Math.PI * i / segments;
            leaderBuf.putVertex(anchor.x + (float) (radius * Math.cos(angle)), anchor.y + (float) (radius * Math.sin(angle)), 0, 1, color);
        }
        leaderBuf.putVertex(anchor.x + radius, anchor.y, 0, 1, color);
        leaderBuf.endLine();
    }

    private boolean crossesOtherName(Label owner, float height, float margin,
                                     float startX, float startY, float endX, float endY) {
        for (Label label : labels) {
            if (label == owner)
                continue;
            if (Intersectionf.intersectLineSegmentAar(startX, startY, endX, endY,
                    label.x - margin, label.y - margin, label.x + label.width + margin, label.y + height + margin, hit) != Intersectionf.OUTSIDE)
                return true;
        }
        return false;
    }

    private Label place(Anchor anchor, float width, float height, float pixelScale, Viewport vp) {
        float gap = markerRadius + 3 * pixelScale;
        float rightX = anchor.x + gap;
        float leftX = anchor.x - gap - width;
        float centerX = anchor.x - width / 2;
        float midY = anchor.y - height / 2;
        float maxX = Math.max(pixelScale, vp.width - width - pixelScale);
        float maxY = Math.max(pixelScale, vp.height - height - pixelScale);

        float bestOverlap = Float.POSITIVE_INFINITY;
        float bestX = 0;
        float bestY = 0;
        boolean bestDisplaced = false;

        // Try left/right of the marker first, then outward bands above/below.
        for (int band = 0; band <= PLACEMENT_BANDS; band++) {
            int count = band == 0 ? 2 : 6;
            float dy = band * (height + 2 * pixelScale);
            float vGap = gap + (band - 1) * (height + 2 * pixelScale);
            for (int side = 0; side < count; side++) {
                float x = switch (side) {
                    case 0, 2 -> rightX;
                    case 1, 3 -> leftX;
                    default -> centerX;
                };
                float y = switch (side) {
                    case 0, 1 -> midY + dy;
                    case 2, 3 -> midY - dy;
                    case 4 -> anchor.y + vGap;
                    default -> anchor.y - vGap - height;
                };
                float clampedX = Math.clamp(x, pixelScale, maxX);
                float clampedY = Math.clamp(y, pixelScale, maxY);
                float overlap = 0;
                for (Label label : labels)
                    overlap += overlap(clampedX, clampedY, width, height, label.x - pixelScale, label.y - pixelScale,
                            label.width + 2 * pixelScale, height + 2 * pixelScale);
                for (Anchor marker : anchors)
                    overlap += overlap(clampedX, clampedY, width, height, marker.x - markerRadius, marker.y - markerRadius,
                            2 * markerRadius, 2 * markerRadius);
                if (overlap < bestOverlap) {
                    bestOverlap = overlap;
                    bestX = clampedX;
                    bestY = clampedY;
                    bestDisplaced = band > 0 || Math.abs(x - clampedX) > pixelScale || Math.abs(y - clampedY) > pixelScale;
                    if (overlap == 0)
                        return new Label(anchor, bestX, bestY, width, bestDisplaced);
                }
            }
        }
        return new Label(anchor, bestX, bestY, width, bestDisplaced);
    }

    private static float overlap(float x, float y, float width, float height,
                                 float otherX, float otherY, float otherWidth, float otherHeight) {
        return Math.max(0, Math.min(x + width, otherX + otherWidth) - Math.max(x, otherX))
                * Math.max(0, Math.min(y + height, otherY + otherHeight) - Math.max(y, otherY));
    }
}
