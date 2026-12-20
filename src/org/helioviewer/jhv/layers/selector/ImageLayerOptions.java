package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.HierarchyEvent;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;

import org.helioviewer.jhv.gui.UIGlobals;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.ImageLayers;
import org.helioviewer.jhv.layers.filters.ChannelMixerPanel;
import org.helioviewer.jhv.layers.filters.DifferencePanel;
import org.helioviewer.jhv.layers.filters.FilterDetails;
import org.helioviewer.jhv.layers.filters.ImageFilterPanel;
import org.helioviewer.jhv.layers.filters.LUTPanel;
import org.helioviewer.jhv.layers.filters.RangeSliderFilterPanel;
import org.helioviewer.jhv.layers.filters.SliderFilterPanel;
import org.helioviewer.jhv.time.TimeUtils;

import com.jidesoft.swing.JideButton;
import com.jidesoft.swing.JideToggleButton;

@SuppressWarnings("serial")
final class ImageLayerOptions extends JPanel {

    // Disclosures shared by the options of all image layers.
    private static boolean adjustmentsExpanded;
    private static boolean fitsExpanded;

    private final JLabel rangeStart = new JLabel();
    private final JLabel rangeEnd = new JLabel();
    private final JLabel frameCount = new JLabel();
    private final FITSSettings fitsSettings;
    private final JideToggleButton fitsButton = new JideToggleButton(Buttons.fitsRight);
    private final JPanel adjustmentsPanel = new JPanel(new GridBagLayout());
    private final JideToggleButton adjButton = new JideToggleButton(Buttons.adjustmentsRight);
    private final LUTPanel lutPanel;

