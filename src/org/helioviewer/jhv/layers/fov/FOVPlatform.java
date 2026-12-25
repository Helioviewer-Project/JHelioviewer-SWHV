package org.helioviewer.jhv.layers.fov;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Spice;
import org.helioviewer.jhv.astronomy.SpiceException;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.GLHelper;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.opengl.GLSLPoint;
import org.helioviewer.jhv.opengl.GLText;
import org.helioviewer.jhv.opengl.SdfTextRenderer;
import org.helioviewer.jhv.opengl.Transform;
import org.helioviewer.jhv.time.JHVTime;

import org.json.JSONObject;

// A spacecraft or orbit whose instruments are offset together from Sun center.
public final class FOVPlatform {

    public static final double MIN_CENTER_ARCMIN = -60;
    public static final double MAX_CENTER_ARCMIN = 60;
    private static final String SUN_FRAME = "SOLO_IAU_SUN_2009";
    private static final double LINEWIDTH_FOV = GLSLLine.LINEWIDTH_BASIC;
    private static final int SUBDIVISIONS = 180; // divisible by 4 so quarter-turn arcs align to exact step ranges
    private static final double HEMI_RADIUS = Sun.Radius + LINEWIDTH_FOV; // avoid intersecting solar surface

    private final GLSLLine hemiLine = new GLSLLine(false);
    private final GLSLLine instrumentLines = new GLSLLine(true);
    private final GLSLPoint instrumentCenters = new GLSLPoint(true);
    private final BufVertex lineBuf = new BufVertex();
    private final BufVertex centerBuf = new BufVertex();

    private final String name;
    private final String observer;
    @Nullable
    private final String frame; // its roll turns the instruments
    private final byte[] color;
    private final List<FOVInstrument> instruments;
    private final Set<FOVInstrument> enabled = new HashSet<>();
    private final Runnable onChange;

    private double centerX; // arcmin
    private double centerY;

    FOVPlatform(String _name, String _observer, @Nullable String _frame, byte[] _color, List<FOVInstrument> _instruments, JSONObject saved, Runnable _onChange) {
        name = _name;
        observer = _observer;
        frame = _frame;
        color = _color;
        instruments = _instruments;
        onChange = _onChange;

        JSONObject jo = saved.optJSONObject(name, new JSONObject());
        centerX = Math.clamp(jo.optDouble("centerX", 0), MIN_CENTER_ARCMIN, MAX_CENTER_ARCMIN);
        centerY = Math.clamp(jo.optDouble("centerY", 0), MIN_CENTER_ARCMIN, MAX_CENTER_ARCMIN);
        for (FOVInstrument instrument : instruments) {
            if (jo.optBoolean(instrument.toString(), false))
                enabled.add(instrument);
        }
    }

    private void putHemiLine() {
        int fullCircleVertices = SUBDIVISIONS + 3;
        int halfCircleVertices = SUBDIVISIONS / 2 + 3;
        BufVertex buf = new BufVertex(fullCircleVertices + 2 * halfCircleVertices);
        GLHelper.emitCircle(HEMI_RADIUS, SUBDIVISIONS, 0, SUBDIVISIONS, null, color, Colors.White.bytes(), buf);
        GLHelper.emitCircle(HEMI_RADIUS, SUBDIVISIONS, 0, SUBDIVISIONS / 2, Quat.X90, color, Colors.White.bytes(), buf);
        GLHelper.emitCircle(HEMI_RADIUS, SUBDIVISIONS, SUBDIVISIONS / 4, 3 * SUBDIVISIONS / 4, Quat.Y90, color, Colors.White.bytes(), buf);
        hemiLine.uploadAndClear(buf);
    }

    void init() {
        hemiLine.init();
        putHemiLine();
        instrumentLines.init();
        instrumentCenters.init();
    }

    void dispose() {
        hemiLine.dispose();
        instrumentLines.dispose();
        instrumentCenters.dispose();
    }

    void render(MapView mv, Viewport vp) {
        if (enabled.isEmpty())
            return;

        JHVTime time = mv.viewpoint().time;
        Position obsPosition;
        try {
            obsPosition = Spice.getCarrington(observer, time);
        } catch (SpiceException e) { // no position at this time, not logged for every frame
            return;
        }

        Transform.pushView();
        Transform.rotateViewInverse(obsPosition.toQuat());

        hemiLine.renderLine(vp, LINEWIDTH_FOV);
        if (frame != null) {
            double[] rot = Spice.getRotationEuler(frame, SUN_FRAME, time);
            if (rot != null)
                Transform.rotateView(Quat.createAxisZ(rot[2]));
        }

        SdfTextRenderer renderer = GLText.renderer();
        renderer.setColor(Colors.WhiteFloat);
        renderer.begin3DRendering();
        renderer.setSurfacePut();

        double pointingX = arcminToTangent(centerX);
        double pointingY = arcminToTangent(centerY);
        for (FOVInstrument instrument : instruments) {
            if (enabled.contains(instrument))
                instrument.putGeometry(obsPosition.distance, pointingX, pointingY, LINEWIDTH_FOV, color, renderer, lineBuf, centerBuf);
        }

        instrumentCenters.uploadAndClear(centerBuf);
        instrumentCenters.renderPoints(vp, mv.pixelFactor(vp));
        instrumentLines.uploadAndClear(lineBuf);
        instrumentLines.renderLine(vp, LINEWIDTH_FOV);

        renderer.setDirectPut();
        renderer.end3DRendering();

        Transform.popView();
    }

    private static double arcminToTangent(double v) {
        return Math.tan(v * (Math.PI / 180. / 60.));
    }

    public List<FOVInstrument> instruments() {
        return instruments;
    }

    public boolean isEnabled(FOVInstrument instrument) {
        return enabled.contains(instrument);
    }

    public void setEnabled(FOVInstrument instrument, boolean show) {
        if (show)
            enabled.add(instrument);
        else
            enabled.remove(instrument);
        onChange.run();
        DisplayController.display();
    }

    public byte[] getColor() {
        return color;
    }

    public double getCenterX() {
        return centerX;
    }

    public double getCenterY() {
        return centerY;
    }

    public void setCenterX(double _centerX) {
        centerX = _centerX;
        onChange.run();
        DisplayController.display();
    }

    public void setCenterY(double _centerY) {
        centerY = _centerY;
        onChange.run();
        DisplayController.display();
    }

    void serialize(JSONObject saved) {
        JSONObject jo = new JSONObject();
        jo.put("centerX", centerX);
        jo.put("centerY", centerY);
        for (FOVInstrument instrument : instruments)
            jo.put(instrument.toString(), enabled.contains(instrument));
        saved.put(name, jo);
    }

    @Override
    public String toString() {
        return name;
    }

}
