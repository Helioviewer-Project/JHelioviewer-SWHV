package org.helioviewer.jhv.layers.swek.swing;

import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import javax.swing.Icon;

import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.event.SWEKGroup;
import org.helioviewer.jhv.layers.SWEKLayer;
import org.helioviewer.jhv.layers.swek.SWEKIconBank;
import org.helioviewer.jhv.layers.swek.SWEKIconImages;
import org.helioviewer.jhv.thread.Task;

import com.formdev.flatlaf.util.UIScale;

// Paints the event icon on the device pixels it covers
final class SWEKIcon implements Icon {
    static final int TEXT = UIScale.scale(SWEKIconImages.TEXT);
    static final int DESCRIPTION = UIScale.scale(32);

    private static final AffineTransform IDENTITY = new AffineTransform();
    private static final Map<Integer, Map<String, BufferedImage>> images = new HashMap<>();

    static {
        if (!GraphicsEnvironment.isHeadless()) {
            Set<Integer> sizes = new HashSet<>();
            for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                double scale = device.getDefaultConfiguration().getDefaultTransform().getScaleX();
                sizes.add(deviceSize(TEXT, scale));
                sizes.add(deviceSize(DESCRIPTION, scale));
            }
            if (!sizes.isEmpty())
                load(sizes);
        }
    }

    private final String iconName;
    private final int size;

    SWEKIcon(String _iconName, int _size) {
        iconName = _iconName;
        size = _size;
    }

    private static void load(Set<Integer> sizes) {
        // Reserve pending sizes so repeated paints don't queue more work.
        for (int pixels : sizes)
            images.put(pixels, Map.of());
        Set<String> names = new HashSet<>();
        for (SWEKGroup group : SWEKLayer.SESSION.catalog().getGroups())
            names.add(group.getIconKey());
        Task.submitBackground(() -> resize(names, sizes), ready -> {
            images.putAll(ready);
            for (Window window : Window.getWindows())
                window.repaint();
        }, error -> Log.warn("Cannot resize event icons", error));
    }

    private static Map<Integer, Map<String, BufferedImage>> resize(Set<String> names, Set<Integer> sizes) throws IOException {
        Map<Integer, Map<String, BufferedImage>> result = new HashMap<>();
        for (int size : sizes)
            result.put(size, new HashMap<>());
        int[] requested = sizes.stream().mapToInt(Integer::intValue).toArray();
        for (String name : names) {
            for (SWEKIconImages.Pixels pixels : SWEKIconBank.decode(name, requested)) {
                int size = pixels.width();
                BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_4BYTE_ABGR_PRE);
                // Raster elements are RGBA. The standard image stores them as ABGR.
                image.getRaster().setDataElements(0, 0, size, size, pixels.rgba());
                result.get(size).put(name, image);
            }
        }
        return result;
    }

    private static int deviceSize(int size, double scale) {
        return Math.max(1, (int) Math.round(size * scale));
    }

    // First device pixel whose center lies at or past v
    private static int snap(double v) {
        return (int) Math.ceil(v - 0.5);
    }

    @Override
    public void paintIcon(Component c, Graphics g, int x, int y) {
        Graphics2D g2 = (Graphics2D) g;
        AffineTransform transform = g2.getTransform();
        int pixels = deviceSize(size, transform.getScaleX());
        Map<String, BufferedImage> atSize = images.get(pixels);
        if (atSize == null) {
            load(Set.of(pixels));
            return;
        }
        BufferedImage image = atSize.get(iconName);
        if (image == null)
            return;
        g2.setTransform(IDENTITY);
        try {
            g2.drawImage(image, snap(transform.getTranslateX() + x * transform.getScaleX()),
                    snap(transform.getTranslateY() + y * transform.getScaleY()), null);
        } finally {
            g2.setTransform(transform);
        }
    }

    @Override
    public int getIconWidth() {
        return size;
    }

    @Override
    public int getIconHeight() {
        return size;
    }
}
