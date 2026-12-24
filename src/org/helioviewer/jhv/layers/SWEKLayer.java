package org.helioviewer.jhv.layers;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.MapScale;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.display.ViewportMath;
import org.helioviewer.jhv.event.EventGeometry;
import org.helioviewer.jhv.event.RelatedEvents;
import org.helioviewer.jhv.event.SWEKConfig;
import org.helioviewer.jhv.event.SWEKGroup;
import org.helioviewer.jhv.event.SWEKSession;
import org.helioviewer.jhv.event.SolarEvent;
import org.helioviewer.jhv.event.sources.HEKHandler;
import org.helioviewer.jhv.input.InputController;
import org.helioviewer.jhv.input.InputMouseListener;
import org.helioviewer.jhv.input.PointerEvent;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.math.MathUtils;
import org.helioviewer.jhv.math.PolarBasis;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.movie.Player;
import org.helioviewer.jhv.opengl.BufCoord;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.GL;
import org.helioviewer.jhv.opengl.GLRenderer;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.opengl.GLSLTexture;
import org.helioviewer.jhv.opengl.GLText;
import org.helioviewer.jhv.opengl.GLTexture;
import org.helioviewer.jhv.time.TimeListener;
import org.helioviewer.jhv.timelines.EventTimelineLayer;

import org.json.JSONObject;

public final class SWEKLayer extends AbstractLayer implements SWEKSession.Listener, TimeListener.Range, InputMouseListener {
    private record ActiveEvent(RelatedEvents relatedEvents, SolarEvent event) {}

    // Toolkit part of canvas hover: the hand cursor and the event information window.
    public interface CanvasUi {
        void setHand(boolean hand);

        void open(RelatedEvents related, SolarEvent event, PointerEvent e);
    }

    private record Hover(RelatedEvents events, int x, int y, long time) {}

    private static final int DIVPOINTS = 10;
    private static final double LINEWIDTH = GLSLLine.LINEWIDTH_BASIC;
    private static final double LINEWIDTH_HIGHLIGHT = 2 * LINEWIDTH;
    private static final double POLYGON_RADIUS = Sun.Radius * 1.01;
    private static final double CACTUS_START_RADIUS = 2.4;

    private final HashMap<String, GLTexture> iconCacheId = new HashMap<>();
    private static final double ICON_ALPHA = 0.7;
    private static final double ICON_SIZE = 0.1;
    private static final double ICON_SIZE_HIGHLIGHTED = 0.16;

    private static final float[][] texCoord = {{0, 1}, {1, 1}, {0, 0}, {1, 0}};

    public static final SWEKSession SESSION = new SWEKSession(SWEKConfig.load(Map.of("HEK", new HEKHandler())));

    static {
        SWEKIconImages.load(SESSION.catalog().getGroups());
    }

    @Nullable
    private static CanvasUi ui;
    @Nullable
    private Hover hover;
    private boolean icons = true;
    private boolean images = true;

    private final GLSLLine lineEvent = new GLSLLine(true);
    private final BufVertex bufEvent = new BufVertex();
    private final GLSLLine lineThick = new GLSLLine(true);
    private final BufVertex bufThick = new BufVertex();

    private final GLSLTexture glslTexture = new GLSLTexture();
    private final BufCoord texBuf = new BufCoord(4 * 8);
    private final ArrayList<ActiveEvent> iconEvents = new ArrayList<>();

    private long cachedEventsTime = Long.MIN_VALUE;
    private List<ActiveEvent> cachedActiveEvents = List.of();

    public SWEKLayer(JSONObject jo) {
        if (jo != null) {
            icons = jo.optBoolean("icons", icons);
            images = jo.optBoolean("images", images);
        } else
            setEnabled(true);
    }

    public static void setUi(CanvasUi _ui) {
        ui = _ui;
    }

    @Override
    public void serialize(JSONObject jo) {
        jo.put("icons", icons);
        jo.put("images", images);
    }

