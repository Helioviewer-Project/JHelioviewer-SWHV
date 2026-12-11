package org.helioviewer.jhv.layers.grid;

import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.MapScale;
import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.layers.GridLayer;
import org.helioviewer.jhv.math.FastFormat;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.GLSLLine;
import org.helioviewer.jhv.opengl.GLText;
import org.helioviewer.jhv.opengl.text.SdfTextRenderer;

// Radius rings and angular spokes in RadialWarp's circular output coordinates.
public final class RadialWarpGrid {

    private static final int TEXT_SIZE = 12;
    private static final int SUBDIVISIONS = 180;
    private static final int MAX_RINGS = 16;
    private static final double MIN_RING_SPACING = 0.04;
    private static final double[] RING_FACTORS = {1, 2, 5};
    private static final float[] RING_COS = new float[SUBDIVISIONS + 1];
    private static final float[] RING_SIN = new float[SUBDIVISIONS + 1];

    static {
        for (int j = 0; j <= SUBDIVISIONS; j++) {
            double a = 2 * Math.PI * j / SUBDIVISIONS;
            RING_COS[j] = (float) Math.cos(a);
            RING_SIN[j] = (float) Math.sin(a);
        }
    }

    private final GLSLLine line = new GLSLLine(true);
    private final BufVertex vexBuf = new BufVertex();
    private final double[] rings = new double[MAX_RINGS];
    private final String[] ringLabels = new String[MAX_RINGS];

    private boolean lineValid;
    private double cachedRMin;
    private double cachedRMax;
    private double cachedLambda;
    private double cachedSpokeStep;
    private int cachedColor;
    private int cachedRingCount;

    public void init() {
        line.init();
    }

    public void dispose() {
        line.dispose();
        lineValid = false;
    }

    public void render(MapView mv, Viewport vp, boolean showLabels, double spokeStep, byte[] color, double lineScale, float[] labelColor, double labelSize, double labelAngle) {
        MapScale scale = mv.scale(vp);
        double rMin = scale.toMapY(0);
        double rMax = scale.toMapY(1);
        double lambda = scale.warpLambda();
        int colorKey = packColor(color);
        if (!lineValid || rMin != cachedRMin || rMax != cachedRMax || lambda != cachedLambda
                || spokeStep != cachedSpokeStep || colorKey != cachedColor) {
            cachedRingCount = chooseRings(scale, rMin, rMax);
            updateLine(scale, cachedRingCount, spokeStep, color);
            cachedRMin = rMin;
            cachedRMax = rMax;
            cachedLambda = lambda;
            cachedSpokeStep = spokeStep;
            cachedColor = colorKey;
            lineValid = true;
        }
        line.renderLine(vp, GridMath.LINEWIDTH * lineScale);
        if (showLabels)
            drawLabels(mv, vp, scale, cachedRingCount, labelColor, labelSize, labelAngle);
    }

    private static int packColor(byte[] color) {
        return (color[0] & 0xff) | ((color[1] & 0xff) << 8) | ((color[2] & 0xff) << 16) | ((color[3] & 0xff) << 24);
    }

    private int chooseRings(MapScale scale, double rMin, double rMax) {
        int count = 0;
        double lastT = -1;
        double decade = Math.pow(10, Math.floor(Math.log10(Math.max(rMin, 1e-3 * rMax))));
        while (decade <= rMax && count < MAX_RINGS) {
            for (double factor : RING_FACTORS) {
                double r = factor * decade;
                if (r < rMin || r > rMax || count == MAX_RINGS)
                    continue;
                double t = scale.toUnitY(r);
                if (t - lastT < MIN_RING_SPACING)
                    continue;
                if (ringLabels[count] == null || rings[count] != r) {
                    rings[count] = r;
                    ringLabels[count] = FastFormat.rounded2(r);
                }
                count++;
                lastT = t;
            }
            decade *= 10;
        }
        return count;
    }

    private static float ringRho(MapScale scale, double r) {
        return (float) (.5 * scale.toUnitY(r));
    }

    private void updateLine(MapScale scale, int ringCount, double spokeStep, byte[] color) {
        int spokes = (int) Math.round(360 / spokeStep);

        for (int i = 0; i < ringCount; i++) {
            double r = rings[i];
            float rho = ringRho(scale, r);
            for (int j = 0; j <= SUBDIVISIONS; j++) {
                float x = rho * RING_COS[j];
                float y = rho * RING_SIN[j];
                if (j == 0)
                    vexBuf.startLine(x, y, 0, 1, color);
                else
                    vexBuf.putVertex(x, y, 0, 1, color);
                if (j == SUBDIVISIONS)
                    vexBuf.endLine();
            }
        }

        for (int s = 0; s < spokes; s++) {
            double a = Math.toRadians(s * spokeStep);
            float x = (float) (.5 * -Math.sin(a));
            float y = (float) (.5 * Math.cos(a));
            vexBuf.startLine(0, 0, 0, 1, color);
            vexBuf.putVertex(x, y, 0, 1, color);
            vexBuf.endLine();
        }
        line.uploadAndClear(vexBuf);
    }

    private void drawLabels(MapView mv, Viewport vp, MapScale scale, int ringCount, float[] color, double labelSize, double labelAngle) {
        SdfTextRenderer renderer = GLText.renderer();
        double width = mv.cameraWidth(vp);
        double worldTextHeight = TEXT_SIZE * labelSize / GridLayer.GRID_LABEL_SIZE_REF * Display.getRenderPixelsPerPoint() * Math.min(width, 1) / vp.height;
        float textScaleFactor = (float) (worldTextHeight / renderer.getFontSize());
        float labelOffset = (float) (0.1 * worldTextHeight);
        double angle = Math.toRadians(labelAngle);
        double sin = Math.sin(angle);
        double cos = Math.cos(angle);

        renderer.setColor(color);
        renderer.begin3DRendering();
        for (int i = 0; i < ringCount; i++) {
            double r = rings[i];
            double rho = ringRho(scale, r);
            renderer.draw(ringLabels[i], (float) (sin * rho + labelOffset), (float) (cos * rho + labelOffset), 0, textScaleFactor);
        }
        renderer.end3DRendering();
    }

}
