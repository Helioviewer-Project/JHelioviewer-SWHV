package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.HierarchyEvent;

import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;

import org.helioviewer.jhv.gui.CompletionNotifications;
import org.helioviewer.jhv.gui.component.Buttons;
import org.helioviewer.jhv.gui.component.CircularProgressUI;
import org.helioviewer.jhv.io.DownloadLayer;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.filters.ChannelMixerPanel;
import org.helioviewer.jhv.layers.filters.DifferencePanel;
import org.helioviewer.jhv.layers.filters.FilterDetails;
import org.helioviewer.jhv.layers.filters.ImageFilterPanel;
import org.helioviewer.jhv.layers.filters.LUTPanel;
import org.helioviewer.jhv.layers.filters.RangeSliderFilterPanel;
import org.helioviewer.jhv.layers.filters.SliderFilterPanel;

import com.jidesoft.swing.JideToggleButton;

@SuppressWarnings("serial")
public final class ImageLayerOptions extends JPanel {

    // Disclosures shared by the options of all image layers.
    private static boolean adjustmentsExpanded;
    private static boolean fitsExpanded;

    private final FITSSettings fitsSettings;
    private final JideToggleButton fitsButton = new JideToggleButton(Buttons.fitsRight);
    private final JPanel adjustmentsPanel = new JPanel(new GridBagLayout());
    private final JideToggleButton adjButton = new JideToggleButton(Buttons.adjustmentsRight);
    private final LUTPanel lutPanel;

    private final JideToggleButton downloadButton = new JideToggleButton(Buttons.download);
    private final JProgressBar progressBar = new JProgressBar();
    private DownloadProgress downloadProgress;

