package org.helioviewer.jhv.layers.viewpoint;

import javax.annotation.Nullable;

import org.helioviewer.jhv.astronomy.PositionLoad;
import org.helioviewer.jhv.astronomy.SpaceObject;

public final class SpaceObjectElement {

    private final SpaceObject target;

    private boolean selected;
    @Nullable
    private PositionLoad.Status status;

    public SpaceObjectElement(SpaceObject _target) {
        target = _target;
    }

    public SpaceObject getTarget() {
        return target;
    }

    void select() {
        selected = true;
        status = null;
    }

    void deselect() {
        selected = false;
        status = null;
    }

    void setStatus(@Nullable PositionLoad.Status _status) {
        status = _status;
    }

    public boolean isSelected() {
        return selected;
    }

    @Nullable
    public PositionLoad.Status getStatus() {
        return status;
    }

    @Override
    public String toString() {
        return target.toString();
    }

}
