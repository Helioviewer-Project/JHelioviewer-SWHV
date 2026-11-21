package org.helioviewer.jhv.layers.selector;

import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.List;

import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;

import org.helioviewer.jhv.astronomy.Frame;
import org.helioviewer.jhv.gui.component.JHVSlider;
import org.helioviewer.jhv.gui.component.SliderValueLabel;
import org.helioviewer.jhv.layers.viewpoint.ViewpointLayerOptionsExpert;

@SuppressWarnings("serial")
final class ViewpointLayerOptionsExpertPanel extends JPanel {

    private final ViewpointLayerOptionsExpert options;

    ViewpointLayerOptionsExpertPanel(ViewpointLayerOptionsExpert _options, Runnable selectionChanged) {
        options = _options;

        JCheckBox syncCheckBox = new JCheckBox("Follow movie time", options.isSyncInterval());
        syncCheckBox.setToolTipText("Unchecked: the movie plays across the interval above");
        syncCheckBox.addActionListener(e -> options.setSyncInterval(syncCheckBox.isSelected()));

        setLayout(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.weightx = 1.;
        c.weighty = 1.;
        c.gridx = 0;
        c.fill = GridBagConstraints.BOTH;

        c.gridy = 0;
        add(syncCheckBox, c);
        c.gridy = 1;
        add(new SpaceObjectContainerPanel(options, selectionChanged), c);
        if (options.hasFrameOptions()) {
            c.gridy = 2;
            add(createFramePanel(), c);
            c.gridy = 3;
            add(createSpiralPanel(), c);
        } else {
            c.gridy = 2;
            add(createSkyPanel(), c);
        }
    }

    private JPanel createSkyPanel() {
        JCheckBox starsCheckBox = new JCheckBox("Stars", options.isStars());
        starsCheckBox.addActionListener(e -> options.setStars(starsCheckBox.isSelected()));
        JCheckBox planetsCheckBox = new JCheckBox("Planets", options.isPlanets());
        planetsCheckBox.addActionListener(e -> options.setPlanets(planetsCheckBox.isSelected()));

        JPanel skyPanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        skyPanel.add(starsCheckBox);
        skyPanel.add(planetsCheckBox);
        return skyPanel;
    }

    private JPanel createFramePanel() {
        JPanel framePanel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.anchor = GridBagConstraints.LINE_START;
        c.gridx = 0;
        c.gridy = 0;
        c.weightx = 1.;
        framePanel.add(new JLabel("Frame"), c);
        JPanel radios = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));

        ButtonGroup modeGroup = new ButtonGroup();
        for (Frame frame : List.of(Frame.SOLO_HCI, Frame.SOLO_HEEQ, Frame.SOLO_HEE)) {
            JRadioButton radio = new JRadioButton(frame.uiString(), frame == options.getFrame());
            radio.addItemListener(e -> {
                if (radio.isSelected())
                    options.setFrame(frame);
            });
            radios.add(radio);
            modeGroup.add(radio);
        }

        JCheckBox relativeCheckBox = new JCheckBox("Relative longitude", options.isRelative());
        relativeCheckBox.addActionListener(e -> options.setRelative(relativeCheckBox.isSelected()));
        c.gridy = 1;
        framePanel.add(radios, c);
        c.gridy = 2;
        framePanel.add(relativeCheckBox, c);
        return framePanel;
    }

    private JPanel createSpiralPanel() {
        JCheckBox spiralCheckBox = new JCheckBox("Spiral", options.isSpiral());
        JHVSlider spiralSlider = new JHVSlider(ViewpointLayerOptionsExpert.MIN_SPEED_SPIRAL, ViewpointLayerOptionsExpert.MAX_SPEED_SPIRAL, options.getSpiralSpeedValue());
        // The row gives the width, as for the image sliders.
        spiralSlider.setPreferredSize(new Dimension(100, spiralSlider.getPreferredSize().height));
        JLabel spiralLabel = new SliderValueLabel(options.getSpiralSpeedValue() + " km/s", spiralSlider, step -> step + " km/s");
        spiralSlider.setEnabled(options.isSpiral());
        spiralLabel.setEnabled(options.isSpiral());
        spiralCheckBox.addActionListener(e -> {
            boolean selected = spiralCheckBox.isSelected();
            options.setSpiral(selected);
            spiralSlider.setEnabled(selected);
            spiralLabel.setEnabled(selected);
        });
        spiralSlider.addChangeListener(e -> {
            options.setSpiralSpeed(spiralSlider.getValue());
            spiralLabel.setText(options.getSpiralSpeedValue() + " km/s");
        });

        JPanel spiralPanel = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        ImageLayerOptions.addFilterRow(spiralPanel, c, spiralCheckBox, spiralSlider, spiralLabel);
        return spiralPanel;
    }

}
