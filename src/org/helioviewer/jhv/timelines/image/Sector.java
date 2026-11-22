package org.helioviewer.jhv.timelines.image;

import javax.annotation.Nullable;

import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.math.Mat2;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.metadata.MetaData;
import org.helioviewer.jhv.wcs.ImageGeometry;

// TimeHeight: heights in Rsun inside a position angle sector, counterclockwise from solar north, of a full width.
record Sector(double positionAngle, double width) implements Columns.Sampling {

    private static final double MIN_HEIGHT = 1;

    // From the inner radius, at least 1 Rsun, to the circle inscribed in the image, or to the farthest corner
    // when the Sun is off the image; one bin per full resolution pixel.
    @Nullable
    @Override
    public Columns.Grid grid(ImageGeometry geometry, MetaData metaData) {
        int w = geometry.grid.width(), h = geometry.grid.height();
        Vec2 sun = geometry.sunPixel;
        double pixelSize = geometry.pixelSizeX;
        double start = Math.max(MIN_HEIGHT, metaData.getInnerRadius());
        double inscribed = pixelSize * Math.min(Math.min(sun.x, w - sun.x), Math.min(sun.y, h - sun.y));
        double farthest = pixelSize * Math.hypot(Math.max(Math.abs(sun.x), Math.abs(w - sun.x)), Math.max(Math.abs(sun.y), Math.abs(h - sun.y)));
        double end = Math.min(metaData.getOuterRadius(), inscribed > start ? inscribed : farthest);
        double step = pixelSize;
        int count = (int) Math.ceil((end - start) / step);
        if (count <= 0)
            return null;
        if (count > Columns.MAX_BINS) {
            count = Columns.MAX_BINS;
            step = (end - start) / count;
        }
        return new Columns.Grid(start, step, count);
    }

    // Mean over the sector width at each height: points one image pixel apart along the arc, each interpolated
    // between its four nearest pixels; points touching a zero (masked) pixel are skipped; NaN where none remain.
    @Override
    public float[] sample(ImageBuffer buffer, ImageGeometry geometry, MetaData metaData, Columns.Grid grid) {
        Vec2 sunPixel = geometry.sunPixel;
        Mat2 planeToPixel = geometry.planeToPixel;

        double angularWidth = Math.toRadians(width);
        double first = Math.toRadians(positionAngle) - angularWidth / 2;
        double pixelSize = geometry.pixelSizeX;

        float[] column = new float[grid.bins()];
        for (int bin = 0; bin < grid.bins(); bin++) {
            double r = grid.start() + (bin + .5) * grid.step();
            int points = (int) Math.max(1, Math.ceil(r * angularWidth / pixelSize));
            double step = angularWidth / points, theta = first + step / 2;
            // Position angle from solar north counterclockwise; the direction turns by step.
            double ux = -Math.sin(theta), uy = Math.cos(theta);
            double c = Math.cos(step), s = Math.sin(step);
            double sum = 0;
            int count = 0;
            for (int k = 0; k < points; k++) {
                // Pixel centers sit at half-integers.
                double x = sunPixel.x + r * (ux * planeToPixel.m00 + uy * planeToPixel.m01) - .5;
                double y = sunPixel.y + r * (ux * planeToPixel.m10 + uy * planeToPixel.m11) - .5;
                double nx = ux * c - uy * s;
                uy = uy * c + ux * s;
                ux = nx;
                float v = Columns.interpolate(buffer, x, y);
                if (!Float.isNaN(v)) {
                    sum += v;
                    count++;
                }
            }
            column[bin] = count == 0 ? Float.NaN : (float) (sum / count);
        }
        return column;
    }

}
