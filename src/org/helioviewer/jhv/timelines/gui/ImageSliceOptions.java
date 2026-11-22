package org.helioviewer.jhv.timelines.gui;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.UIManager;

import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.layers.filters.SliderFilterPanel;
import org.helioviewer.jhv.layers.selector.ImageLayerOptions;
import org.helioviewer.jhv.timelines.image.ImageSlice;

// One mode under the other; the TimeHeight sector and points under TimeHeight, laid out as the image Sector row.
@SuppressWarnings("serial")
final class ImageSliceOptions extends JPanel {

    ImageSliceOptions() {
        super(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(0, 2, 1, 2));
        ImageSlice slice = ImageSlice.instance();

        JPanel height = new JPanel(new GridBagLayout());
        GridBagConstraints hc = new GridBagConstraints();
        hc.gridy = 0;
        ImageLayerOptions.addFilterRow(height, hc, SliderFilterPanel.sector(slice::getPositionAngle, slice::getWidth, slice::setSector));
        hc.gridy++;
        JButton clear = new JButton("Clear points");
        clear.setToolTipText("Hold Shift and click to draw a line of points, release Shift to end it; Alt+click a point to delete it; each segment shows its speed");
        clear.addActionListener(e -> slice.clearMarks());
        JPanel clearRow = new JPanel(new BorderLayout());
        clearRow.add(clear, BorderLayout.LINE_START);
        hc.gridx = 0;
        hc.gridwidth = 2;
        hc.fill = GridBagConstraints.HORIZONTAL;
        height.add(clearRow, hc);
        ComponentUtils.setEnabled(height, slice.getMode() == ImageSlice.Mode.Height);

        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.weightx = 1;
        c.anchor = GridBagConstraints.LINE_START;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.gridy = 0;
        ButtonGroup modeGroup = new ButtonGroup();
        for (ImageSlice.Mode mode : ImageSlice.Mode.values()) {
            JRadioButton item = new JRadioButton(mode.toString(), mode == slice.getMode());
            item.addActionListener(e -> {
                slice.setMode(mode);
                ComponentUtils.setEnabled(height, mode == ImageSlice.Mode.Height);
            });
            modeGroup.add(item);
            add(item, c);
            c.gridy++;
            if (mode == ImageSlice.Mode.Height) {
                // Under the radio's text; the name labels add 1 of their own.
                Insets insets = c.insets;
                int text = item.getInsets().left + UIManager.getIcon("RadioButton.icon").getIconWidth() + item.getIconTextGap();
                c.insets = new Insets(0, text - 1, 0, 0);
                add(height, c);
                c.insets = insets;
                c.gridy++;
            }
        }
    }

}
