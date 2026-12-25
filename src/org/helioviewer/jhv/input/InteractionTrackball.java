package org.helioviewer.jhv.input;

import javax.annotation.Nullable;

import org.helioviewer.jhv.display.Camera;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.display.ViewportMath;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.Vec3;

final class InteractionTrackball extends Interaction.Type {

    private enum Constraint {NONE, AXIS}

    private final Constraint constraint;
    @Nullable
    private Vec3 axisOverride;
    private double trackballRadius2;
    private Vec3 defaultAxis;
    private int lastMouseX;
    private int lastMouseY;

    private InteractionTrackball(Constraint _constraint) {
        constraint = _constraint;
    }

    static InteractionTrackball rotate() {
        return new InteractionTrackball(Constraint.NONE);
    }

    static InteractionTrackball axis() {
        return new InteractionTrackball(Constraint.AXIS);
    }

    void setAxisOverride(@Nullable Vec3 axis) {
        axisOverride = axis;
    }

    @Override
    void mousePressed(PointerEvent e, Viewport vp) {
        trackballRadius2 = ViewportMath.selectTrackballRadius2(Display.getCamera(), vp, e.x(), e.y());
        if (constraint == Constraint.AXIS)
            defaultAxis = DisplayController.getViewpointUpdate().dragAxis();
        lastMouseX = e.x();
        lastMouseY = e.y();
    }

    @Override
    void mouseDragged(PointerEvent e, Viewport vp) {
        if (e.x() == lastMouseX && e.y() == lastMouseY)
            return;

        Camera camera = Display.getCamera();
        Quat delta = ViewportMath.calcTrackballDelta(camera, vp, lastMouseX, lastMouseY, e.x(), e.y(), trackballRadius2);
        if (constraint == Constraint.AXIS)
            delta = delta.twist(axisOverride == null ? defaultAxis : axisOverride);
        lastMouseX = e.x();
        lastMouseY = e.y();
        if (camera.rotateDragRotation(delta))
            DisplayController.display();
    }

}
