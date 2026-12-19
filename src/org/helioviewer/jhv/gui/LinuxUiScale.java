package org.helioviewer.jhv.gui;

import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.Method;

import org.helioviewer.jhv.app.Log;

public final class LinuxUiScale {

    private LinuxUiScale() {
    }

    // JBR's X11 toolkit can ignore GDK_SCALE if neither desktop settings nor Xft supplies a base scale.
    public static void applyGdkFallback() {
        if (System.getenv("GDK_SCALE") == null || System.getProperty("sun.java2d.uiScale") != null
                || !"true".equals(System.getProperty("sun.java2d.uiScale.enabled", "true")))
            return;

        GraphicsDevice[] screens = GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices();
        if (screens.length == 0)
            return;
        Class<?> deviceClass = screens[0].getClass();
        if (!"sun.awt.X11GraphicsDevice".equals(deviceClass.getName()))
            return;

        try {
            Method dpiInfo = deviceClass.getMethod("getDpiInfo");
            Method setXftDpi = deviceClass.getMethod("setXftDpi", int.class);
            Method displayChanged = deviceClass.getMethod("displayChanged");

            for (GraphicsDevice screen : screens) {
                if (screen.getDefaultConfiguration().getDefaultTransform().getScaleX() != 1
                        || !needsGdkFallback((String[][]) dpiInfo.invoke(screen)))
                    return;
            }
            setXftDpi.invoke(null, 96);
            for (GraphicsDevice screen : screens)
                displayChanged.invoke(screen);
        } catch (NoSuchMethodException e) {
            // The fallback requires JBR's X11 scaling methods.
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.warn("Could not apply the JBR X11 scale fallback", e);
        }
    }

    private static boolean needsGdkFallback(String[][] info) {
        boolean noXftDpi = false;
        boolean noDesktopScale = false;
        int gdkScale = 0;
        double gdkDpiScale = 1;
        for (String[] setting : info) {
            String value = setting[1];
            switch (setting[0]) {
                case "Xft.DPI" -> noXftDpi = "undefined".equals(value) || "0".equals(value);
                case "GSettings scale factor" -> noDesktopScale = "undefined".equals(value);
                case "GDK_SCALE" -> gdkScale = "undefined".equals(value) ? 0 : Integer.parseInt(value);
                case "GDK_DPI_SCALE" -> gdkDpiScale = "undefined".equals(value) ? 1 : Double.parseDouble(value);
            }
        }
        return noXftDpi && noDesktopScale && Math.round(gdkScale * gdkDpiScale) > 1;
    }
}
