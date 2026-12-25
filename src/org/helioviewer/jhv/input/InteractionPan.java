package org.helioviewer.jhv.input;

import org.helioviewer.jhv.display.Camera;
import org.helioviewer.jhv.display.Display;
import org.helioviewer.jhv.display.DisplayController;
import org.helioviewer.jhv.display.Viewport;
import org.helioviewer.jhv.display.ViewportMath;

final class InteractionPan extends Interaction.Type {

    private int lastX;
    private int lastY;

    @Override
    void mousePressed(PointerEvent e, Viewport vp) {
        lastX = e.x();
        lastY = e.y();
    }

    @Override
    void mouseDragged(PointerEvent e, Viewport vp) {
        int x = e.x() - lastX;
        int y = e.y() - lastY;
        lastX = e.x();
        lastY = e.y();

        Camera camera = Display.getCamera();
        double m = 1 / ViewportMath.getImagePixelFactor(camera, vp);
        camera.setTranslation(camera.getTranslationX() + x * m, camera.getTranslationY() - y * m);
        DisplayController.display();
    }

}