    private boolean bindTexture(SWEKGroup group) {
        String key = group.getIconKey();
        GLTexture tex = iconCacheId.get(key);
        if (tex == null) {
            SWEKIconImages.Pixels pixels = SWEKIconImages.full(key);
            if (pixels == null)
                return false;

            tex = new GLTexture(GL.TEXTURE_2D);
            try {
                if (!tex.upload2D(GLTexture.Format.RGBA8, pixels.width(), pixels.height(), GL.LINEAR_MIPMAP_LINEAR, GL.LINEAR,
                        GL.CLAMP_TO_EDGE, GL.CLAMP_TO_EDGE, ByteBuffer.wrap(pixels.rgba()))) {
                    tex.delete();
                    return false;
                }
            } catch (RuntimeException | Error e) {
                tex.delete();
                throw e;
            }
            iconCacheId.put(key, tex);
        }
        tex.bind(GLTexture.Unit.THREE);
        return true;
    }

    private static double cactusDistance(SolarEvent evt, long timestamp) {
        return CACTUS_START_RADIUS + evt.getCMEParameters().speedKmPerSecond() * (timestamp - evt.start) / Sun.RadiusMeter;
    }

    private static void drawInterpolated(int mres, double r_start, double r_end, double t_start, double t_end, Quat q, byte[] color, BufVertex vexBuf) {
        int steps = Math.max(1, mres);
        for (int i = 0; i <= steps; i++) {
            double alpha = 1. - i / (double) steps;
            double r = alpha * r_start + (1 - alpha) * r_end;
            double theta = alpha * t_start + (1 - alpha) * t_end;

            Vec3 res = q.rotateInverseVector(PolarBasis.vec3(r, theta));

            if (i == 0)
                vexBuf.startLine(res, color);
            else
                vexBuf.putVertex(res, color);
        }
        vexBuf.endLine();
    }

    private void drawCactusArc(RelatedEvents relatedEvents, SolarEvent evt, long timestamp) {
        double angularWidthDegree = evt.getCMEParameters().angularWidthDegree();
        double angularWidth = Math.toRadians(angularWidthDegree);
        double principalAngleDegree = evt.getCMEParameters().principalAngleDegree();
        double principalAngle = Math.toRadians(principalAngleDegree);
        double distSun = cactusDistance(evt, timestamp);
        int lineResolution = 2;
        int angularResolution = (int) (angularWidthDegree / 2);

        Quat q = evt.getCMEParameters().earthView();
        double thetaStart = principalAngle - angularWidth / 2.;
        double thetaEnd = principalAngle + angularWidth / 2.;

        BufVertex vexBuf = SESSION.isHighlighted(relatedEvents) ? bufThick : bufEvent;
        byte[] color = Colors.bytes(relatedEvents.getColor());

        drawInterpolated(angularResolution, distSun, distSun, thetaStart, thetaEnd, q, color, vexBuf);
        drawInterpolated(lineResolution, CACTUS_START_RADIUS, distSun + 0.05, thetaStart, thetaStart, q, color, vexBuf);
        drawInterpolated(lineResolution, CACTUS_START_RADIUS, distSun + 0.05, principalAngle, principalAngle, q, color, vexBuf);
        drawInterpolated(lineResolution, CACTUS_START_RADIUS, distSun + 0.05, thetaEnd, thetaEnd, q, color, vexBuf);

        if (icons) {
            double sz = SESSION.isHighlighted(relatedEvents) ? ICON_SIZE_HIGHLIGHTED : ICON_SIZE;
            for (float[] el : texCoord) {
                double deltatheta = sz / distSun * (el[0] * 2 - 1);
                double deltar = sz * (el[1] * 2 - 1);
                double r = distSun - deltar;
                double theta = principalAngle - deltatheta;

                texBuf.putCoord(q.rotateInverseVector(PolarBasis.vec3(r, theta)), el);
            }
        }
    }

