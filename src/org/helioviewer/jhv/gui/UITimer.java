package org.helioviewer.jhv.gui;

import java.util.ArrayList;

import javax.swing.Timer;

import org.helioviewer.jhv.gui.component.BusyIndicator;

public final class UITimer {

    public interface LazyComponent {
        void lazyRepaint();
    }

    private static final ArrayList<LazyComponent> lazyComponents = new ArrayList<>();

    public static void start() {
        new Timer(1000 / 10, e -> action()).start();
    }

    public static void register(LazyComponent component) {
        if (!lazyComponents.contains(component))
            lazyComponents.add(component);
    }

    private static void action() {
        BusyIndicator.incrementAngle();
        lazyComponents.forEach(LazyComponent::lazyRepaint);
    }

    private UITimer() {}
}
