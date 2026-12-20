package org.helioviewer.jhv.layers.grid;

import java.util.ArrayList;
import java.util.List;

import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.display.GridType;
import org.helioviewer.jhv.math.FastFormat;

import org.joml.Matrix4f;
import org.joml.Vector3f;

public class GridLabel {

    public static final double SIZE_REF = 22;
    // height of text in solar radii
    public static final float textScale = (float) (0.06 * Sun.Radius);

    public final String txt;
    public final float x;
    public final float y;

    private GridLabel(String _txt, float _x, float _y) {
        txt = _txt;
        x = _x;
        y = _y;
    }

    public static class TransformedGridLabel extends GridLabel {

        public final Vector3f origin;
        public final Vector3f basisX;
        public final Vector3f basisY;

        private TransformedGridLabel(String txt, float x, float y, Vector3f _origin, Vector3f _basisX, Vector3f _basisY) {
            super(txt, x, y);
            origin = _origin;
            basisX = _basisX;
            basisY = _basisY;
        }
    }

    // Derive the transformed text origin and local x/y basis vectors once from the label matrix.
    private static TransformedGridLabel makeTransformedLabel(String txt, float x, float y, Matrix4f transform) {
        Vector3f origin = transform.transformPosition(0, 0, 0, new Vector3f());
        Vector3f basisX = transform.transformPosition(1, 0, 0, new Vector3f()).sub(origin, new Vector3f());
        Vector3f basisY = transform.transformPosition(0, 1, 0, new Vector3f()).sub(origin, new Vector3f());
        return new TransformedGridLabel(txt, x, y, origin, basisX, basisY);
    }

    public static List<GridLabel> makeRadialLabels(double delta, double radialStep) {
        double size = Sun.Radius;
        double horizontalAdjustment = textScale / 2.;
        double verticalAdjustment = textScale / 3.;

        List<GridLabel> labels = new ArrayList<>();
        for (double phi = 0; phi < 360; phi += radialStep) {
            String txt = FastFormat.rounded1(phi);
            double angle = -phi * Math.PI / 180. + delta;
            float x = (float) (Math.sin(angle) * size - horizontalAdjustment);
            float y = (float) (Math.cos(angle) * size - verticalAdjustment);
            labels.add(new GridLabel(txt, x, y));
        }
        return labels;
    }

    public static List<GridLabel> makeLatLabels(double latStep) {
        double size = Sun.Radius * 1.1;
        // adjust for font size in horizontal and vertical direction (centering the text approximately)
        double horizontalAdjustment = textScale / 2.;
        double verticalAdjustment = textScale / 3.;

        List<GridLabel> labels = new ArrayList<>();
        for (double phi = 0; phi <= 90; phi += latStep) {
            String txt = FastFormat.rounded1(phi);
            double angle = (90 - phi) * Math.PI / 180.;
            float x = (float) (Math.sin(angle) * size);
            float y = (float) (Math.cos(angle) * size - verticalAdjustment);

            labels.add(new GridLabel(txt, x, y));
            if (phi != 90) {
                x = (float) (-Math.sin(angle) * size - horizontalAdjustment);
                labels.add(new GridLabel(txt, x, y));
            }
        }
        for (double phi = -latStep; phi >= -90; phi -= latStep) {
            String txt = FastFormat.rounded1(phi);
            double angle = (90 - phi) * Math.PI / 180.;
            float x = (float) (Math.sin(angle) * size);
            float y = (float) (Math.cos(angle) * size - verticalAdjustment);

            labels.add(new GridLabel(txt, x, y));
            if (phi != -90) {
                x = (float) (-Math.sin(angle) * size - horizontalAdjustment);
                labels.add(new GridLabel(txt, x, y));
            }
        }
        return labels;
    }

    public static List<TransformedGridLabel> makeLonLabels(GridType gridType, double lonStep) {
        double size = Sun.Radius * 1.05;

        List<TransformedGridLabel> labels = new ArrayList<>();
        int lonMax = (int) (180 / lonStep);
        int lonMin = 1 - (int) Math.ceil(180 / lonStep);
        for (int i = 0; i <= lonMax; i++) {
            double theta = i * lonStep;
            String txt = FastFormat.rounded1(theta);
            double angle = (90 - theta) * Math.PI / 180.;
            float x = (float) (Math.cos(angle) * size);
            float y = (float) (Math.sin(angle) * size);

            Matrix4f m = new Matrix4f();
            m.translation(x, 0, y);
            m.rotateTranslation((float) (theta * Math.PI / 180.), 0, 1, 0, m);
            labels.add(makeTransformedLabel(txt, x, y, m));
        }
        for (int i = -1; i >= lonMin; i--) {
            double theta = i * lonStep;
            String txt = FastFormat.rounded1(gridType.displayLongitude(theta));
            double angle = (90 - theta) * Math.PI / 180.;
            float x = (float) (Math.cos(angle) * size);
            float y = (float) (Math.sin(angle) * size);

            Matrix4f m = new Matrix4f();
            m.translation(x, 0, y);
            m.rotateTranslation((float) (theta * Math.PI / 180.), 0, 1, 0, m);
            labels.add(makeTransformedLabel(txt, x, y, m));
        }
        return labels;
    }

}
