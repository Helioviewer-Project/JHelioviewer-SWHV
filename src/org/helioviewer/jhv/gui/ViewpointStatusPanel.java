package org.helioviewer.jhv.gui;

import org.helioviewer.jhv.astronomy.Position;
import org.helioviewer.jhv.astronomy.Sun;
import org.helioviewer.jhv.display.StatusText;
import org.helioviewer.jhv.opengl.GLRenderer;
import org.helioviewer.jhv.time.JHVTime;

@SuppressWarnings("serial")
final class ViewpointStatusPanel extends StatusPanel.StatusPlugin implements UITimer.LazyComponent {

    private double distance;
    private JHVTime time = Sun.StartEarth.time;

    ViewpointStatusPanel() {
        lazyRepaint();
        UITimer.register(this);
    }

    @Override
    public void lazyRepaint() {
        Position viewpoint = GLRenderer.getDisplayedViewpoint();
        if (distance == viewpoint.distance && time.milli == viewpoint.time.milli)
            return;

        distance = viewpoint.distance;
        time = viewpoint.time;

        setText(StatusText.viewpoint(viewpoint));
    }

}
