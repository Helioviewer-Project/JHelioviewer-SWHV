package org.helioviewer.jhv.layers.fov;

import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.FOVShape;
import org.helioviewer.jhv.opengl.text.SdfTextRenderer;

public final class FOVInstrument {

    enum FOVType {RECTANGULAR, CIRCULAR}

    private static final double TEXT_SCALE = 0.075;

    private final String name;
    private final FOVType type;
    // Half extents at unit distance
    private final double inner;
    private final double wide;
    private final double high;

    FOVInstrument(String _name, FOVType _type, double innerDeg, double wideDeg, double highDeg) {
        name = _name;
        type = _type;
        inner = 0.5 * Math.tan(innerDeg * (Math.PI / 180.));
        wide = 0.5 * Math.tan(wideDeg * (Math.PI / 180.));
        high = 0.5 * Math.tan(highDeg * (Math.PI / 180.));
    }

    void putGeometry(double distance, double centerX, double centerY, double lineWidth, byte[] color, SdfTextRenderer renderer, BufVertex lineBuf, BufVertex centerBuf) {
        double fovCenterX = centerX * distance;
        double fovCenterY = centerY * distance;
        FOVShape.putCenter(fovCenterX, fovCenterY, false, lineWidth, color, centerBuf);

        if (inner > 0)
            FOVShape.putCircLine(fovCenterX, fovCenterY, inner * distance, false, lineWidth, color, lineBuf);

        // The label starts at the lower left corner of the frame, or of the square inscribed in the circle
        double labelX, labelY;
        if (type == FOVType.RECTANGULAR) {
            FOVShape.putRectLine(fovCenterX, fovCenterY, wide * distance, high * distance, false, lineWidth, color, lineBuf);
            labelX = wide;
            labelY = high;
        } else {
            FOVShape.putCircLine(fovCenterX, fovCenterY, wide * distance, false, lineWidth, color, lineBuf);
            labelX = labelY = wide / Math.sqrt(2);
        }
        float scaleFactor = (float) (TEXT_SCALE / renderer.getFontSize() * labelY * distance);
        renderer.draw(name, (float) ((centerX - labelX) * distance), (float) ((centerY - labelY) * distance), 0, scaleFactor);
    }

    @Override
    public String toString() {
        return name;
    }

}
