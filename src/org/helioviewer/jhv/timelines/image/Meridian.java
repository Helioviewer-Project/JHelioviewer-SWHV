package org.helioviewer.jhv.timelines.image;

import org.helioviewer.jhv.image.ImageBuffer;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.math.Mat2;
import org.helioviewer.jhv.math.MathUtils;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.SphericalCoords;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.metadata.MetaData;
import org.helioviewer.jhv.wcs.ImageGeometry;

// TimeLatitude: latitudes in degrees along the observer's central meridian, averaged over longitudes from and to,
// in degrees from that meridian.
record Meridian(double from, double to) implements Columns.Sampling {

    // The longitudes that cross the central meridian during the frame's interval.
    static Meridian of(Frames frames, Frames.Frame frame, Columns.Interval interval) {
        int n = frames.size();
        if (n < 2)
            return new Meridian(0, 0);
        int i = frames.nearestIndex(frame.time());
        long t = frame.time().milli;
        // The gap on each side, or the one next to an end.
        return new Meridian(-rate(frames, Math.max(i - 1, 0)) * (t - interval.start()), rate(frames, Math.min(i, n - 2)) * (interval.end() - t));
    }

    // Degrees per millisecond the central meridian moves between frames k and k + 1.
    private static double rate(Frames frames, int k) {
        double turn = MathUtils.mapToMinus180To180(Math.toDegrees(center(frames.valueAt(k + 1).metaData()) - center(frames.valueAt(k).metaData())));
        return turn / (frames.timeAt(k + 1).milli - frames.timeAt(k).milli);
    }

    // The longitude facing the observer, as Position.toQuat turns it.
    private static double center(MetaData metaData) {
        return -metaData.getViewpoint().lon;
    }

    // From pole to pole, one bin per full resolution pixel at disk center.
    @Override
    public Columns.Grid grid(ImageGeometry geometry, MetaData metaData) {
        int bins = (int) Math.min(Columns.MAX_BINS, Math.ceil(Math.PI / geometry.pixelSizeX));
        return new Columns.Grid(-90, 180. / bins, bins);
    }

    // Mean over the longitudes at each latitude: points on the unit sphere one image pixel apart at disk center,
    // as seen by the image's observer; points on the far side or touching a masked pixel are skipped.
    @Override
    public float[] sample(ImageBuffer buffer, ImageGeometry geometry, MetaData metaData, Columns.Grid grid) {
        Vec2 sunPixel = geometry.sunPixel;
        Mat2 planeToPixel = geometry.planeToPixel;
        Quat toObserver = metaData.getViewpoint().toQuat();
        double first = center(metaData) + Math.toRadians(from), span = Math.toRadians(to - from);
        double pixelSize = geometry.pixelSizeX;

        float[] column = new float[grid.bins()];
        for (int bin = 0; bin < grid.bins(); bin++) {
            double latitude = Math.toRadians(grid.start() + (bin + .5) * grid.step());
            int points = (int) Math.max(1, Math.ceil(Math.cos(latitude) * Math.abs(span) / pixelSize));
            double step = span / points;
            double sum = 0;
            int count = 0;
            for (int k = 0; k < points; k++) {
                // The source XY plane, as the orthographic view draws the image.
                Vec3 v = toObserver.rotateVector(SphericalCoords.unit(first + (k + .5) * step, latitude));
                if (v.z <= 0)
                    continue;
                // Pixel centers sit at half-integers.
                double x = sunPixel.x + v.x * planeToPixel.m00 + v.y * planeToPixel.m01 - .5;
                double y = sunPixel.y + v.x * planeToPixel.m10 + v.y * planeToPixel.m11 - .5;
                float value = Columns.interpolate(buffer, x, y);
                if (!Float.isNaN(value)) {
                    sum += value;
                    count++;
                }
            }
            column[bin] = count == 0 ? Float.NaN : (float) (sum / count);
        }
        return column;
    }

}
