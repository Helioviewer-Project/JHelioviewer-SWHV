package org.helioviewer.jhv.layers;

import java.util.List;

import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.base.Colors;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.display.ViewportMath;
import org.helioviewer.jhv.layers.grid.FlatGrid;
import org.helioviewer.jhv.layers.grid.GridLabel;
import org.helioviewer.jhv.layers.grid.GridMath;
import org.helioviewer.jhv.layers.grid.RadialWarpGrid;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.opengl.GL;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.opengl.GLSLPoint;
import org.helioviewer.jhv.opengl.GLText;
import org.helioviewer.jhv.opengl.SdfTextRenderer;
import org.helioviewer.jhv.opengl.Transform;

import org.json.JSONObject;

public final class GridLayer extends AbstractLayer {

    private static final double RADIAL_UNIT = Sun.Radius;
    private static final double RADIAL_STEP = 15;
    private static final double RADIAL_UNIT_FAR = Sun.MeanEarthDistance / 10;
    private static final double RADIAL_STEP_FAR = 45;
    private static final float[] R_LABEL_POS = {(float) (2 * RADIAL_UNIT), (float) (8 * RADIAL_UNIT), (float) (24 * RADIAL_UNIT)};
    private static final float[] R_LABEL_POS_FAR = {(float) (2 * RADIAL_UNIT_FAR), (float) (8 * RADIAL_UNIT_FAR), (float) (24 * RADIAL_UNIT_FAR)};
    public static final int GRID_STEP_MIN = 5;
    public static final int GRID_STEP_MAX = 45;
    public static final int GRID_STEP = 5;
    public static final double GRID_LINE_SCALE_MIN = 0.5;
    public static final double GRID_LINE_SCALE_MAX = 5;
    public static final double GRID_LABEL_SIZE_MIN = 8;
    public static final double GRID_LABEL_SIZE_MAX = 48;
    public static final double GRID_LABEL_ANGLE_MIN = 0;
    public static final double GRID_LABEL_ANGLE_MAX = 360;

    // height of text in solar radii
    private static final float textScale = GridLabel.textScale;
    private static final double LINEWIDTH = GridMath.LINEWIDTH;
    private static final double LINEWIDTH_THICK = 2 * LINEWIDTH;
    private static final double LINEWIDTH_EARTH = LINEWIDTH;
    private static final double LINEWIDTH_AXES = 2 * LINEWIDTH;
    private static final float[] LABEL_COLOR = Colors.WhiteFloat;
    private static final float[] RADIAL_LABEL_COLOR = Colors.MiddleGrayFloat;
    // private static final double PLANETEXT_Z = 0.01;

    private int lonStep = 15;
    private int latStep = 20;
    private boolean gridNeedsInit = true;

    private boolean showAxis = true;
    private boolean showRadial = false;

    private Colors gridColor = Colors.ReducedGreen;
    private double gridAlpha = 1;
    private byte[] gridColorBytes = gridColor.bytes();
    private double labelAlpha = 1;
    private float[] labelColor = LABEL_COLOR;
    private float[] radialLabelColor = RADIAL_LABEL_COLOR;
    private double gridLineScale = 1;
    private double gridLabelSize = GridLabel.SIZE_REF;
    private double gridLabelAngle = 120;

    private final GLSLPoint earthPoint = new GLSLPoint(false);
    private final GLSLLine axesLine = new GLSLLine(false);
    private final GLSLLine earthCircleLine = new GLSLLine(false);
    private final GLSLLine radialCircleLine = new GLSLLine(false);
    private final GLSLLine radialThickLine = new GLSLLine(false);
    private final GLSLLine radialCircleLineFar = new GLSLLine(false);
    private final GLSLLine radialThickLineFar = new GLSLLine(false);
    private final FlatGrid flatGrid = new FlatGrid();
    private final RadialWarpGrid radialWarpGrid = new RadialWarpGrid();
    private final GLSLLine gridLine = new GLSLLine(false);