    ImageLayerOptions(ImageLayer layer) {
        super(new GridBagLayout());
        fitsSettings = new FITSSettings(layer);
        FilterDetails differencePanel = DifferencePanel.create(layer);
        FilterDetails opacityPanel = SliderFilterPanel.opacity(layer);
        FilterDetails blendPanel = SliderFilterPanel.blend(layer);
        JPanel channelMixerPanel = ChannelMixerPanel.create(layer);
        lutPanel = new LUTPanel(layer);
        FilterDetails levelsPanel = RangeSliderFilterPanel.levels(layer);
        FilterDetails sharpenPanel = SliderFilterPanel.sharpen(layer);
        FilterDetails imageFilterPanel = ImageFilterPanel.create(layer);

        // The sync button pads the first row by 6; the last row pads itself 3 to 4 below.
        setBorder(BorderFactory.createEmptyBorder(0, 2, 1, 2));

        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        addFilterRow(this, c, differencePanel);
        c.gridy++;
        addFilterRow(this, c, opacityPanel);
        c.gridy++;
        addFilterRow(this, c, blendPanel);
        c.gridy++;
        addFilterRow(this, c, sharpenPanel);
        c.gridy++;
        addFilterRow(this, c, levelsPanel);
        c.gridy++;
        addFilterRow(this, c, lutPanel);
        c.gridy++;
        // The channels share the Color row.
        addControlLine(this, c, channelMixerPanel);
        c.gridy++;
        addFilterRow(this, c, imageFilterPanel);
        c.gridy++;

        GridBagConstraints adjustmentConstraints = new GridBagConstraints();
        adjustmentConstraints.gridy = 0;
        addFilterRow(adjustmentsPanel, adjustmentConstraints, RangeSliderFilterPanel.slit(layer));
        adjustmentConstraints.gridy++;
        addFilterRow(adjustmentsPanel, adjustmentConstraints, RangeSliderFilterPanel.mask(layer));
        adjustmentConstraints.gridy++;
        // The Sector label and Mask readout are on different lines and need not fit side by side.
        JPanel sectorPanel = new JPanel(new GridBagLayout());
        GridBagConstraints sectorConstraints = new GridBagConstraints();
        sectorConstraints.gridy = 0;
        addFilterRow(sectorPanel, sectorConstraints, SliderFilterPanel.sector(layer));
        addControlLine(adjustmentsPanel, adjustmentConstraints, sectorPanel);
        adjustmentConstraints.gridy++;
        addFilterRow(adjustmentsPanel, adjustmentConstraints, SliderFilterPanel.deltaCROTA(layer));
        adjustmentConstraints.gridy++;
        addFilterRow(adjustmentsPanel, adjustmentConstraints, SliderFilterPanel.deltaCRVAL1(layer));
        adjustmentConstraints.gridy++;
        addFilterRow(adjustmentsPanel, adjustmentConstraints, SliderFilterPanel.deltaCRVAL2(layer));
        adjustmentsPanel.setVisible(false);

        adjButton.addActionListener(e -> {
            adjustmentsExpanded = adjButton.isSelected();
            applyDisclosures();
        });

        downloadButton.setToolTipText("Download selected layer");
        downloadButton.addActionListener(e -> {
            if (downloadButton.isSelected()) {
                Insets margin = downloadButton.getMargin();
                if (margin == null) // satisfy coverity
                    margin = new Insets(0, 0, 0, 0);
                Dimension size = downloadButton.getSize(null);
                progressBar.setPreferredSize(new Dimension(size.width - margin.left - margin.right, size.height - margin.top - margin.bottom));

                downloadButton.setText(null);
                downloadButton.add(progressBar);
                downloadButton.setToolTipText("Stop download");

                downloadProgress = new DownloadProgress();
                layer.startDownload(downloadProgress);
            } else {
                layer.cancelDownloadTask();
                if (downloadProgress != null)
                    downloadProgress.done();
            }
        });

        progressBar.setUI(new CircularProgressUI());
        progressBar.setForeground(downloadButton.getForeground());

        // A row of its own, so the disclosure does not widen the name column.
        JPanel adjustmentsRow = new JPanel(new GridBagLayout());
        GridBagConstraints rowConstraints = new GridBagConstraints();
        rowConstraints.weightx = 1;
        rowConstraints.anchor = GridBagConstraints.LINE_START;
        adjustmentsRow.add(adjButton, rowConstraints);
        rowConstraints.weightx = 0;
        adjustmentsRow.add(downloadButton, rowConstraints);
        c.gridx = 0;
        c.gridwidth = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        add(adjustmentsRow, c);
        c.gridy++;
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

    // A control line at full width without a name line of its own.
    private static void addControlLine(JPanel panel, GridBagConstraints c, Component control) {
        c.gridx = 0;
        c.gridwidth = 2;
        c.anchor = GridBagConstraints.CENTER;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(control, c);
    }

    public static void addFilterRow(JPanel panel, GridBagConstraints c, FilterDetails details) {
        addFilterRow(panel, c, details.getFirst(), details.getSecond(), details.getThird());
    }

    // The name and the value on one line, the control below them at full width.
    public static void addFilterRow(JPanel panel, GridBagConstraints c, Component name, Component control, Component value) {
        int nameLine = c.gridy;
        c.weighty = 1;

        c.gridx = 0;
        c.gridwidth = 1;
        c.weightx = 1;
        c.anchor = GridBagConstraints.LINE_START;
        c.fill = GridBagConstraints.NONE;
        // Letter stems on the box edges below.
        if (name instanceof JLabel label)
            label.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        panel.add(name, c);

        c.gridy = nameLine + 1;
        c.gridwidth = 2;
        c.anchor = GridBagConstraints.CENTER;
        c.fill = GridBagConstraints.HORIZONTAL;
        panel.add(control, c);

        c.gridy = nameLine;
        c.gridx = 1;
        c.gridwidth = 1;
        c.weightx = 0;
        c.anchor = GridBagConstraints.LINE_END;
        c.fill = GridBagConstraints.NONE;
        // Readouts, not buttons, end at the box edges below.
        Insets insets = c.insets;
        if (value instanceof JLabel || value instanceof JPanel)
            c.insets = new Insets(0, 0, 0, 2);
        panel.add(value, c);
        c.insets = insets;
        c.gridy = nameLine + 1;
    }

    void refresh(ImageLayer imageLayer) {
        downloadButton.setVisible(!imageLayer.isLocal());
        fitsButton.setVisible(imageLayer.frames().hasFITS());
        applyDisclosures();
        fitsSettings.fitsParametersChanged();
        lutPanel.refresh();
    }

    private void downloadProgress(int value) {
        if (value < 0) {
            progressBar.setIndeterminate(true);
        } else {
            progressBar.setIndeterminate(false);
            progressBar.setValue(value);
        }
    }

    private void downloadDone() {
        downloadButton.remove(progressBar);
        progressBar.setIndeterminate(false);
        progressBar.setValue(0);
        downloadButton.setToolTipText("Download selected layer");
        downloadButton.setText(Buttons.download);
        downloadButton.setSelected(false);
    }

    private final class DownloadProgress implements DownloadLayer.Progress {
        @Override
        public void progress(int percent) {
            if (downloadProgress == this)
                downloadProgress(percent);
        }

        @Override
        public void success(String result) {
            CompletionNotifications.fileReady(result);
        }

        @Override
        public void done() {
            if (downloadProgress != this)
                return;
            downloadProgress = null;
            downloadDone();
        }
    }

}
