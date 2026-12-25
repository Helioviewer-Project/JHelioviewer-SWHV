package org.helioviewer.jhv.input;

import java.util.LinkedHashSet;

import javax.annotation.Nullable;

import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.math.Vec3;

public final class Interaction {

    public enum Mode {PAN, ROTATE, AXIS}

    abstract static class Type {
        abstract void mousePressed(PointerEvent e, Viewport vp);

        abstract void mouseDragged(PointerEvent e, Viewport vp);

        void mouseReleased() {}
    }

    private final InteractionAnnotate interactionAnnotate;
    private final InteractionTrackball interactionAxis;
    private final InteractionPan interactionPan;
    private final InteractionTrackball interactionRotate;
    private final Zoom zoom;

    private final LinkedHashSet<KeyInputEvent.Key> axisKeys = new LinkedHashSet<>();

    private Mode mode = Mode.ROTATE;
    @Nullable
    private Type activeDrag;
    @Nullable
    private Viewport dragViewport;

    public Interaction() {
        interactionAnnotate = new InteractionAnnotate();
        interactionAxis = InteractionTrackball.axis();
        interactionPan = new InteractionPan();
        interactionRotate = InteractionTrackball.rotate();
        zoom = new Zoom();
    }

    public void setMode(Mode _mode) {
        mode = _mode;
        Settings.setProperty("display.interaction", mode.toString());
    }

    public Mode getMode() {
        return mode;
    }

    @Nullable
    private Type getType() {
        return switch (mode) {
            case PAN -> interactionPan;
            case ROTATE -> Display.getCamera().supportsRotation() ? interactionRotate : null;
            case AXIS -> Display.getCamera().supportsRotation() ? interactionAxis : null;
        };
    }

    public void mouseWheelMoved(ScrollEvent e, Viewport vp) {
        zoom.zoom(vp, e.preciseWheelRotation());
    }

    public void mouseDragged(PointerEvent e) {
        if (activeDrag != null) {
            if (dragViewport.idx < Display.getViewports().length) {
                dragViewport = Display.getViewport(dragViewport.idx);
                activeDrag.mouseDragged(e, dragViewport);
            } else {
                mouseReleased();
            }
        }
    }

    public void mouseReleased() {
        Type drag = activeDrag;
        activeDrag = null;
        dragViewport = null;
        if (drag != null)
            drag.mouseReleased();
    }

    public void mouseClicked(PointerEvent e) {
        if (e.clickCount() == 2 && !e.shiftDown()) // shift-clicks annotate
            DisplayController.resetCamera();
    }

    public void mousePressed(PointerEvent e, Viewport vp) {
        mouseReleased();
        Type drag = e.shiftDown() ? interactionAnnotate : getType();
        if (drag != null) {
            dragViewport = vp;
            activeDrag = drag;
            drag.mousePressed(e, vp);
        }
    }

    public void keyPressed(KeyInputEvent e) {
        if (e.shiftDown()) {
            interactionAnnotate.keyPressed(e);
        } else if (e.key() == KeyInputEvent.Key.X || e.key() == KeyInputEvent.Key.Y || e.key() == KeyInputEvent.Key.Z) {
            if (axisKeys.add(e.key()))
                updateAxis();
        }
    }

    public void keyReleased(KeyInputEvent e) {
        if (axisKeys.remove(e.key()))
            updateAxis();
    }

    public void focusLost() {
        axisKeys.clear();
        updateAxis();
        mouseReleased();
    }

    private void updateAxis() {
        Vec3 axis = axisKeys.isEmpty() ? null : switch (axisKeys.getLast()) {
            case X -> Vec3.XAxis;
            case Y -> Vec3.YAxis;
            case Z -> Vec3.ZAxis;
            default -> null;
        };
        interactionAxis.setAxisOverride(axis);
    }

}