    private List<GridLabel> latLabels;
    private List<GridLabel.TransformedGridLabel> lonLabels;
    private final List<GridLabel> radialLabels;
    private final List<GridLabel> radialLabelsFar;

    @Override
    public void serialize(JSONObject jo) {
        jo.put("lonStep", lonStep);
        jo.put("latStep", latStep);
        jo.put("showAxis", showAxis);
        jo.put("showRadial", showRadial);
        jo.put("type", Display.getGridType());
        jo.put("color", gridColor.name());
        jo.put("alpha", gridAlpha);
        jo.put("labelAlpha", labelAlpha);
        jo.put("lineScale", gridLineScale);
        jo.put("labelSize", gridLabelSize);
        jo.put("labelAngle", gridLabelAngle);
    }

    private void deserialize(JSONObject jo) {
        lonStep = roundGridStep(jo.optDouble("lonStep", lonStep));
        latStep = roundGridStep(jo.optDouble("latStep", latStep));

        showAxis = jo.optBoolean("showAxis", showAxis);
        showRadial = jo.optBoolean("showRadial", showRadial);
        gridColor = Colors.parse(jo.optString("color", gridColor.name()), gridColor);
        gridAlpha = Math.clamp(jo.optDouble("alpha", gridAlpha), 0, 1);
        updateGridColorBytes();
        labelAlpha = Math.clamp(jo.optDouble("labelAlpha", labelAlpha), 0, 1);
        updateLabelColors();
        gridLineScale = Math.clamp(jo.optDouble("lineScale", gridLineScale), GRID_LINE_SCALE_MIN, GRID_LINE_SCALE_MAX);
        gridLabelSize = Math.clamp(jo.optDouble("labelSize", gridLabelSize), GRID_LABEL_SIZE_MIN, GRID_LABEL_SIZE_MAX);
        gridLabelAngle = Math.clamp(jo.optDouble("labelAngle", gridLabelAngle), GRID_LABEL_ANGLE_MIN, GRID_LABEL_ANGLE_MAX);

        String strGridType = jo.optString("type", Display.getGridType().toString());
        try {
            Display.setGridType(GridType.valueOf(strGridType));
        } catch (Exception ignore) {}
    }

    public GridLayer(JSONObject jo) {
        if (jo != null)
            deserialize(jo);
        else
            enabled = true;

        latLabels = GridLabel.makeLatLabels(latStep);
        lonLabels = GridLabel.makeLonLabels(Display.getGridType(), lonStep);
        radialLabels = GridLabel.makeRadialLabels(0, RADIAL_STEP);
        radialLabelsFar = GridLabel.makeRadialLabels(Math.PI / 2, RADIAL_STEP_FAR);
    }

    @Override
    public void render(MapView mv, Viewport vp) {
        if (!enabled)
            return;
        if (gridNeedsInit) {
            GridMath.initGrid(gridLine, lonStep, latStep, gridColorBytes);
            gridNeedsInit = false;
        }

        Position viewpoint = mv.viewpoint();
        float ztext = 0;
        double pixFactor = ViewportMath.getPixelFactor(vp, mv.cameraWidth(vp));

        // correct order: grid lines -> Earth indicators -> axis -> grid labels -> radial grid
        Quat gridQuat = mv.gridType().toCarrington(viewpoint);

        Transform.pushView();
        Transform.rotateViewInverse(gridQuat);
        gridLine.renderLine(vp, LINEWIDTH * gridLineScale);
        Transform.popView();

        drawEarthCircles(vp, pixFactor, Sun.getEarth(viewpoint.time));

        if (showAxis)
            axesLine.renderLine(vp, LINEWIDTH_AXES);

        if (labelAlpha > 0) {
            Transform.pushView();
            Transform.rotateViewInverse(gridQuat);
            drawGridText(ztext);
            Transform.popView();
        }

        if (showRadial) {
            Transform.pushView();
            Transform.rotateViewInverse(viewpoint.toQuat());
            {
                if (viewpoint.distance > 100 * Sun.MeanEarthDistance) {
                    radialCircleLineFar.renderLine(vp, LINEWIDTH);
                    radialThickLineFar.renderLine(vp, LINEWIDTH_THICK);
                    if (labelAlpha > 0)
                        drawRadialGridText(radialLabelsFar, ztext, R_LABEL_POS_FAR, radialLabelColor);
                } else {
                    radialCircleLine.renderLine(vp, LINEWIDTH);
                    radialThickLine.renderLine(vp, LINEWIDTH_THICK);
                    if (labelAlpha > 0)
                        drawRadialGridText(radialLabels, ztext, R_LABEL_POS, radialLabelColor);
                }
            }
            Transform.popView();
        }
    }

