package org.helioviewer.jhv.layers.selector;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.EnumMap;
import java.util.List;
import java.util.function.DoubleConsumer;

import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

import org.helioviewer.jhv.gui.component.JHVSlider;
import org.helioviewer.jhv.gui.component.SliderValueLabel;
import org.helioviewer.jhv.gui.component.TerminatedFormatterFactory;
import org.helioviewer.jhv.image.ImageProcessingSettings;
import org.helioviewer.jhv.image.ImageProcessingSettings.ScalingMode;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.layers.filters.FilterDetails;
import org.helioviewer.jhv.source.FITSSource;

@SuppressWarnings("serial")
public final class FITSSettings extends JPanel implements ImageProcessingSettings.FITSListener {

    private final ImageLayer layer;
    private final ImageProcessingSettings state;
    private boolean syncing;
    private @Nullable ImageProcessingSettings.FITSSelection selection;
    private final JLabel hduLabel = new JLabel("HDU", JLabel.RIGHT);
    private final JComboBox<FITSSource.Image> hduChoice = new JComboBox<>();
    private final JSpinner planeChoice = new JSpinner(new SpinnerNumberModel(1, 1, 1, 1));
    private List<FITSSource.Image> images = List.of();
    private final JRadioButton gammaButton = new JRadioButton("Gamma");
    private final JRadioButton betaButton = new JRadioButton("Asinh");
    private final JRadioButton alphaButton = new JRadioButton("Log");
    private final JHVSlider gammaSlider;
    private final JLabel gammaLabel;
    private final JHVSlider betaSlider;
    private final JLabel betaLabel;
    private final JHVSlider alphaSlider;
    private final JLabel alphaLabel;
    private final JFormattedTextField minClip = new JFormattedTextField(new TerminatedFormatterFactory("%g", "", -ImageProcessingSettings.CLIP_LIMIT, ImageProcessingSettings.CLIP_LIMIT));
    private final JFormattedTextField maxClip = new JFormattedTextField(new TerminatedFormatterFactory("%g", "", -ImageProcessingSettings.CLIP_LIMIT, ImageProcessingSettings.CLIP_LIMIT));
    private final EnumMap<ImageProcessingSettings.ClippingMode, JRadioButton> clippingButtons = new EnumMap<>(ImageProcessingSettings.ClippingMode.class);