    private void drawPolygon(MapView mv, Viewport vp, RelatedEvents relatedEvents, SolarEvent evt) {
        EventGeometry pi = evt.getPositionInformation();
        if (pi == null)
            return;

        float[] points = pi.getBoundBox();
        if (points.length == 0) {
            return;
        }

        BufVertex vexBuf = SESSION.isHighlighted(relatedEvents) ? bufThick : bufEvent;
        byte[] color = Colors.bytes(relatedEvents.getColor());

        // draw bounds
        int plen = points.length / 3;
        for (int i = 1; i < plen; i++) {
            int previous = 3 * (i - 1), current = 3 * i;
            for (int j = 0; j <= DIVPOINTS; j++) {
                double alpha = 1. - j / (double) DIVPOINTS;
                double xnew = alpha * points[previous] + (1 - alpha) * points[current];
                double ynew = alpha * points[previous + 1] + (1 - alpha) * points[current + 1];
                double znew = alpha * points[previous + 2] + (1 - alpha) * points[current + 2];
                double r = Math.sqrt(xnew * xnew + ynew * ynew + znew * znew);
                vertices.set(j, new Vec3(xnew / r, ynew / r, znew / r));
            }
            mv.emitMapLine(vp, vertices, POLYGON_RADIUS, color, vexBuf);
        }
    }

    private final List<Vec3> vertices = fixedSizeVertices(DIVPOINTS + 1);

    private static List<Vec3> fixedSizeVertices(int size) {
        List<Vec3> vertices = new ArrayList<>(size);
        for (int i = 0; i < size; i++)
            vertices.add(Vec3.ZERO);
        return vertices;
    }

    private void drawImage3d(double x, double y, double z, double width, double height) {
        Vec3 targetDir = new Vec3(x, y, z);
        Quat q = Quat.rotate(Quat.createAxisY(Math.atan2(x, z)), Quat.createAxisX(-Math.asin(y / targetDir.length())));

        double width2 = width / 2.;
        double height2 = height / 2.;
        Vec3 r0 = q.rotateVector(new Vec3(-width2, -height2, 0));
        Vec3 r1 = q.rotateVector(new Vec3(width2, -height2, 0));
        Vec3 r2 = q.rotateVector(new Vec3(-width2, height2, 0));
        Vec3 r3 = q.rotateVector(new Vec3(width2, height2, 0));
        Vec3 p0 = new Vec3(r0.x + targetDir.x, r0.y + targetDir.y, r0.z + targetDir.z);
        Vec3 p1 = new Vec3(r1.x + targetDir.x, r1.y + targetDir.y, r1.z + targetDir.z);
        Vec3 p2 = new Vec3(r2.x + targetDir.x, r2.y + targetDir.y, r2.z + targetDir.z);
        Vec3 p3 = new Vec3(r3.x + targetDir.x, r3.y + targetDir.y, r3.z + targetDir.z);

        texBuf.putCoord(p0, texCoord[0]);
        texBuf.putCoord(p1, texCoord[1]);
        texBuf.putCoord(p2, texCoord[2]);
        texBuf.putCoord(p3, texCoord[3]);
    }

    private void drawIcon(RelatedEvents relatedEvents, Vec3 pt) {
        double sz = SESSION.isHighlighted(relatedEvents) ? ICON_SIZE_HIGHLIGHTED : ICON_SIZE;
        drawImage3d(pt.x, pt.y, pt.z, sz, sz);
    }

    private void drawImageScale(double theta, double r, double width, double height) {
        double width2 = width / 4.;
        double height2 = height / 4.;

        texBuf.putCoord((float) (theta - width2), (float) (r - height2), 0, 1, texCoord[0]);
        texBuf.putCoord((float) (theta + width2), (float) (r - height2), 0, 1, texCoord[1]);
        texBuf.putCoord((float) (theta - width2), (float) (r + height2), 0, 1, texCoord[2]);
        texBuf.putCoord((float) (theta + width2), (float) (r + height2), 0, 1, texCoord[3]);
    }

    private boolean drawIconScale(MapView mv, Viewport vp, RelatedEvents relatedEvents, Vec3 pt) {
        Vec2 tf = mv.projectToScreen(vp, pt);
        if (tf == null)
            return false;
        double sz = SESSION.isHighlighted(relatedEvents) ? ICON_SIZE_HIGHLIGHTED : ICON_SIZE;
        drawImageScale(tf.x, tf.y, sz, sz);
        return true;
    }

    private static void putLineScale(BufVertex vexBuf, float x0, float y0, float x1, float y1, byte[] color) {
        vexBuf.startLine(x0, y0, 0, 1, color);
        vexBuf.putVertex(x1, y1, 0, 1, color);
        vexBuf.endLine();
    }

