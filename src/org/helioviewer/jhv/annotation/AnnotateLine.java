package org.helioviewer.jhv.annotation;

import org.helioviewer.jhv.display.MapView;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.math.Vec3;
import org.helioviewer.jhv.opengl.BufVertex;
import org.helioviewer.jhv.opengl.FOVShape;

import org.json.JSONObject;

final class AnnotateLine extends AbstractAnnotateable {

    private static final int SUBDIVISIONS = 32;

    AnnotateLine(JSONObject jo) {
        super(jo);
    }

    private static void drawLine(MapView mv, double centerX, double centerY, double bw, double bh, double thickness, byte[] color, BufVertex vexBuf) {
        boolean flat = !mv.isOrthographic();
        for (int i = 0; i <= SUBDIVISIONS; i++) {
            double x = -bw + 2 * bw / SUBDIVISIONS * i + centerX;
            double y = -bh + 2 * bh / SUBDIVISIONS * i + centerY;
            double z = FOVShape.computeZ(x, y, flat, thickness);
            if (i == 0)
                vexBuf.startLine((float) x, (float) y, (float) z, 1, color);
            else
                vexBuf.putVertex((float) x, (float) y, (float) z, 1, color);
            if (i == SUBDIVISIONS)
                vexBuf.endLine();
        }
    }

    @Override
    public void drawTransformed(MapView mv, double lineThickness, boolean pending, BufVertex lineBuf, BufVertex centerBuf) {
        byte[] color = color(pending);
        Vec3 p0 = startPoint;
        Vec3 p1 = endPoint;
        double dx = 0.5 * (p1.x - p0.x);
        double dy = 0.5 * (p1.y - p0.y);

        drawLine(mv, p0.x + dx, p0.y + dy, dx, dy, lineThickness, color, lineBuf);
    }

    @Override
    protected Vec3 computeDragPoint(Viewport vp, int x, int y) {
        return mouseToSky(vp, x, y);
    }

}
