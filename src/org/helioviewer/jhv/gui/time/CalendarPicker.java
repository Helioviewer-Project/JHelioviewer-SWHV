package org.helioviewer.jhv.gui.time;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.BoxLayout;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

import org.helioviewer.jhv.time.CalendarModel;
import org.helioviewer.jhv.time.TimeUtils;

import com.jidesoft.swing.JideButton;

// Swing date picker over CalendarModel: 3 views (days of a month, months of a year, 12-year span).
@SuppressWarnings("serial")
class CalendarPicker extends JPanel {

    private static final DefaultTableCellRenderer CENTER_RENDERER = new DefaultTableCellRenderer();

    static {
        CENTER_RENDERER.setHorizontalAlignment(DefaultTableCellRenderer.CENTER);
    }

    private final Runnable onSelect;
    private final CalendarModel model = new CalendarModel();
    private final JideButton quickBackButton = new JideButton("<<");
    private final JideButton quickForwardButton = new JideButton(">>");
    private final JideButton selectButton = new JideButton();
    private final JideButton todayButton = new JideButton();
    private final JTable table = new JTable();
    private final JPanel contentPane = new JPanel();

    CalendarPicker(Runnable _onSelect) {
        onSelect = _onSelect;
        setLayout(new BorderLayout());
        setMinimumSize(new Dimension(250, 200));

        add(buildNavigationPanel(), BorderLayout.PAGE_START);
        add(buildSelectionPanel(), BorderLayout.CENTER);
        add(buildBottomPanel(), BorderLayout.PAGE_END);
        updateDateDisplay();
    }

    private JPanel buildNavigationPanel() {
        JideButton backButton = new JideButton("<");
        JideButton forwardButton = new JideButton(">");

        JPanel backPanel = new JPanel(new FlowLayout(FlowLayout.TRAILING, 2, 2));
        backPanel.add(quickBackButton);
        backPanel.add(backButton);

        JPanel titlePanel = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 2));
        titlePanel.add(selectButton);

        JPanel forwardPanel = new JPanel(new FlowLayout(FlowLayout.LEADING, 2, 2));
        forwardPanel.add(forwardButton);
        forwardPanel.add(quickForwardButton);

        quickBackButton.addActionListener(e -> { model.quickMove(false); updateDateDisplay(); });
        quickForwardButton.addActionListener(e -> { model.quickMove(true); updateDateDisplay(); });
        backButton.addActionListener(e -> { model.move(false); updateDateDisplay(); });
        forwardButton.addActionListener(e -> { model.move(true); updateDateDisplay(); });
        selectButton.addActionListener(e -> {
            if (model.widen())
                updateDateDisplay();
        });

        JPanel nav = new JPanel(new BorderLayout());
        nav.add(backPanel, BorderLayout.LINE_START);
        nav.add(titlePanel, BorderLayout.CENTER);
        nav.add(forwardPanel, BorderLayout.LINE_END);
        return nav;
    }

    private JPanel buildSelectionPanel() {
        table.setCellSelectionEnabled(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setShowGrid(false);
        table.setRequestFocusEnabled(false); // allow calendarButton to keep focus
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setResizingAllowed(false);

        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                int row = table.rowAtPoint(e.getPoint());
                int col = table.columnAtPoint(e.getPoint());
                if (row < 0 || col < 0)
                    return;
                if (model.select(row * model.columns() + col))
                    onSelect.run();
                else
                    updateDateDisplay();
            }
        });

        JPanel headerPane = new JPanel(new FlowLayout(FlowLayout.LEADING, 2, 0));
        headerPane.add(table.getTableHeader());

        JPanel tablePane = new JPanel(new FlowLayout(FlowLayout.LEADING, 2, 0));
        tablePane.add(table);

        contentPane.setLayout(new BoxLayout(contentPane, BoxLayout.PAGE_AXIS));
        contentPane.add(headerPane);
        contentPane.add(tablePane);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(contentPane);
        return panel;
    }

    private JPanel buildBottomPanel() {
        todayButton.addActionListener(e -> {
            model.showToday();
            updateDateDisplay();
        });
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 2));
        bottom.add(todayButton);
        return bottom;
    }

    void resizeSelectionPanel() {
        Dimension size = new Dimension(contentPane.getWidth(), contentPane.getHeight());
        table.setSize(size);
        table.setPreferredSize(size);
        resizeTableRowHeight();
    }

    private void resizeTableRowHeight() {
        int headerHeight = model.mode() == CalendarModel.DAYS ? table.getTableHeader().getHeight() : 0;
        int rowCount = table.getRowCount();
        int rowHeight;
        if (rowCount > 0 && (rowHeight = (table.getHeight() - headerHeight) / rowCount) > 0)
            table.setRowHeight(rowHeight);
    }

    private void updateDateDisplay() {
        int rows = model.rows();
        int cols = model.columns();
        String[] cells = model.cells();
        String[][] grid = new String[rows][cols];
        for (int r = 0; r < rows; r++)
            System.arraycopy(cells, r * cols, grid[r], 0, cols);

        table.setModel(new DefaultTableModel(grid, model.header()) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        });
        table.getTableHeader().setVisible(model.mode() == CalendarModel.DAYS);
        for (int i = 0; i < cols; i++)
            table.getColumnModel().getColumn(i).setCellRenderer(CENTER_RENDERER);
        resizeTableRowHeight();

        int selected = model.selectedIndex();
        table.changeSelection(selected / cols, selected % cols, false, false);

        boolean showQuick = model.mode() != CalendarModel.YEARS;
        quickBackButton.setVisible(showQuick);
        quickForwardButton.setVisible(showQuick);
        selectButton.setText(model.title());
        todayButton.setText("Today is " + TimeUtils.formatDate(System.currentTimeMillis()));
    }

    void setTime(long milli) {
        model.setTime(milli);
        updateDateDisplay();
    }

    long getTime() {
        return model.getTime();
    }

}
