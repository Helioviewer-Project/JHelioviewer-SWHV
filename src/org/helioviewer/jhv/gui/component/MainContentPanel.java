package org.helioviewer.jhv.gui.component;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;

import javax.swing.JPanel;

import org.helioviewer.jhv.timelines.chart.PlotControls;

@SuppressWarnings("serial")
public final class MainContentPanel extends JPanel {
    private final PlotControls timelines = new PlotControls();

    public MainContentPanel(Component mainComponent, Component transport) {
        super(new BorderLayout());
        setMinimumSize(new Dimension());
        add(mainComponent, BorderLayout.CENTER);
        add(transport, BorderLayout.PAGE_END);
    }

    public PlotControls timelines() {
        return timelines;
    }
}
