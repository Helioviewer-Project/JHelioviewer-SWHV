package org.helioviewer.jhv.gui.status;

import org.helioviewer.jhv.gui.TransferAccess;
import org.helioviewer.jhv.gui.component.StatusPanel;
import org.helioviewer.jhv.input.InputMouseListener;
import org.helioviewer.jhv.input.PointerEvent;
import org.helioviewer.jhv.opengl.GLRenderer;

@SuppressWarnings("serial")
public final class PositionStatusPanel extends StatusPanel.StatusPlugin implements InputMouseListener {

    private final StatusText readout = new StatusText();

    public PositionStatusPanel() {
        setText(readout.initialPosition());
    }

    private void update(int x, int y) {
        setText(readout.position(x, y));
    }

    @Override
    public void mouseDragged(PointerEvent e) {
        update(e.x(), e.y());
    }

    @Override
    public void mouseMoved(PointerEvent e) {
        update(e.x(), e.y());
    }

    @Override
    public void mouseClicked(PointerEvent e) {
        maybeCopyToClipboard(e);
    }

    @Override
    public void mousePressed(PointerEvent e) {
        maybeCopyToClipboard(e);
    }

    @Override
    public void mouseReleased(PointerEvent e) {
        maybeCopyToClipboard(e);
    }

    private void maybeCopyToClipboard(PointerEvent e) {
        if (e.popupTrigger() || e.button() == 3)
            TransferAccess.writeClipboard(GLRenderer.getDisplayedViewpoint().time.toString() + getText());
    }

}