    private void drawCactusArcScale(Viewport vp, RelatedEvents relatedEvents, SolarEvent evt, long timestamp, MapScale scale) {
        double angularWidthDegree = evt.getCMEParameters().angularWidthDegree();
        double principalAngleDegree = evt.getCMEParameters().principalAngleDegree();
        double distSun = cactusDistance(evt, timestamp);
        double thetaStart = MathUtils.mapTo0To360(principalAngleDegree - angularWidthDegree / 2.);
        double thetaEnd = MathUtils.mapTo0To360(principalAngleDegree + angularWidthDegree / 2.);

        BufVertex vexBuf = SESSION.isHighlighted(relatedEvents) ? bufThick : bufEvent;
        byte[] color = Colors.bytes(relatedEvents.getColor());

        float yStart = (float) (scale.toUnitY(CACTUS_START_RADIUS) - 0.5);
        float yStop = (float) (scale.toUnitY(distSun + 0.05) - 0.5);
        float yArc = (float) (scale.toUnitY(distSun) - 0.5);
        for (double theta : new double[]{thetaStart, principalAngleDegree, thetaEnd}) {
            float x = (float) ((scale.toUnitX(theta) - 0.5) * vp.aspect);
            putLineScale(vexBuf, x, yStart, x, yStop, color);
        }

        double arcEnd = thetaStart + Math.min(angularWidthDegree, 360); // unwrapped, may pass 360
        putLineScale(vexBuf, (float) ((scale.toUnitX(thetaStart) - 0.5) * vp.aspect), yArc, (float) ((scale.toUnitX(Math.min(arcEnd, 360)) - 0.5) * vp.aspect), yArc, color);
        if (arcEnd > 360) // crosses 0°: continue from the left edge
            putLineScale(vexBuf, (float) ((scale.toUnitX(0) - 0.5) * vp.aspect), yArc, (float) ((scale.toUnitX(arcEnd - 360) - 0.5) * vp.aspect), yArc, color);

        if (icons) {
            double sz = SESSION.isHighlighted(relatedEvents) ? ICON_SIZE_HIGHLIGHTED : ICON_SIZE;
            drawImageScale((scale.toUnitX(principalAngleDegree) - 0.5) * vp.aspect, yArc, sz, sz);
        }
    }

    private static final int MOUSE_OFFSET_X = 25;
    private static final int MOUSE_OFFSET_Y = 25;

    private void drawText(Viewport vp, RelatedEvents mouseOverEvents, int x, int y, long currentTime) {
        GLText.drawTextFloat(vp, mouseOverEvents.getClosestTo(currentTime).visibleParameterLines(), x + MOUSE_OFFSET_X, y + MOUSE_OFFSET_Y);
    }

    private void renderEvents(Viewport vp) {
        lineEvent.uploadAndClear(bufEvent);
        lineThick.uploadAndClear(bufThick);
        lineEvent.renderLine(vp, LINEWIDTH);
        lineThick.renderLine(vp, LINEWIDTH_HIGHLIGHT);
    }

    private void renderIcons() {
        if (iconEvents.isEmpty())
            return;
        glslTexture.setCoord(texBuf);
        int idx = 0;
        for (ActiveEvent active : iconEvents) {
            if (bindTexture(active.event().getSupplier().group()))
                glslTexture.renderTexture(Colors.floats(active.relatedEvents().getColor(), ICON_ALPHA), idx, 4);
            idx += 4;
        }
    }

    private List<ActiveEvent> activeEvents(long time) {
        if (time != cachedEventsTime) {
            List<ActiveEvent> active = new ArrayList<>();
            for (RelatedEvents relatedEvents : SESSION.getEvents(time, time))
                active.add(new ActiveEvent(relatedEvents, relatedEvents.getClosestTo(time)));
            cachedActiveEvents = active;
            cachedEventsTime = time;
        }
        return cachedActiveEvents;
    }

    private void invalidateActiveEvents() {
        cachedEventsTime = Long.MIN_VALUE;
    }

