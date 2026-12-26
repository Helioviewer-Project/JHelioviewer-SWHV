package org.helioviewer.jhv.gui.dialog;

import java.awt.Component;
import java.awt.Dimension;
import java.net.URI;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;

import org.helioviewer.jhv.app.CompletionNotifications;
import org.helioviewer.jhv.app.Log;
import org.helioviewer.jhv.gui.ComponentUtils;
import org.helioviewer.jhv.gui.DesktopIntegration;
import org.helioviewer.jhv.gui.component.HTMLPane;
import org.helioviewer.jhv.gui.component.WrappedTable;
import org.helioviewer.jhv.layers.Frames;
import org.helioviewer.jhv.layers.ImageData;
import org.helioviewer.jhv.layers.ImageLayer;
import org.helioviewer.jhv.metadata.FitsMetaData;
import org.helioviewer.jhv.metadata.MetaData;
import org.helioviewer.jhv.metadata.MetaDataXml;
import org.helioviewer.jhv.thread.Task;

import com.google.common.html.HtmlEscapers;
import com.jidesoft.dialog.ButtonPanel;
import com.jidesoft.swing.JideSplitPane;

@SuppressWarnings("serial")
public final class MetaDataDialog extends BaseDialog {

    private final JideSplitPane content = new JideSplitPane(JideSplitPane.VERTICAL_SPLIT);
    private final JButton exportFitsButton = new JButton("Export FITS Header as XML");

    private final FitsModel fitsModel = new FitsModel();
    private final WrappedTable fitsTable = new WrappedTable();
    private final HTMLPane basicArea = new HTMLPane();
    private final HTMLPane hvArea = new HTMLPane();
    private String exportXml;
    private String exportFilename;
    private int metadataRequest;

    private static MetaDataDialog instance;

    // Shared by all image layers: a shown window stays referenced by AWT until disposed.
    public static MetaDataDialog getInstance() {
        return instance == null ? instance = new MetaDataDialog() : instance;
    }

    private MetaDataDialog() {
        super("Image Information", false);

        fitsTable.setModel(fitsModel);
        fitsTable.setRowSorter(new TableRowSorter<>(fitsModel));
        fitsTable.setIntercellSpacing(new Dimension(0, 0));
        int keywordWidth = new JLabel("MMMMMMMM").getPreferredSize().width;
        fitsTable.getColumnModel().getColumn(0).setMinWidth(keywordWidth);
        fitsTable.getColumnModel().getColumn(0).setMaxWidth(keywordWidth);
        fitsTable.getColumnModel().getColumn(1).setCellRenderer(new EscapedRenderer());
        fitsTable.getColumnModel().getColumn(2).setCellRenderer(new EscapedRenderer());

        setInitFocusedComponent(fitsTable);
        com.jidesoft.swing.SearchableUtils.installSearchable(fitsTable);
        basicArea.addHyperlinkListener(DesktopIntegration.hyperOpenURL);
        basicArea.setPreferredSize(new Dimension(600, 100));
        hvArea.setPreferredSize(new Dimension(600, 100));

        content.add(new JScrollPane(basicArea));
        content.add(new JScrollPane(fitsTable));
        content.add(new JScrollPane(hvArea));
        exportFitsButton.addActionListener(_ -> exportFitsHeader());
    }

    @Override
    public ButtonPanel createButtonPanel() {
        AbstractAction close = ComponentUtils.hideAction(this);
        setDefaultAction(close);
        setDefaultCancelAction(close);

        JButton button = new JButton(close);
        button.setText("Close");

        ButtonPanel panel = new ButtonPanel();
        panel.add(button, ButtonPanel.AFFIRMATIVE_BUTTON);
        panel.add(exportFitsButton, ButtonPanel.OTHER_BUTTON);

        return panel;
    }

    @Override
    public JComponent createContentPanel() {
        return content;
    }

    @Override
    public void showDialog() {
        fitsTable.updateRowHeights();
        super.showDialog();
        setMinimumSize(getSize());
    }

