package org.helioviewer.jhv.layers;

public abstract class AbstractLayer implements Layer {

    protected boolean enabled;

    @Override
    public void setEnabled(boolean _enabled) {
        if (enabled == _enabled)
            return;
        enabled = _enabled;
        Layers.fireOptionsChanged(this);
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

}