    @Override
    public void render(MapView mv, Viewport vp) {
        if (!enabled || !images)
            return;
        iconEvents.clear();
        long currentTime = mv.viewpoint().time.milli;
        List<ActiveEvent> evs = activeEvents(currentTime);
        if (evs.isEmpty())
            return;

        for (ActiveEvent active : evs) {
            RelatedEvents relatedEvents = active.relatedEvents();
            SolarEvent evt = active.event();
            if (evt.isArc()) {
                drawCactusArc(relatedEvents, evt, currentTime);
                if (icons)
                    iconEvents.add(active);
            } else {
                drawPolygon(mv, vp, relatedEvents, evt);
                if (icons) {
                    EventGeometry pi = evt.getPositionInformation();
                    if (pi != null && pi.centralPoint() != null) {
                        drawIcon(relatedEvents, pi.centralPoint());
                        iconEvents.add(active);
                    }
                }
            }
        }
        renderEvents(vp);
        renderIcons();
    }

    @Override
    public void renderScale(MapView mv, Viewport vp) {
        if (!enabled || !images)
            return;
        iconEvents.clear();
        long currentTime = mv.viewpoint().time.milli;
        List<ActiveEvent> evs = activeEvents(currentTime);
        if (evs.isEmpty())
            return;

        MapScale scale = mv.scale(vp);
        for (ActiveEvent active : evs) {
            RelatedEvents relatedEvents = active.relatedEvents();
            SolarEvent evt = active.event();
            if (evt.isArc() && mv.isRectWarp()) {
                drawCactusArcScale(vp, relatedEvents, evt, currentTime, scale);
                if (icons)
                    iconEvents.add(active);
            } else {
                drawPolygon(mv, vp, relatedEvents, evt);
                if (icons && !(evt.isArc() && mv.isLatitudinal())) {
                    EventGeometry pi = evt.getPositionInformation();
                    if (pi != null && pi.centralPoint() != null && drawIconScale(mv, vp, relatedEvents, pi.centralPoint()))
                        iconEvents.add(active);
                }
            }
        }
        renderEvents(vp);
        renderIcons();
    }

    @Override
    public void renderFullFloat(Viewport vp) {
        if (!enabled || !images)
            return;
        if (hover != null)
            drawText(vp, hover.events(), hover.x(), hover.y(), hover.time());
    }

    @Override
    public String getName() {
        return "Events";
    }

    @Override
    public void setEnabled(boolean _enabled) {
        super.setEnabled(_enabled);

        if (enabled) {
            SESSION.addListener(this);
            InputController.addListener(this);
            Player.addTimeRangeListener(this); // calls timeRangeChanged, which requests the events
        } else {
            invalidateActiveEvents();
            clearHover();
            Player.removeTimeRangeListener(this);
            InputController.removeListener(this);
            SESSION.removeListener(this);
        }
        EventTimelineLayer.INSTANCE.setEventsEnabled(enabled);
    }

    @Override
    public void init() {
        lineEvent.init();
        lineThick.init();
        glslTexture.init();
    }

    @Override
    public void dispose() {
        lineEvent.dispose();
        lineThick.dispose();
        glslTexture.dispose();
        iconCacheId.values().forEach(GLTexture::delete);
        iconCacheId.clear();
    }

    @Override
    public void timeRangeChanged(long start, long end) {
        invalidateActiveEvents();
        SESSION.requestForInterval(start, end);
    }

    @Override
    public void highlightChanged() {
        DisplayController.display();
    }

    @Override
    public void cacheUpdated() {
        if (!enabled)
            return;
        if (hover != null && SESSION.getRelatedEvents(hover.events().getClosestTo(hover.time()).getUniqueID()) != hover.events())
            clearHover();
        invalidateActiveEvents();
        SESSION.requestForInterval(Player.getStartTime(), Player.getEndTime());
        DisplayController.display();
    }

    private void clearHover() {
        hover = null;
        SESSION.highlight(null);
        if (ui != null)
            ui.setHand(false);
    }

    @Override
    public void mouseClicked(PointerEvent e) {
        if (hover != null && ui != null)
            ui.open(hover.events(), hover.events().getClosestTo(hover.time()), e);
    }

    @Override
    public void mouseExited(PointerEvent e) {
        clearHover();
    }

