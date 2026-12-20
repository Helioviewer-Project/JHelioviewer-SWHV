package org.helioviewer.jhv.gui.dialog;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.List;
import java.util.Vector;

import javax.swing.AbstractAction;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;

import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.component.FormPanel;
import org.helioviewer.jhv.gui.time.TimeSelectorPanel;
import org.helioviewer.jhv.io.catalog.CatalogModel;

import com.jidesoft.dialog.ButtonPanel;
import com.jidesoft.swing.SearchableUtils;

// Searches one archive shortly after its query changes and loads the selected results.
@SuppressWarnings("serial")
abstract class CatalogDialog<T> extends BaseDialog {

    private static final Dimension resultSize = new Dimension(500, 250);

    private final CatalogModel<T> model;
    private final TimeSelectorPanel timeSelectorPanel;
    private final FormPanel form = new FormPanel();
    private final List<JComboBox<String>> combos = new ArrayList<>();
    private final List<List<String>> comboItems = new ArrayList<>();
    private final JList<T> listPane = new JList<>();
    private final JLabel statusLabel = new JLabel(" ");
    private final JButton addButton = new JButton("Add");
    private List<T> shownResults = List.of();
    private boolean syncing;

    @SuppressWarnings("this-escape")
    CatalogDialog(String title, CatalogModel<T> _model) {
        super(title, true);
        model = _model;
        timeSelectorPanel = new TimeSelectorPanel(model.times());
        model.attach(new CatalogModel.View() {
            @Override public void changed() { syncView(); }
            @Override public void selectionChanged() { syncSelection(); }
            @Override public void hide() { setVisible(false); }
            @Override public void confirm(CatalogModel.Question question, Runnable ok) {
                if (JOptionPane.showConfirmDialog(CatalogDialog.this, question.text(), question.title(),
                        JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION)
                    ok.run();
            }
        });
    }

    private void syncView() {
        syncing = true;
        try {
            List<CatalogModel.Query> queries = model.queries();
            for (int i = 0; i < combos.size() && i < queries.size(); i++) {
                CatalogModel.Query query = queries.get(i);
                JComboBox<String> combo = combos.get(i);
                if (!query.items().equals(comboItems.get(i))) {
                    comboItems.set(i, List.copyOf(query.items()));
                    combo.setModel(new DefaultComboBoxModel<>(query.items().toArray(String[]::new)));
                }
                int index = query.index();
                if (index >= 0 && index < combo.getItemCount())
                    combo.setSelectedIndex(index);
                else
                    combo.setSelectedItem(null);
                combo.setEnabled(query.enabled());
            }
            boolean timeEnabled = model.timeEnabled();
            if (timeSelectorPanel.isEnabled() != timeEnabled)
                ComponentUtils.setEnabled(timeSelectorPanel, timeEnabled);
            timeSelectorPanel.sync();
            List<T> results = model.results();
            if (results != shownResults) {
                shownResults = results;
                listPane.setListData(new Vector<>(results));
                if (!results.isEmpty()) {
                    if (model.selectedCount() == results.size()) {
                        listPane.setSelectionInterval(0, results.size() - 1);
                    } else {
                        for (int i = 0; i < results.size(); i++)
                            if (model.isSelected(i))
                                listPane.addSelectionInterval(i, i);
                    }
                }
            }
        } finally {
            syncing = false;
        }
        syncSelection();
    }

    private void syncSelection() {
        statusLabel.setText(model.status());
        addButton.setText(model.addText());
        addButton.setEnabled(model.canAdd());
    }

    @Override
    public void showDialog() {
        model.show();
        try {
            super.showDialog();
        } finally {
            model.dismissed();
        }
    }

    @Override
    public JComponent createContentPanel() {
        List<CatalogModel.Query> queries = model.queries();
        for (int i = 0; i < queries.size(); i++) {
            int row = i;
            JComboBox<String> combo = new JComboBox<>();
            combo.addActionListener(e -> {
                if (!syncing)
                    model.choose(row, combo.getSelectedIndex());
            });
            combos.add(combo);
            comboItems.add(List.of());
            form.addRow(queries.get(i).label(), combo);
        }
        form.addRow("Time", timeSelectorPanel);

        listPane.addListSelectionListener(e -> {
            if (!syncing && !e.getValueIsAdjusting())
                model.setSelectedIndices(listPane.getSelectedIndices());
        });
        SearchableUtils.installSearchable(listPane);
        JScrollPane scrollPane = new JScrollPane(listPane);
        scrollPane.setPreferredSize(resultSize);

        JPanel content = new JPanel(new BorderLayout(0, GAP));
        content.add(form, BorderLayout.PAGE_START);
        content.add(scrollPane, BorderLayout.CENTER);
        content.add(statusLabel, BorderLayout.PAGE_END);
        syncView();
        return content;
    }

    @Override
    public ButtonPanel createButtonPanel() {
        AbstractAction close = ComponentUtils.hideAction(this);
        setDefaultCancelAction(close);

        addButton.setEnabled(false);
        addButton.addActionListener(e -> model.add());

        JButton cancelButton = new JButton(close);
        cancelButton.setText("Cancel");

        ButtonPanel panel = new ButtonPanel();
        panel.add(addButton, ButtonPanel.AFFIRMATIVE_BUTTON);
        panel.add(cancelButton, ButtonPanel.CANCEL_BUTTON);
        return panel;
    }

}