    @Override
    public void renderScale(MapView mv, Viewport vp) {
        if (!enabled)
            return;
        if (mv.isRadialWarp())
            radialWarpGrid.render(mv, vp, labelAlpha > 0, lonStep, gridColorBytes, gridLineScale, labelColor, gridLabelSize, gridLabelAngle);
        else
            flatGrid.render(mv, vp, labelAlpha > 0, gridColorBytes, gridLineScale, labelColor, gridLabelSize);
    }

    private void drawEarthCircles(Viewport vp, double factor, Position p) {
        Transform.pushView();
        Transform.rotateViewInverse(p.toQuat());

        earthCircleLine.renderLine(vp, LINEWIDTH_EARTH);
        earthPoint.renderPoints(vp, factor);

        Transform.popView();
    }

    private void drawRadialGridText(List<GridLabel> labels, float z, float[] labelPos, float[] color) {
        SdfTextRenderer renderer = GLText.renderer();
        renderer.setColor(color);
        float textScaleFactor = (float) (textScale * gridLabelSize / GridLabel.SIZE_REF / renderer.getFontSize());
        float fuzz = 0.75f;

        GL.glDisable(GL.CULL_FACE);
        renderer.begin3DRendering();
        for (float rsize : labelPos) {
            labels.forEach(label -> renderer.draw(label.txt, rsize * label.x, rsize * label.y, z, fuzz * rsize * textScaleFactor));
        }
        renderer.end3DRendering();
        GL.glEnable(GL.CULL_FACE);
    }

    private void drawGridText(float z) {
        SdfTextRenderer renderer = GLText.renderer();
        renderer.setColor(labelColor);
        // the scale factor has to be divided by the current font size
        float textScaleFactor = (float) (textScale * gridLabelSize / GridLabel.SIZE_REF / renderer.getFontSize());

        renderer.begin3DRendering();

        // need flushes for state toggle
        lonLabels.forEach(lonLabel -> renderer.draw(lonLabel.txt, lonLabel.origin, lonLabel.basisX, lonLabel.basisY, textScaleFactor));
        renderer.flush();

        GL.glDisable(GL.CULL_FACE);
        latLabels.forEach(label -> renderer.draw(label.txt, label.x, label.y, z, textScaleFactor));
        renderer.flush();
        GL.glEnable(GL.CULL_FACE);

        renderer.end3DRendering();
    }

    @Override
    public void init() {
        gridLine.init();
        GridMath.initGrid(gridLine, lonStep, latStep, gridColorBytes);
        gridNeedsInit = false;

        axesLine.init();
        GridMath.initAxes(axesLine);

        earthCircleLine.init();
        GridMath.initEarthCircles(earthCircleLine);
        earthPoint.init();
        GridMath.initEarthPoint(earthPoint);

        radialCircleLine.init();
        radialThickLine.init();
        GridMath.initRadialCircles(radialCircleLine, radialThickLine, RADIAL_UNIT, RADIAL_STEP);
        radialCircleLineFar.init();
        radialThickLineFar.init();
        GridMath.initRadialCircles(radialCircleLineFar, radialThickLineFar, RADIAL_UNIT_FAR, RADIAL_STEP_FAR);

        flatGrid.init();
        radialWarpGrid.init();
    }