    @Override
    public void mouseMoved(PointerEvent e) {
        if (!images) {
            clearHover();
            return;
        }
        long time = GLRenderer.getDisplayedViewpoint().time.milli;
        List<ActiveEvent> active = activeEvents(time);
        if (active.isEmpty()) {
            clearHover();
            return;
        }

        int x = e.x();
        int y = e.y();
        Viewport vp = Display.getActiveViewport();
        MapView mv = GLRenderer.getMapView();
        RelatedEvents found = mv.isOrthographic()
                ? findOrthographicEvent(active, time, mv, vp, x, y)
                : findProjectedEvent(active, time, mv, vp, mv.mouseToScreen(vp, x, y));

        hover = found == null ? null : new Hover(found, x, y, time);
        SESSION.highlight(found);
        if (ui != null)
            ui.setHand(found != null);
    }

    @Nullable
    private static RelatedEvents findOrthographicEvent(List<ActiveEvent> activeEvents, long currentTime, MapView mv, Viewport vp, int x, int y) {
        Vec3 hitpoint = mv.mouseToSurface(vp, x, y);
        Quat viewRotation = mv.viewRotation();
        double width = mv.cameraWidth(vp);
        double upX = ViewportMath.computeUpX(vp, width, mv.cameraTranslationX(), x);
        double upY = ViewportMath.computeUpY(vp, width, mv.cameraTranslationY(), y);
        for (ActiveEvent active : activeEvents) {
            SolarEvent evt = active.event();
            EventGeometry pi = evt.getPositionInformation();
            if (evt.isArc()) {
                double principalAngle = Math.toRadians(evt.getCMEParameters().principalAngleDegree());
                double distSun = cactusDistance(evt, currentTime);
                Quat q = evt.getCMEParameters().earthView();
                Vec3 view = viewRotation.rotateVector(q.rotateInverseVector(PolarBasis.vec3(distSun, principalAngle)));
                if (Math.abs(view.x - upX) < 0.08 && Math.abs(view.y - upY) < 0.08)
                    return active.relatedEvents();
                continue;
            }
            if (pi == null)
                continue;

            Vec3 pt = pi.centralPoint();
            if (pt != null && hitpoint != null) {
                double deltaX = Math.abs(hitpoint.x - pt.x);
                double deltaY = Math.abs(hitpoint.y - pt.y);
                double deltaZ = Math.abs(hitpoint.z - pt.z);
                if (deltaX < 0.08 && deltaZ < 0.08 && deltaY < 0.08)
                    return active.relatedEvents();
            }
        }
        return null;
    }

    @Nullable
    private static RelatedEvents findProjectedEvent(List<ActiveEvent> activeEvents, long currentTime, MapView mv, Viewport vp, Vec2 mousePosition) {
        MapScale scale = mv.scale(vp);
        for (ActiveEvent active : activeEvents) {
            SolarEvent evt = active.event();
            EventGeometry pi = evt.getPositionInformation();
            Vec2 tf = null;
            if (mv.isRectWarp() && evt.isArc()) {
                double principalAngle = evt.getCMEParameters().principalAngleDegree();
                double distSun = cactusDistance(evt, currentTime);
                tf = new Vec2((scale.toUnitX(principalAngle) - 0.5) * vp.aspect, scale.toUnitY(distSun) - 0.5);
            } else if (!(evt.isArc() && mv.isLatitudinal()) && pi != null && pi.centralPoint() != null) {
                tf = mv.projectToScreen(vp, pi.centralPoint());
            }

            if (tf != null) {
                double deltaX = Math.abs(tf.x - mousePosition.x);
                double deltaY = Math.abs(tf.y - mousePosition.y);
                if (deltaX < 0.02 && deltaY < 0.02)
                    return active.relatedEvents();
            }
        }
        return null;
    }

    public boolean isIcons() {
        return icons;
    }

    public void setIcons(boolean _icons) {
        icons = _icons;
        DisplayController.display();
    }

    public boolean isImages() {
        return images;
    }

    public void setImages(boolean _images) {
        images = _images;
        if (!images)
            clearHover();
        DisplayController.display();
    }

}