    ImageLayerOptions(ImageLayer layer) {
        super(new GridBagLayout());
        fitsSettings = new FITSSettings(layer);
        FilterDetails opacityPanel = SliderFilterPanel.opacity(layer);
        FilterDetails blendPanel = SliderFilterPanel.blend(layer);
        JPanel channelMixerPanel = ChannelMixerPanel.create(layer);
        lutPanel = new LUTPanel(layer);
        FilterDetails levelsPanel = RangeSliderFilterPanel.levels(layer);
        FilterDetails sharpenPanel = SliderFilterPanel.sharpen(layer);
        FilterDetails imageFilterPanel = ImageFilterPanel.create(layer);

        setBorder(BorderFactory.createEmptyBorder(0, 2, 1, 2));

        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        FilterDetails.addRow(this, c, new JLabel("Time range"), createRangeControls(layer), frameCount);
        FilterDetails.addRow(this, c, DifferencePanel.create(layer));
        FilterDetails.addRow(this, c, opacityPanel);
        FilterDetails.addRow(this, c, blendPanel);
        FilterDetails.addRow(this, c, sharpenPanel);
        FilterDetails.addRow(this, c, levelsPanel);
        FilterDetails.addRow(this, c, lutPanel);
        // The channels share the Color row.
        FilterDetails.addControlLine(this, c, channelMixerPanel);
        FilterDetails.addRow(this, c, imageFilterPanel);

        GridBagConstraints adjustmentConstraints = new GridBagConstraints();
        adjustmentConstraints.gridy = 0;
        FilterDetails.addRow(adjustmentsPanel, adjustmentConstraints, RangeSliderFilterPanel.slit(layer));
        FilterDetails.addRow(adjustmentsPanel, adjustmentConstraints, RangeSliderFilterPanel.mask(layer));
        // The Sector label and Mask readout are on different lines and need not fit side by side.
        JPanel sectorPanel = new JPanel(new GridBagLayout());
        GridBagConstraints sectorConstraints = new GridBagConstraints();
        sectorConstraints.gridy = 0;
        FilterDetails.addRow(sectorPanel, sectorConstraints, SliderFilterPanel.sector(layer));
        FilterDetails.addControlLine(adjustmentsPanel, adjustmentConstraints, sectorPanel);
        FilterDetails.addRow(adjustmentsPanel, adjustmentConstraints, SliderFilterPanel.deltaCROTA(layer));
        FilterDetails.addRow(adjustmentsPanel, adjustmentConstraints, SliderFilterPanel.deltaCRVAL1(layer));
        FilterDetails.addRow(adjustmentsPanel, adjustmentConstraints, SliderFilterPanel.deltaCRVAL2(layer));
        adjustmentsPanel.setVisible(false);

        adjButton.addActionListener(e -> {
            adjustmentsExpanded = adjButton.isSelected();
            applyDisclosures();
        });

        c.gridx = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.anchor = GridBagConstraints.LINE_START;
        c.fill = GridBagConstraints.NONE;
        add(adjButton, c);
        c.gridy++;
        c.fill = GridBagConstraints.HORIZONTAL;
        add(adjustmentsPanel, c);
        fitsButton.addActionListener(e -> {
            fitsExpanded = fitsButton.isSelected();
            applyDisclosures();
        });
        c.gridy++;
        c.gridx = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.weighty = 0;
        c.anchor = GridBagConstraints.LINE_START;
        c.fill = GridBagConstraints.NONE;
        add(fitsButton, c);
        c.gridy++;
        c.fill = GridBagConstraints.HORIZONTAL;
        add(fitsSettings, c);
        // Usually refreshed through ImageLayer activation; initialize here too in case that activation already happened before panel creation.
        refresh(layer);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.PARENT_CHANGED) != 0 && getParent() != null)
                applyDisclosures();
        });
    }

    private JPanel createRangeControls(ImageLayer layer) {
        rangeStart.setFont(UIGlobals.uiFontMonoSmall);
        rangeEnd.setFont(UIGlobals.uiFontMonoSmall);
        JPanel dates = new JPanel(new BorderLayout());
        dates.add(rangeStart, BorderLayout.PAGE_START);
        dates.add(rangeEnd, BorderLayout.PAGE_END);

        JideButton sync = new JideButton(Buttons.sync);
        sync.setToolTipText("Sync remote image layers to this time range");
        sync.addActionListener(e -> ImageLayers.syncLayersSpan(layer.getStartTime(), layer.getEndTime()));

        JPanel range = new JPanel(new BorderLayout(6, 0));
        range.setBorder(BorderFactory.createEmptyBorder(0, 10, 4, 0));
        range.add(dates, BorderLayout.CENTER);
        range.add(sync, BorderLayout.LINE_END);
        return range;
    }

    private void applyDisclosures() {
        adjButton.setSelected(adjustmentsExpanded);
        adjButton.setContentAreaFilled(!adjustmentsExpanded);
        // Swing resets opacity when changing content fill.
        adjButton.setOpaque(false);
        adjButton.setText(adjustmentsExpanded ? Buttons.adjustmentsDown : Buttons.adjustmentsRight);
        adjustmentsPanel.setVisible(adjustmentsExpanded);
        fitsButton.setSelected(fitsExpanded);
        fitsButton.setContentAreaFilled(!fitsExpanded);
        fitsButton.setOpaque(false);
        fitsButton.setText(fitsExpanded ? Buttons.fitsDown : Buttons.fitsRight);
        fitsSettings.setVisible(fitsButton.isVisible() && fitsExpanded);
    }

    void refresh(ImageLayer imageLayer) {
        Frames frames = imageLayer.frames();
        boolean hasFrames = frames.valueAt(0).source() != null;
        long start = imageLayer.getStartTime();
        long end = imageLayer.getEndTime();
        rangeStart.setText(hasFrames ? TimeUtils.format(start) : "Loading…");
        rangeEnd.setVisible(hasFrames && start != end);
        rangeEnd.setText(rangeEnd.isVisible() ? TimeUtils.format(end) : "");
        int count = frames.size();
        frameCount.setText(hasFrames ? count + (count == 1 ? " frame" : " frames") : "");

        fitsButton.setVisible(frames.hasFITS());
        applyDisclosures();
        fitsSettings.fitsParametersChanged();
        lutPanel.refresh();
    }

}