    @Override
    public void dispose() {
        gridLine.dispose();
        axesLine.dispose();
        earthCircleLine.dispose();
        earthPoint.dispose();
        radialCircleLine.dispose();
        radialThickLine.dispose();
        radialCircleLineFar.dispose();
        radialThickLineFar.dispose();
        flatGrid.dispose();
        radialWarpGrid.dispose();
    }

    @Override
    public String getName() {
        return "Grid";
    }

    public boolean isShowAxis() {
        return showAxis;
    }

    public void setShowAxis(boolean _showAxis) {
        showAxis = _showAxis;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public boolean isShowRadial() {
        return showRadial;
    }

    public void setShowRadial(boolean _showRadial) {
        showRadial = _showRadial;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    private static int roundGridStep(double degrees) {
        return Math.clamp(Math.round(degrees / GRID_STEP), GRID_STEP_MIN / GRID_STEP, GRID_STEP_MAX / GRID_STEP) * GRID_STEP;
    }

    public int getLonStep() {
        return lonStep;
    }

    public void setLonStep(int _lonStep) {
        lonStep = _lonStep;
        lonLabels = GridLabel.makeLonLabels(Display.getGridType(), lonStep);
        gridNeedsInit = true;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public int getLatStep() {
        return latStep;
    }

    public void setLatStep(int _latStep) {
        latStep = _latStep;
        latLabels = GridLabel.makeLatLabels(latStep);
        gridNeedsInit = true;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public void setGridType(GridType gridType) {
        Display.setGridType(gridType);
        lonLabels = GridLabel.makeLonLabels(gridType, lonStep);
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public Colors getGridColor() {
        return gridColor;
    }

    public void setGridColor(Colors _gridColor) {
        gridColor = _gridColor;
        updateGridColorBytes();
        gridNeedsInit = true;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public double getGridAlpha() {
        return gridAlpha;
    }

    public void setGridAlpha(double _gridAlpha) {
        gridAlpha = Math.clamp(_gridAlpha, 0, 1);
        updateGridColorBytes();
        gridNeedsInit = true;
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public double getLabelAlpha() {
        return labelAlpha;
    }

    public void setLabelAlpha(double _labelAlpha) {
        labelAlpha = Math.clamp(_labelAlpha, 0, 1);
        updateLabelColors();
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public double getGridLineScale() {
        return gridLineScale;
    }

    public void setGridLineScale(double _gridLineScale) {
        gridLineScale = Math.clamp(_gridLineScale, GRID_LINE_SCALE_MIN, GRID_LINE_SCALE_MAX);
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public double getGridLabelSize() {
        return gridLabelSize;
    }

    public void setGridLabelSize(double _gridLabelSize) {
        gridLabelSize = Math.clamp(_gridLabelSize, GRID_LABEL_SIZE_MIN, GRID_LABEL_SIZE_MAX);
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    public double getGridLabelAngle() {
        return gridLabelAngle;
    }

    public void setGridLabelAngle(double _gridLabelAngle) {
        gridLabelAngle = Math.clamp(_gridLabelAngle, GRID_LABEL_ANGLE_MIN, GRID_LABEL_ANGLE_MAX);
        Layers.fireOptionsChanged(this);
        DisplayController.display();
    }

    private void updateGridColorBytes() {
        gridColorBytes = gridColor.bytes(gridAlpha);
    }

    private void updateLabelColors() {
        labelColor = Colors.fade(LABEL_COLOR, labelAlpha);
        radialLabelColor = Colors.fade(RADIAL_LABEL_COLOR, labelAlpha);
    }

}
