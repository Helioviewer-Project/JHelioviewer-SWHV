package org.helioviewer.jhv.gui.component;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.EventQueue;

import javax.annotation.Nullable;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSplitPane;

import org.helioviewer.jhv.gui.MainFrame;

// The canvas shares a vertical split pane with the optional Timelines panel; the transport row is at the bottom.
@SuppressWarnings("serial")
public final class MainContentPanel extends JPanel {

    public enum TimelinesSize {COLLAPSED, NORMAL, MAXIMIZED}

    private static final int DIVIDER_SIZE = 5;
    private static final double NORMAL_RESIZE_WEIGHT = 0.75;

    private final JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT);
    private final JPanel timelineContainer = new JPanel(new BorderLayout());
    private TimelinesSize size = TimelinesSize.COLLAPSED;
    private boolean surfaceHidden;
    // The divider at normal size, kept while collapsed or maximized; negative before the user sets one.
    private int dividerLocation = -1;

    public MainContentPanel(Component mainComponent, Component transport) {
        // The Timelines panel stays in the split pane: hidden without Timelines, at its preferred height when collapsed.
        splitPane.setBorder(null);
        splitPane.setTopComponent(mainComponent);
        splitPane.setBottomComponent(timelineContainer);

        setLayout(new BorderLayout());
        setMinimumSize(new Dimension());
        add(splitPane, BorderLayout.CENTER);
        add(transport, BorderLayout.PAGE_END);
        updateLayout();
    }

    public void setTimelinesPanel(@Nullable JComponent panel) {
        saveDivider();
        timelineContainer.removeAll();
        if (panel != null)
            timelineContainer.add(panel, BorderLayout.CENTER);
        updateLayout();
    }

    public void setTimelinesSize(TimelinesSize _size) {
        saveDivider();
        size = _size;
        updateLayout();
    }

    private void saveDivider() {
        if (splitPane.getDividerSize() == DIVIDER_SIZE)
            dividerLocation = splitPane.getDividerLocation();
    }

    private void updateLayout() {
        boolean hasContent = timelineContainer.getComponentCount() != 0;
        TimelinesSize shown = hasContent ? size : TimelinesSize.COLLAPSED;
        timelineContainer.setVisible(hasContent);
        setSurfaceHidden(shown == TimelinesSize.MAXIMIZED);
        switch (shown) {
            case MAXIMIZED -> {
                splitPane.setDividerSize(0);
                splitPane.setResizeWeight(0);
                splitPane.setDividerLocation(0);
            }
            case NORMAL -> {
                splitPane.setDividerSize(DIVIDER_SIZE);
                splitPane.setResizeWeight(NORMAL_RESIZE_WEIGHT);
                if (dividerLocation < 0)
                    splitPane.resetToPreferredSizes();
                else
                    splitPane.setDividerLocation(dividerLocation);
            }
            case COLLAPSED -> {
                // The canvas takes all space beyond the panel's preferred height.
                splitPane.setDividerSize(0);
                splitPane.setResizeWeight(1);
                splitPane.resetToPreferredSizes();
            }
        }
        revalidate();
        repaint();
    }

    // The canvas surface is hidden under a maximized Timelines panel and shown again after the layout settles.
    private void setSurfaceHidden(boolean hidden) {
        if (surfaceHidden == hidden)
            return;
        surfaceHidden = hidden;
        if (hidden)
            MainFrame.setRenderSurfaceVisible(false);
        else
            EventQueue.invokeLater(() -> {
                if (!surfaceHidden)
                    MainFrame.setRenderSurfaceVisible(true);
            });
    }

}
