package cz.nyoncode.stopar.ui.main;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.ui.component.ResultRenderers;
import cz.nyoncode.stopar.ui.component.ResultRenderers.Kind;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;

import javax.swing.BorderFactory;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The results: a table of files, streamed in while the search runs, sortable by any column and
 * filtered by the box above it. Name, path, type and the count are always there; the others can be
 * switched off, and the widths people drag columns to are remembered.
 */
@NotThreadSafe
final class ResultsTable {

    /** One column: the key the settings use, its header, its renderer kind, its default width. */
    private static final class Column {
        final String key;
        final String header;
        final Kind kind;
        final int width;
        final boolean optional;
        final boolean right;

        Column(String key, String header, Kind kind, int width, boolean optional, boolean right) {
            this.key = key;
            this.header = header;
            this.kind = kind;
            this.width = width;
            this.optional = optional;
            this.right = right;
        }
    }

    private static final List<Column> COLUMNS = Collections.unmodifiableList(java.util.Arrays.asList(
            new Column("type", "Typ", Kind.TYPE, 56, false, false),
            new Column("file", "Soubor", Kind.NAME, 220, false, false),
            new Column("folder", "Cesta", Kind.PATH, 250, false, false),
            new Column("hits", "Výskytů", Kind.COUNT, 74, false, true),
            new Column("first", "První výskyt", Kind.FIRST, 340, true, false),
            new Column("modified", "Změněno", Kind.MODIFIED, 122, true, false),
            new Column("created", "Vytvořeno", Kind.CREATED, 122, true, false),
            new Column("size", "Velikost", Kind.SIZE, 92, true, true)));

    private final AppSettings settings;
    private final Model model = new Model();
    private final JTable table;
    private final TableRowSorter<Model> sorter;
    private final Map<String, TableColumn> columns = new LinkedHashMap<>();
    private String filter = "";

    ResultsTable(AppSettings settings) {
        this.settings = settings;
        table = new JTable(model) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Palette p = Theme.palette();
                g.setColor(p.surface);
                g.fillRect(0, 0, getWidth(), getHeight());
                super.paintComponent(g);
            }

