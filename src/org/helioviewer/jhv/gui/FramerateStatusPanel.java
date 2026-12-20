package org.helioviewer.jhv.gui;

import org.helioviewer.jhv.display.StatusText;

@SuppressWarnings("serial")
final class FramerateStatusPanel extends StatusPanel.StatusPlugin implements UITimer.LazyComponent {

    private int fps = -1;

    FramerateStatusPanel() {
        lazyRepaint();
        UITimer.register(this);
    }

    @Override
    public void lazyRepaint() {
        int f = MainFrame.getFramerate();
        if (f != fps) {
            fps = f;
            setText(StatusText.framerate(fps));
        }
    }

}
