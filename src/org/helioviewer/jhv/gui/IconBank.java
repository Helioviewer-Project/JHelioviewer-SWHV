package org.helioviewer.jhv.gui;

import java.awt.GraphicsEnvironment;
import java.awt.Transparency;
import java.io.IOException;
import java.io.InputStream;

import javax.annotation.Nonnull;
import javax.swing.ImageIcon;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.io.FileUtils;

public final class IconBank {

    private static final ImageIcon blank = new ImageIcon(GraphicsEnvironment.getLocalGraphicsEnvironment().
            getDefaultScreenDevice().getDefaultConfiguration().
            createCompatibleImage(32, 32, Transparency.OPAQUE));

    // The enum has all the icons, you supply these enums to the getIcon method
    public enum JHVIcon {
        CLOSED_HAND("ClosedHand.gif"), CLOSED_HAND_MAC("drag.png"), HVLOGO_SMALL("hvImage_160x160.png");

        final String fname;

        JHVIcon(String _fname) {
            fname = _fname;
        }

    }

    public static ImageIcon getIcon(JHVIcon icon) {
        try (InputStream is = FileUtils.getResource("/images/" + icon.fname)) {
            return new ImageIcon(is.readAllBytes());
        } catch (IOException e) {
            Log.error("Cannot load icon " + icon.fname, e);
            return blank;
        }
    }

    @Nonnull
    public static ImageIcon getBlank() {
        return blank;
    }

    private IconBank() {}
}