            @Override
            public boolean getScrollableTracksViewportHeight() {
                return getParent() != null && getPreferredSize().height < getParent().getHeight();
            }
        };
        table.setRowHeight(34);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        table.getTableHeader().setReorderingAllowed(true);
        table.getTableHeader().setPreferredSize(new Dimension(10, 34));
        table.getTableHeader().setDefaultRenderer(new HeaderRenderer());

        sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);

        TableColumnModel columnModel = table.getColumnModel();
        for (int i = 0; i < COLUMNS.size(); i++) {
            Column column = COLUMNS.get(i);
            TableColumn tableColumn = columnModel.getColumn(i);
            tableColumn.setIdentifier(column.key);
            tableColumn.setHeaderValue(column.header);
            tableColumn.setCellRenderer(ResultRenderers.of(column.kind));
            tableColumn.setPreferredWidth(column.width);
            tableColumn.setMinWidth(40);
            columns.put(column.key, tableColumn);
            sorter.setComparator(i, comparator(column.kind));
        }

        MouseAdapter hover = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                setHover(table.rowAtPoint(e.getPoint()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                setHover(-1);
            }
        };
        table.addMouseMotionListener(hover);
        table.addMouseListener(hover);

        restoreColumns();
    }

    private void setHover(int row) {
        Object current = table.getClientProperty("stopar.hoverRow");
        if (current instanceof Integer && (Integer) current == row) {
            return;
        }
        table.putClientProperty("stopar.hoverRow", row);
        table.repaint();
    }

    private static Comparator<FileResult> comparator(Kind kind) {
        switch (kind) {
            case TYPE:
                return Comparator.comparing(FileResult::type, String.CASE_INSENSITIVE_ORDER);
            case NAME:
                return Comparator.comparing(FileResult::fileName, String.CASE_INSENSITIVE_ORDER);
            case PATH:
                return Comparator.comparing(FileResult::folder, String.CASE_INSENSITIVE_ORDER);
            case COUNT:
                return Comparator.comparingInt(FileResult::hitCount);
            case FIRST:
                return Comparator.comparing(FileResult::preview, String.CASE_INSENSITIVE_ORDER);
            case MODIFIED:
                return Comparator.comparingLong(FileResult::modified);
            case CREATED:
                return Comparator.comparingLong(FileResult::created);
            default:
                return Comparator.comparingLong(FileResult::sizeBytes);
        }
    }

    JTable table() {
        return table;
    }

    // ---------------------------------------------------------------- rows

    void clear() {
        model.rows.clear();
        model.fireTableDataChanged();
    }

    /** Appends a batch; one event for the batch keeps the table quick while thousands stream in. */
    void addAll(List<FileResult> batch) {
        if (batch.isEmpty()) {
            return;
        }
        int first = model.rows.size();
        model.rows.addAll(batch);
        model.fireTableRowsInserted(first, model.rows.size() - 1);
    }

    int size() {
        return model.rows.size();
    }

    /** The rows as they are on screen: filtered and sorted. */
    List<FileResult> visibleRows() {
        List<FileResult> rows = new ArrayList<>(table.getRowCount());
        for (int i = 0; i < table.getRowCount(); i++) {
            rows.add(model.rows.get(table.convertRowIndexToModel(i)));
        }
        return rows;
    }

    @Nullable FileResult selected() {
        int row = table.getSelectedRow();
        return row < 0 ? null : model.rows.get(table.convertRowIndexToModel(row));
    }

    void select(FileResult result) {
        select(result, true);
    }

    /** Selects the row; with {@code reveal} also scrolls it into view. */
    void select(FileResult result, boolean reveal) {
        int index = model.rows.indexOf(result);
        if (index < 0) {
            return;
        }
        int view = table.convertRowIndexToView(index);
        if (view < 0) {
            return;
        }
        table.getSelectionModel().setSelectionInterval(view, view);
        if (reveal) {
            table.scrollRectToVisible(table.getCellRect(view, 0, true));
        }
    }

    @Nullable FileResult rowAt(int viewRow) {
        return viewRow < 0 || viewRow >= table.getRowCount() ? null : model.rows.get(table.convertRowIndexToModel(viewRow));
    }

    // ---------------------------------------------------------------- filter

    boolean isFiltered() {
        return !Texts.isBlank(filter);
    }

    void setFilter(String text) {
        filter = text;
        if (Texts.isBlank(text)) {
            sorter.setRowFilter(null);
            return;
        }
        String needle = Texts.trim(text);
        sorter.setRowFilter(new RowFilter<Model, Integer>() {
            @Override
            public boolean include(Entry<? extends Model, ? extends Integer> entry) {
                return matches(model.rows.get(entry.getIdentifier()), needle);
            }
        });
    }

    /** Name, folder and every passage — text in the seventh match of a long document counts too. */
    static boolean matches(FileResult result, String needle) {
        if (Texts.containsIgnoreCase(result.fileName(), needle) || Texts.containsIgnoreCase(result.folder(), needle)) {
            return true;
        }
        for (Occurrence occurrence : result.occurrences()) {
            if (Texts.containsIgnoreCase(occurrence.location(), needle) || Texts.containsIgnoreCase(occurrence.text(), needle)) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- columns

    /** The column menu: optional columns, fit to content, defaults. */
    void showColumnMenu(JComponent anchor) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem note = new JMenuItem("Název, cesta, typ a výskyty jsou vždy");
        note.setEnabled(false);
        menu.add(note);
        menu.addSeparator();
        for (Column column : COLUMNS) {
            if (!column.optional) {
                continue;
            }
            JCheckBoxMenuItem item = new JCheckBoxMenuItem(column.header, !settings.getHiddenColumns().contains(column.key));
            item.addActionListener(e -> {
                if (item.isSelected()) {
                    settings.getHiddenColumns().remove(column.key);
                } else if (!settings.getHiddenColumns().contains(column.key)) {
                    settings.getHiddenColumns().add(column.key);
                }
                applyVisibility();
            });
            menu.add(item);
        }
        menu.addSeparator();
        JMenuItem fit = new JMenuItem("Přizpůsobit šířky obsahu");
        fit.addActionListener(e -> fitColumns());
        menu.add(fit);
        JMenuItem reset = new JMenuItem("Vrátit výchozí");
        reset.addActionListener(e -> resetColumns());
        menu.add(reset);
        menu.show(anchor, 0, anchor.getHeight());
    }

    private void restoreColumns() {
        for (Column column : COLUMNS) {
            Double width = settings.getColumnWidths().get(column.key);
            if (width != null && width > 20) {
                columns.get(column.key).setPreferredWidth((int) Math.round(width));
            }
        }
        applyVisibility();
    }

    /** JTable has no hidden columns; a hidden one is taken out of the column model and put back in order. */
    private void applyVisibility() {
        TableColumnModel columnModel = table.getColumnModel();
        for (TableColumn column : new ArrayList<>(columns.values())) {
            columnModel.removeColumn(column);
        }
        for (Column column : COLUMNS) {
            if (!column.optional || !settings.getHiddenColumns().contains(column.key)) {
                columnModel.addColumn(columns.get(column.key));
            }
        }
    }

    private void fitColumns() {
        for (int view = 0; view < table.getColumnCount(); view++) {
            TableColumn column = table.getColumnModel().getColumn(view);
            int width = 60;
            Component header = table.getTableHeader().getDefaultRenderer()
                    .getTableCellRendererComponent(table, column.getHeaderValue(), false, false, -1, view);
            width = Math.max(width, header.getPreferredSize().width + 16);
            Kind kind = kindOf(String.valueOf(column.getIdentifier()));
            for (int row = 0; row < Math.min(table.getRowCount(), 500); row++) {
                width = Math.max(width, contentWidth(kind, rowAt(row)));
            }
            column.setPreferredWidth(Math.min(420, width));
        }
    }

    private int contentWidth(Kind kind, @Nullable FileResult r) {
        if (r == null) {
            return 0;
        }
        switch (kind) {
            case NAME:
                return table.getFontMetrics(Fonts.semibold(13f)).stringWidth(r.fileName()) + 28;
            case PATH:
                return table.getFontMetrics(Fonts.mono(11.5f)).stringWidth(r.folder()) + 28;
            case FIRST:
                return table.getFontMetrics(Fonts.ui()).stringWidth(r.preview()) + 28;
            case TYPE:
                return 56;
            default:
                return 110;
        }
    }

    private static Kind kindOf(String key) {
        for (Column column : COLUMNS) {
            if (column.key.equals(key)) {
                return column.kind;
            }
        }
        return Kind.NAME;
    }

    private void resetColumns() {
        settings.getHiddenColumns().clear();
        settings.getHiddenColumns().add("created");
        settings.getColumnWidths().clear();
        for (Column column : COLUMNS) {
            columns.get(column.key).setPreferredWidth(column.width);
        }
        applyVisibility();
    }

    /** Widths of the visible columns into the settings. */
    void storeWidths() {
        for (int view = 0; view < table.getColumnCount(); view++) {
            TableColumn column = table.getColumnModel().getColumn(view);
            if (column.getWidth() > 20) {
                settings.getColumnWidths().put(String.valueOf(column.getIdentifier()), (double) column.getWidth());
            }
        }
    }

    // ---------------------------------------------------------------- model and header

    private static final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;

        final transient List<FileResult> rows = new ArrayList<>();

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return COLUMNS.size();
        }

        @Override
        public String getColumnName(int column) {
            return COLUMNS.get(column).header;
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return FileResult.class;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            return rows.get(rowIndex);
        }
    }

    private static final class HeaderRenderer extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus,
                                                       int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, false, false, row, column);
            Palette p = Theme.palette();
            label.setFont(Fonts.semibold(11.5f));
            label.setForeground(p.muted);
            label.setBackground(p.surface);
            label.setOpaque(true);
            label.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, p.border),
                    BorderFactory.createEmptyBorder(0, 12, 0, 12)));
            String key = column < 0 ? "" : String.valueOf(table.getColumnModel().getColumn(column).getIdentifier());
            boolean right = "hits".equals(key) || "size".equals(key);
            label.setHorizontalAlignment(right ? SwingConstants.RIGHT : SwingConstants.LEFT);
            return label;
        }
    }
}