    private static void bindSelectionControls(JRadioButton button, Component... components) {
        for (Component component : components) {
            component.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (component.isEnabled() && !button.isSelected()) {
                        button.setSelected(true);
                    }
                }
            });
        }
    }

    private void bindScalingMode(JRadioButton button, JHVSlider slider, ImageProcessingSettings.ScalingMode mode) {
        bindSelectionControls(button, slider);
        button.addItemListener(e -> {
            if (!syncing && button.isSelected())
                state.setScalingMode(mode);
        });
    }

    public FITSSettings(ImageLayer _layer) {
        super(new GridBagLayout());
        layer = _layer;
        state = layer.getProcessingSettings();
        ImageProcessingSettings.FITSParameters initialState = state.fitsParameters();
        gammaSlider = createSlider(ScalingMode.Gamma, initialState.gamma());
        betaSlider = createSlider(ScalingMode.Beta, initialState.beta());
        alphaSlider = createSlider(ScalingMode.Alpha, initialState.alpha());
        gammaLabel = new SliderValueLabel(ScalingMode.Gamma.formatStep(gammaSlider.getValue()), gammaSlider, ScalingMode.Gamma::formatStep);
        betaLabel = new SliderValueLabel(ScalingMode.Beta.formatStep(betaSlider.getValue()), betaSlider, ScalingMode.Beta::formatStep);
        alphaLabel = new SliderValueLabel(ScalingMode.Alpha.formatStep(alphaSlider.getValue()), alphaSlider, ScalingMode.Alpha::formatStep);
        state.addFITSListener(this);

        gammaButton.setToolTipText("<html><body>pixel<sup>1/γ</sup>");
        betaButton.setToolTipText("<html><body>asinh(pixel / 2<sup>β</sup>)");
        alphaButton.setToolTipText("<html><body>log1p(10<sup>α</sup>⋅pixel) / log1p(10<sup>α</sup>)");

        ButtonGroup scalingGroup = new ButtonGroup();
        scalingGroup.add(gammaButton);
        scalingGroup.add(betaButton);
        scalingGroup.add(alphaButton);

        gammaSlider.addChangeListener(e -> {
            if (!syncing)
                state.setGamma(ScalingMode.Gamma.valueOf(gammaSlider.getValue()));
        });
        betaSlider.addChangeListener(e -> {
            if (!syncing)
                state.setBeta(ScalingMode.Beta.valueOf(betaSlider.getValue()));
        });
        alphaSlider.addChangeListener(e -> {
            if (!syncing)
                state.setAlpha(ScalingMode.Alpha.valueOf(alphaSlider.getValue()));
        });

        bindScalingMode(gammaButton, gammaSlider, ImageProcessingSettings.ScalingMode.Gamma);
        bindScalingMode(betaButton, betaSlider, ImageProcessingSettings.ScalingMode.Beta);
        bindScalingMode(alphaButton, alphaSlider, ImageProcessingSettings.ScalingMode.Alpha);

        minClip.setColumns(5);
        minClip.addPropertyChangeListener("value", e -> applyClipValue(minClip, state::setClippingMin));
        maxClip.setColumns(5);
        maxClip.addPropertyChangeListener("value", e -> applyClipValue(maxClip, state::setClippingMax));

        // Leave room for the value text in the indented row.
        Insets margin = minClip.getMargin();
        Insets rangeMargin = new Insets(margin.top, 2, margin.bottom, 2);
        minClip.setMargin(rangeMargin);
        maxClip.setMargin(rangeMargin);
        JPanel rangePanel = new JPanel(new GridLayout(1, 2, 4, 0));
        rangePanel.setBorder(BorderFactory.createEmptyBorder(0, 18, 0, 0));
        rangePanel.add(minClip);
        rangePanel.add(maxClip);

        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        FilterDetails.addRow(this, c, hduLabel, hduChoice, planeChoice);
        c.gridx = 0;
        c.weightx = 1;
        c.gridwidth = 1;
        c.fill = GridBagConstraints.NONE;
        c.anchor = GridBagConstraints.LINE_START;
        hduLabel.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 6));
        hduLabel.setLabelFor(hduChoice);
        hduChoice.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focused) {
                JLabel label = (JLabel) super.getListCellRendererComponent(list, value, index, selected, focused);
                if (value instanceof FITSSource.Image image)
                    label.setText(image.label());
                return label;
            }
        });
        hduChoice.setPrototypeDisplayValue(new FITSSource.Image(0, "Image HDU", 1));
        hduChoice.setToolTipText("Image HDU");
        planeChoice.putClientProperty("JComponent.minimumWidth", 0);
        ((JSpinner.DefaultEditor) planeChoice.getEditor()).getTextField().setColumns(2);
        hduChoice.addActionListener(e -> {
            if (!syncing && hduChoice.getSelectedItem() instanceof FITSSource.Image image
                    && selection != null && image.hdu() != selection.hdu()) {
                layer.selectFITS(new ImageProcessingSettings.FITSSelection(image.hdu(), 0));
            }
        });
        planeChoice.addChangeListener(e -> {
            if (!syncing && hduChoice.getSelectedItem() instanceof FITSSource.Image image) {
                layer.selectFITS(new ImageProcessingSettings.FITSSelection(image.hdu(), ((Number) planeChoice.getValue()).intValue() - 1));
            }
        });
        JLabel clippingLabel = new JLabel("Clipping");
        clippingLabel.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        add(clippingLabel, c);
        c.gridy++;

        ButtonGroup clippingGroup = new ButtonGroup();
        c.gridx = 0;
        c.weightx = 1;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        for (ImageProcessingSettings.ClippingMode clipping : ImageProcessingSettings.ClippingMode.values()) {
            String label = switch (clipping) {
                case Percentile001 -> "Percentile 0.001%";
                case Percentile05 -> "Percentile 0.5%";
                case Range -> "Range";
            };
            JRadioButton radio = new JRadioButton(label, clipping == initialState.clippingMode());
            clippingButtons.put(clipping, radio);
            boolean rangeMode = clipping == ImageProcessingSettings.ClippingMode.Range;
            if (rangeMode) {
                bindSelectionControls(radio, minClip, maxClip);
            }
            radio.addItemListener(e -> {
                if (!syncing && radio.isSelected())
                    state.setClippingMode(clipping);
            });
            clippingGroup.add(radio);

            add(radio, c);
            c.gridy++;
            if (rangeMode) {
                add(rangePanel, c);
                c.gridy++;
            }
        }

        JLabel scalingLabel = new JLabel("Scaling");
        scalingLabel.setBorder(clippingLabel.getBorder());
        add(scalingLabel, c);
        c.gridy++;
        FilterDetails.addRow(this, c, gammaButton, gammaSlider, gammaLabel);
        FilterDetails.addRow(this, c, betaButton, betaSlider, betaLabel);
        FilterDetails.addRow(this, c, alphaButton, alphaSlider, alphaLabel);

        fitsParametersChanged();
    }

    @Override
    public void fitsParametersChanged() {
        syncing = true;
        try {
            FITSSource source = layer.frames().firstFITS();
            selection = source == null ? null : source.selection();
            List<FITSSource.Image> available = source == null ? List.of() : source.images();
            if (!images.equals(available)) {
                images = available;
                hduChoice.removeAllItems();
                for (FITSSource.Image image : images)
                    hduChoice.addItem(image);
            }
            int planes = 1;
            if (selection != null) {
                for (FITSSource.Image image : images) {
                    if (image.hdu() == selection.hdu()) {
                        hduChoice.setSelectedItem(image);
                        planes = image.planes();
                        break;
                    }
                }
                SpinnerNumberModel planeModel = (SpinnerNumberModel) planeChoice.getModel();
                planeModel.setMaximum(planes);
                planeModel.setValue(selection.plane() + 1);
            }
            hduLabel.setVisible(images.size() > 1);
            hduChoice.setVisible(images.size() > 1);
            String planeTooltip = FITSSource.planeTooltip(((Number) planeChoice.getValue()).intValue(), planes, source == null ? null : source.planeName());
            planeChoice.setToolTipText(planeTooltip);
            ((JSpinner.DefaultEditor) planeChoice.getEditor()).getTextField().setToolTipText(planeTooltip);
            planeChoice.setVisible(planes > 1);
            hduChoice.setEnabled(!layer.isDownloading());
            planeChoice.setEnabled(!layer.isDownloading());
            ImageProcessingSettings.FITSParameters data = state.fitsParameters();

            gammaButton.setSelected(data.scalingMode() == ScalingMode.Gamma);
            betaButton.setSelected(data.scalingMode() == ScalingMode.Beta);
            alphaButton.setSelected(data.scalingMode() == ScalingMode.Alpha);
            clippingButtons.forEach((mode, button) -> button.setSelected(mode == data.clippingMode()));

            gammaSlider.setValue(ScalingMode.Gamma.stepOf(data.gamma()));
            betaSlider.setValue(ScalingMode.Beta.stepOf(data.beta()));
            alphaSlider.setValue(ScalingMode.Alpha.stepOf(data.alpha()));
            gammaLabel.setText(ScalingMode.Gamma.formatStep(gammaSlider.getValue()));
            betaLabel.setText(ScalingMode.Beta.formatStep(betaSlider.getValue()));
            alphaLabel.setText(ScalingMode.Alpha.formatStep(alphaSlider.getValue()));

            if (differentDoubleValue(minClip.getValue(), data.clippingMin()))
                minClip.setValue(data.clippingMin());
            if (differentDoubleValue(maxClip.getValue(), data.clippingMax()))
                maxClip.setValue(data.clippingMax());

            boolean rangeMode = data.clippingMode() == ImageProcessingSettings.ClippingMode.Range;
            minClip.setEditable(rangeMode);
            maxClip.setEditable(rangeMode);
        } finally {
            syncing = false;
        }
    }

    private static boolean differentDoubleValue(Object value, double expected) {
        return !(value instanceof Number number) || number.doubleValue() != expected;
    }

    private void applyClipValue(JFormattedTextField field, DoubleConsumer setter) {
        Object value = field.getValue();
        if (!syncing && value instanceof Number number)
            setter.accept(number.doubleValue());
    }

    private static JHVSlider createSlider(ScalingMode mode, double value) {
        JHVSlider slider = new JHVSlider(mode.minStep(), mode.maxStep(), mode.stepOf(value));
        slider.setPreferredSize(new Dimension(100, slider.getPreferredSize().height));
        return slider;
    }

}