    public void setMetaData(ImageLayer layer) {
        fitsModel.setRows(List.of());
        hvArea.setText("");
        exportXml = null;
        exportFilename = null;
        exportFitsButton.setEnabled(false);
        int request = ++metadataRequest;

        ImageData imageData = layer.getImageData();
        Frames.Frame frame = imageData == null ? layer.frames().valueAt(0) : imageData.frame();
        MetaData metadata = frame.metaData();
        URI sourceUri = metadata.getSourceUri();
        boolean hasSourceUri = !sourceUri.equals(MetaData.UNKNOWN_SOURCE_URI);
        String source = HtmlEscapers.htmlEscaper().escape(sourceUri.toString());
        String sourceText = "Source URI: <a href=\"" + source + "\">" + source + "</a>";
        if (!(metadata instanceof FitsMetaData fitsMetadata)) {
            basicArea.setText(hasSourceUri ? sourceText : "No Helioviewer metadata available");
            return;
        }

        basicArea.setText("Observatory: " + fitsMetadata.getObservatory() + "<br/>" +
                "Instrument: " + fitsMetadata.getInstrument() + "<br/>" +
                "Detector: " + fitsMetadata.getDetector() + "<br/>" +
                "Measurement: " + fitsMetadata.getMeasurement() + "<br/>" +
                "Observation Date: " + fitsMetadata.getViewpoint().time +
                (hasSourceUri ? "<br/>" + sourceText : ""));

        String xml = frame.xml();
        String filename = MetaDataXml.exportFilename(fitsMetadata);
        Task.submitBackground("metadata", () -> parseMetadata(xml, filename), parsed -> applyMetadata(request, parsed), Log::error);
    }

    private void applyMetadata(int request, ParsedMetadata parsed) {
        if (request != metadataRequest)
            return;

        fitsModel.setRows(parsed.fits);
        hvArea.setText(parsed.helioviewer);

        exportXml = parsed.exportXml;
        exportFilename = parsed.exportFilename;
        exportFitsButton.setEnabled(true);

        if (isVisible()) {
            fitsTable.updateRowHeights();
            pack();
        }
    }

    private static ParsedMetadata parseMetadata(String xml, String filename) throws Exception {
        MetaDataXml.Parsed parsed = MetaDataXml.parse(xml);
        StringBuilder helioviewer = new StringBuilder();
        for (MetaDataXml.Entry entry : parsed.helioviewer())
            helioviewer.append(entry.name()).append(": ").append(entry.text()).append("<br/>");
        return new ParsedMetadata(parsed.fits(), helioviewer.toString(), xml, filename);
    }

    private void exportFitsHeader() {
        String xml = exportXml;
        String filename = exportFilename;
        if (xml == null || filename == null)
            return;

        Task.submitBackground("metadata-export", () -> MetaDataXml.export(filename, xml),
                CompletionNotifications::fileReady, (logContext, t) -> Log.error("Failed to write metadata", t));
    }

    // The wrapped text is HTML, header text is not.
    private static class EscapedRenderer extends WrappedTable.WrappedTextRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            return super.getTableCellRendererComponent(table, HtmlEscapers.htmlEscaper().escape((String) value), isSelected, hasFocus, row, column);
        }
    }

    private static class FitsModel extends AbstractTableModel {

        private static final String[] COLUMNS = {"Keyword", "Value", "Comment"};

        private List<MetaDataXml.Entry> rows = List.of();

        void setRows(List<MetaDataXml.Entry> _rows) {
            rows = _rows;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS[column];
        }

        @Override
        public Object getValueAt(int row, int column) {
            MetaDataXml.Entry value = rows.get(row);
            return switch (column) {
                case 0 -> value.name();
                case 1 -> value.text();
                case 2 -> value.comment();
                default -> "";
            };
        }

        @Override
        public Class<?> getColumnClass(int column) {
            return String.class;
        }

    }

    private record ParsedMetadata(List<MetaDataXml.Entry> fits, String helioviewer, String exportXml, String exportFilename) {}

}
