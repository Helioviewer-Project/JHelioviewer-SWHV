package org.helioviewer.jhv.layers.selector;

import java.awt.BorderLayout;

import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SpinnerNumberModel;
import javax.swing.text.DefaultFormatter;

import org.helioviewer.jhv.gui.component.JHVSpinner;
import org.helioviewer.jhv.io.ImageRequestSettings;
import org.helioviewer.jhv.io.SamplingModel;

// Edits and shows the sampling of the image request settings.
@SuppressWarnings("serial")
public final class SamplingPanel extends JPanel implements ImageRequestSettings.Listener {

    private final ImageRequestSettings settings = ImageRequestSettings.instance();
    private final SamplingModel model = new SamplingModel(settings);
    private final JHVSpinner valueSpinner = new JHVSpinner(1, 1, SamplingModel.CADENCE_MAX, 1);
    private final JComboBox<SamplingModel.Unit> unitCombo = new JComboBox<>(SamplingModel.Unit.values());
    private boolean syncing;

    public SamplingPanel() {
        super(new BorderLayout(5, 0));

        JHVSpinner.NumberEditor editor = (JHVSpinner.NumberEditor) valueSpinner.getEditor();
        editor.getTextField().setColumns(6);
        editor.getFormat().setGroupingUsed(false);
        ((DefaultFormatter) editor.getTextField().getFormatter()).setCommitsOnValidEdit(true);
        unitCombo.addActionListener(e -> unitChanged());
        valueSpinner.addChangeListener(e -> valueChanged());
        sync();
        settings.addListener(this);

        valueSpinner.setToolTipText("Sampling");
        unitCombo.setToolTipText("Sampling");
        add(valueSpinner, BorderLayout.CENTER);
        add(unitCombo, BorderLayout.LINE_END);
        JLabel samplingLabel = new JLabel("Sampling");
        samplingLabel.setBorder(BorderFactory.createEmptyBorder(0, 1, 0, 0));
        samplingLabel.setLabelFor(unitCombo);
        add(samplingLabel, BorderLayout.PAGE_START);
    }

    private void sync() {
        syncing = true;
        try {
            unitCombo.setSelectedItem(model.unit());
            SpinnerNumberModel spinner = (SpinnerNumberModel) valueSpinner.getModel();
            if (spinner.getNumber().intValue() > model.maximum())
                spinner.setValue(model.maximum());
            spinner.setMaximum(model.maximum());
            spinner.setValue(model.value());
            valueSpinner.setEnabled(model.unit() != SamplingModel.Unit.All);
        } finally {
            syncing = false;
        }
    }

    private void valueChanged() {
        if (!syncing)
            model.setValue(((Number) valueSpinner.getValue()).intValue());
    }

    private void unitChanged() {
        if (!syncing) {
            model.chooseUnit((SamplingModel.Unit) unitCombo.getSelectedItem());
            sync();
        }
    }

    @Override
    public void samplingChanged(ImageRequestSettings.Sampling sampling) {
        if (model.apply(sampling))
            sync();
    }

}
