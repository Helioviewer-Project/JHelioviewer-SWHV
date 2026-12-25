package org.helioviewer.jhv.display;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.math.Quat;
import org.helioviewer.jhv.math.Vec2;
import org.helioviewer.jhv.math.Vec3;

public final class ViewportMath {

    private static final double PLANE_Z_EPS = 1e-8;

    static double cameraWidth(Camera camera, Viewport vp) {
        return camera.baseCameraWidth() * vp.zoom;
    }

    static Vec2 mouseToScreen(Camera camera, Viewport vp, double x, double y) {
        double width = cameraWidth(camera, vp);
        double normalizedX = (x - vp.x) / vp.width - 0.5;
        double normalizedY = 0.5 - (y - vp.yAWT) / vp.height;
        return new Vec2(normalizedX * width * vp.aspect - camera.getTranslationX(), normalizedY * width - camera.getTranslationY());
    }

    public static double getImagePixelFactor(Camera camera, Viewport vp) {
        return vp.height / cameraWidth(camera, vp);
    }

    // Drags starting far from disk center use a trackball filling the view, but never smaller than the Sun.
    public static double selectTrackballRadius2(Camera camera, Viewport vp, double x, double y) {
        if (radius2(mouseToScreen(camera, vp, x, y)) > 0.5 * Sun.Radius2) {
            double r = Math.max(Sun.Radius, 0.5 * cameraWidth(camera, vp));
            return r * r;
        }
        return Sun.Radius2;
    }

    public static Quat calcTrackballDelta(Camera camera, Viewport vp, double startX, double startY, double endX, double endY, double refRadius2) {
        Quat dragRotation = camera.getDragRotation();
        Vec3 start = dragRotation.rotateInverseVector(trackballPoint(mouseToScreen(camera, vp, startX, startY), refRadius2));
        Vec3 end = dragRotation.rotateInverseVector(trackballPoint(mouseToScreen(camera, vp, endX, endY), refRadius2));
        return Quat.calcRotation(start, end);
    }

    private static double radius2(Vec2 p) {
        return p.x * p.x + p.y * p.y;
    }

    private static Vec3 trackballPoint(Vec2 p, double refRadius2) {
        double radius2 = radius2(p);
        double halfRadius2 = 0.5 * refRadius2;
        double z = radius2 <= halfRadius2 ? Math.sqrt(refRadius2 - radius2) : halfRadius2 / Math.sqrt(radius2);
        return new Vec3(p.x, p.y, z);
    }

    @Nullable
    private static Vec3 intersectSphere(Vec2 p) {
        double radius2 = radius2(p);
        return radius2 > Sun.Radius2 ? null : new Vec3(p.x, p.y, Math.sqrt(Sun.Radius2 - radius2));
    }

    @Nullable
    private static Vec3 intersectPlane(Vec2 p, Vec3 planeNormal) {
        double denom = planeNormal.z;
        if (Math.abs(denom) < PLANE_Z_EPS)
            return null;
        return new Vec3(p.x, p.y, -(planeNormal.x * p.x + planeNormal.y * p.y) / denom);
    }

    @Nullable
    static Vec3 unprojectToOutputSphere(Camera camera, Viewport vp, double x, double y, Quat outputRotation) {
        Vec3 hitPoint = intersectSphere(mouseToScreen(camera, vp, x, y));
        return hitPoint == null ? null : Quat.rotate(camera.getDragRotation(), outputRotation).rotateInverseVector(hitPoint);
    }

    @Nullable
    static Vec3 unprojectToCurrentViewSphereOrPlane(Camera camera, Viewport vp, double x, double y) {
        Quat dragRotation = camera.getDragRotation();
        Vec2 p = mouseToScreen(camera, vp, x, y);

        Vec3 spherePoint = intersectSphere(p);
        if (spherePoint != null) {
            Vec3 currentViewHitPoint = dragRotation.rotateInverseVector(spherePoint);
            if (currentViewHitPoint.z > 0.)
                return currentViewHitPoint;
        }

        Vec3 planePoint = intersectPlane(p, dragRotation.rotateVector(Vec3.ZAxis));
        return planePoint == null ? null : dragRotation.rotateInverseVector(planePoint);
    }

    private ViewportMath() {}
}
