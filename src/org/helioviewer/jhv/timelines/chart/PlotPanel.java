package org.helioviewer.jhv.timelines.chart;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.function.Consumer;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;

import org.helioviewer.jhv.app.Settings;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.MainContentPanel.TimelinesSize;
import org.helioviewer.jhv.timelines.draw.DrawConstants;

import com.jidesoft.swing.JideButton;

// The graph above a row of the collapse and maximize buttons, under the axis column, and the interval strip.
@SuppressWarnings("serial")
public final class PlotPanel extends JPanel {

    private static final String EXPANDED = "display.timelines.expanded";

    private final JScrollPane scrollPane = new JScrollPane(new ChartDrawGraphPane(), JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    private final ChartDrawIntervalPane intervalPane = new ChartDrawIntervalPane();
    private final JideButton collapseButton = new JideButton();
    private final JideButton maximizeButton = new JideButton();
    private final Consumer<TimelinesSize> sizeListener;

    private boolean expanded = !"false".equals(Settings.getProperty(EXPANDED));
    private boolean maximized;

    public PlotPanel(Consumer<TimelinesSize> _sizeListener) {
        super(new BorderLayout());
        sizeListener = _sizeListener;
        scrollPane.setBorder(null);
        add(scrollPane, BorderLayout.CENTER);

        collapseButton.setFont(Buttons.getMaterialFont(12));
        collapseButton.addActionListener(e -> {
            expanded = !expanded;
            maximized = false;
            Settings.setProperty(EXPANDED, Boolean.toString(expanded));
            applySize();
        });
        maximizeButton.setFont(Buttons.getMaterialFont(12));
        maximizeButton.addActionListener(e -> {
            maximized = !maximized;
            applySize();
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        buttons.setPreferredSize(new Dimension(DrawConstants.GRAPH_LEFT_SPACE, ChartDrawIntervalPane.STRIP_HEIGHT));
        buttons.add(collapseButton);
        buttons.add(maximizeButton);

        JPanel row = new JPanel(new BorderLayout());
        row.add(buttons, BorderLayout.LINE_START);
        row.add(intervalPane, BorderLayout.CENTER);
        add(row, BorderLayout.PAGE_END);

        // The strip ends where the graph does, left of its scrollbar.
        JScrollBar scrollBar = scrollPane.getVerticalScrollBar();
        scrollBar.addComponentListener(new ComponentAdapter() {
            private void alignRow() {
                int right = scrollBar.isVisible() ? scrollBar.getPreferredSize().width : 0;
                row.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, right));
            }

            @Override
            public void componentShown(ComponentEvent e) {
                alignRow();
            }

            @Override
            public void componentHidden(ComponentEvent e) {
                alignRow();
            }
        });
        applySize();
    }

    // Collapsed, only the buttons remain.
    private void applySize() {
        scrollPane.setVisible(expanded);
        intervalPane.setVisible(expanded);
        maximizeButton.setVisible(expanded);
        collapseButton.setText(expanded ? Buttons.chevronDownGlyph : Buttons.chevronRightGlyph);
        collapseButton.setToolTipText(expanded ? "Hide plot" : "Show plot");
        maximizeButton.setText(maximized ? Buttons.chevronDownGlyph : Buttons.chevronUpGlyph);
        maximizeButton.setToolTipText(maximized ? "Restore plot" : "Maximize plot");
        sizeListener.accept(!expanded ? TimelinesSize.COLLAPSED : maximized ? TimelinesSize.MAXIMIZED : TimelinesSize.NORMAL);
    }

}
