package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.query.Shapes;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultCellEditor;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * The list of named forms the query builder offers. It exists because a fixed list of subjects is only
 * ever the list somebody thought of; whoever uses this may keep books, take photographs or write code,
 * and none of those wants the same forms.
 */
public final class ShapeEditorDialog {

    static final String INTRO = "Pojmenované tvary, které se nabízejí při skládání dotazu. Přidejte si vlastní — Stopař "
            + "o tomhle seznamu nic nepředpokládá. Příklad slouží ke kontrole: musí tvaru odpovídat.";

    private static final String[] COLUMNS = {"Název", "Tvar", "Příklad", "Celé slovo"};

    final JDialog dialog;
    private final AppSettings settings;
    private final List<ShapeChecks.Draft> drafts;
    private final Model model = new Model();
    private final JTable table;
    private final RichText problem;
    private final JButton save;
    private final JButton remove;
    private boolean saved;

    /** Opens the editor over the owner and waits. True when the list was saved. */
    public static boolean open(Window owner, AppSettings settings) {
        ShapeEditorDialog editor = new ShapeEditorDialog(owner, settings);
        editor.dialog.setVisible(true);
        return editor.saved;
    }

    ShapeEditorDialog(@Nullable Window owner, AppSettings settings) {
        this.settings = settings;
        this.drafts = new ArrayList<>(ShapeChecks.drafts(settings.knownShapes()));

        dialog = new JDialog(owner, "Tvary", Dialog.ModalityType.DOCUMENT_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setIconImages(Icons.applicationImages());

        RichText intro = RichText.plain(INTRO, Fonts.ui(13f), () -> Theme.palette().muted);
        intro.setBorder(BorderFactory.createEmptyBorder(14, 18, 12, 18));

        table = new JTable(model);
        table.setRowHeight(34);
        table.setShowVerticalLines(false);
        table.setShowHorizontalLines(true);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setSurrendersFocusOnKeystroke(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.getAccessibleContext().setAccessibleName("Tvary");
        table.setOpaque(false);
        JTableHeader header = table.getTableHeader();
        header.setReorderingAllowed(false);
        header.setDefaultRenderer(new HeaderRenderer());
        header.setPreferredSize(new Dimension(10, 32));

        int[] widths = {196, 280, 168, 96};
        for (int i = 0; i < COLUMNS.length; i++) {
            TableColumn column = table.getColumnModel().getColumn(i);
            column.setPreferredWidth(widths[i]);
            if (i < 3) {
                column.setCellRenderer(new TextRenderer(i == 1));
                column.setCellEditor(editor(i == 1));
            }
        }
        table.getColumnModel().getColumn(3).setMaxWidth(110);
        table.getColumnModel().getColumn(3).setMinWidth(90);

        JScrollPane scroller = new JScrollPane(table);
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.getViewport().setOpaque(false);
        scroller.setOpaque(false);
        scroller.setColumnHeaderView(header);
        scroller.getColumnHeader().setOpaque(false);

        Card frame = new Card(new BorderLayout(), 2, 10);
        frame.add(scroller, BorderLayout.CENTER);
        JPanel framePad = Card.clear(new BorderLayout());
        framePad.setBorder(BorderFactory.createEmptyBorder(0, 18, 0, 18));
        framePad.add(frame, BorderLayout.CENTER);

        JButton add = Ui.button("Přidat tvar", null, e -> add());
        remove = Ui.button("Odebrat", null, e -> removeSelected());
        JButton reset = Ui.button("Vrátit dodávané", null, e -> reset());
        reset.setToolTipText("Zahodí váš seznam a vrátí ten, který se dodává se Stopařem.");
        JPanel tools = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        tools.add(add);
        tools.add(Box.createHorizontalStrut(7));
        tools.add(remove);
        tools.add(Box.createHorizontalStrut(7));
        tools.add(reset);

        problem = RichText.plain("", Fonts.ui(12f), () -> Theme.palette().caution);
        problem.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
        problem.getAccessibleContext().setAccessibleDescription("Problém se seznamem tvarů");
        JPanel toolRow = Card.clear(new BorderLayout());
        toolRow.setBorder(BorderFactory.createEmptyBorder(10, 18, 0, 18));
        toolRow.add(tools, BorderLayout.WEST);
        JPanel problemBox = Card.clear(new java.awt.GridBagLayout());
        java.awt.GridBagConstraints at = new java.awt.GridBagConstraints();
        at.weightx = 1;
        at.fill = java.awt.GridBagConstraints.HORIZONTAL;
        problemBox.add(problem, at);
        toolRow.add(problemBox, BorderLayout.CENTER);

        JButton cancel = Ui.button("Zrušit", null, e -> dialog.dispose());
        save = Ui.button("Uložit", FlatButtonUI.PRIMARY, e -> save());
        JPanel buttons = Card.clear(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        buttons.add(Box.createHorizontalStrut(8));
        buttons.add(save);
        buttons.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));

        JPanel south = Card.clear(new BorderLayout());
        south.add(toolRow, BorderLayout.NORTH);
        south.add(buttons, BorderLayout.SOUTH);

        Surface root = new Surface(new BorderLayout(), p -> p.window);
        root.add(intro, BorderLayout.NORTH);
        root.add(framePad, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        dialog.setContentPane(root);

        table.getSelectionModel().addListSelectionListener(e -> updateRemove());
        Ui.key(dialog.getRootPane(), "ESCAPE", "cancel", () -> {
            if (table.isEditing()) {
                table.getCellEditor().cancelCellEditing();
            } else {
                dialog.dispose();
            }
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                table.requestFocusInWindow();
                if (!drafts.isEmpty() && table.getSelectedRow() < 0) {
                    table.changeSelection(0, 0, false, false);
                }
            }
        });

        dialog.setSize(760, 560);
        dialog.setMinimumSize(new Dimension(640, 420));
        dialog.setLocationRelativeTo(owner);
        check();
        updateRemove();
    }

    // ---------------------------------------------------------------- actions

    private void add() {
        stopEditing();
        drafts.add(ShapeChecks.Draft.fresh());
        int row = drafts.size() - 1;
        model.fireTableRowsInserted(row, row);
        table.changeSelection(row, 0, false, false);
        table.scrollRectToVisible(table.getCellRect(row, 0, true));
        check();
        if (table.editCellAt(row, 0)) {
            Component editor = table.getEditorComponent();
            if (editor instanceof JTextField) {
                ((JTextField) editor).selectAll();
                editor.requestFocusInWindow();
            }
        }
    }

    private void removeSelected() {
        int row = table.getSelectedRow();
        if (table.isEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
        if (row < 0 || row >= drafts.size()) {
            return;
        }
        drafts.remove(row);
        model.fireTableRowsDeleted(row, row);
        if (!drafts.isEmpty()) {
            int next = Math.min(row, drafts.size() - 1);
            table.changeSelection(next, 0, false, false);
        }
        check();
        table.requestFocusInWindow();
    }

    private void reset() {
        stopEditing();
        Object[] options = {"Ano", "Ne"};
        int answer = JOptionPane.showOptionDialog(dialog,
                "Zahodit vlastní seznam a vrátit ten, který se dodává se Stopařem?", "Tvary",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE, null, options, options[1]);
        if (answer != 0) {
            return;
        }
        drafts.clear();
        drafts.addAll(ShapeChecks.drafts(Shapes.BUILT_IN));
        model.fireTableDataChanged();
        check();
    }

    private void save() {
        stopEditing();
        if (!check()) {
            return;
        }
        // Their list from now on, deletions and all: a list that grows back is not one anybody can edit.
        settings.setShapes(ShapeChecks.shapes(drafts));
        settings.save();
        saved = true;
        dialog.dispose();
    }

    private void stopEditing() {
        if (table.isEditing() && !table.getCellEditor().stopCellEditing()) {
            table.getCellEditor().cancelCellEditing();
        }
    }

    /** Shows the first problem and says whether there is none. */
    private boolean check() {
        String first = ShapeChecks.firstProblem(drafts);
        problem.setText(first == null ? "" : first);
        save.setEnabled(first == null);
        return first == null;
    }

    private void updateRemove() {
        remove.setEnabled(table.getSelectedRow() >= 0);
    }

    // ---------------------------------------------------------------- the table

    private final class Model extends AbstractTableModel {
        private static final long serialVersionUID = 1L;

        @Override
        public int getRowCount() {
            return drafts.size();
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
        public Class<?> getColumnClass(int column) {
            return column == 3 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int row, int column) {
            return true;
        }

        @Override
        public Object getValueAt(int row, int column) {
            ShapeChecks.Draft draft = drafts.get(row);
            switch (column) {
                case 0:
                    return draft.name;
                case 1:
                    return draft.pattern;
                case 2:
                    return draft.example;
                default:
                    return draft.bounded;
            }
        }

        @Override
        public void setValueAt(@Nullable Object value, int row, int column) {
            if (row < 0 || row >= drafts.size()) {
                return;
            }
            ShapeChecks.Draft draft = drafts.get(row);
            switch (column) {
                case 0:
                    draft.name = value == null ? "" : value.toString();
                    break;
                case 1:
                    draft.pattern = value == null ? "" : value.toString();
                    break;
                case 2:
                    draft.example = value == null ? "" : value.toString();
                    break;
                default:
                    draft.bounded = Boolean.TRUE.equals(value);
                    break;
            }
            fireTableCellUpdated(row, column);
            SwingUtilities.invokeLater(ShapeEditorDialog.this::check);
        }
    }

    private static DefaultCellEditor editor(boolean mono) {
        JTextField field = new JTextField();
        field.setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        if (mono) {
            field.setFont(Fonts.mono(12.5f));
        }
        DefaultCellEditor editor = new DefaultCellEditor(field);
        editor.setClickCountToStart(2);
        return editor;
    }

    /** A cell of text with room at the sides; the pattern column in the monospaced face. */
    private static final class TextRenderer extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;

        private final boolean mono;

        TextRenderer(boolean mono) {
            this.mono = mono;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, @Nullable Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, false, row, column);
            Palette p = Theme.palette();
            setFont(mono ? Fonts.mono(12.5f) : Fonts.ui(13f));
            String text = value == null ? "" : value.toString();
            setToolTipText(text.isEmpty() ? null : text);
            setForeground(p.text);
            setBackground(isSelected ? p.selection : p.surface);
            setOpaque(true);
            setBorder(hasFocus
                    ? BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 2, 0, 0, p.selectionEdge),
                    BorderFactory.createEmptyBorder(0, 6, 0, 8))
                    : BorderFactory.createEmptyBorder(0, 8, 0, 8));
            return this;
        }
    }

    /** A column caption, muted, with a hairline under it. */
    private static final class HeaderRenderer extends JLabel implements TableCellRenderer {
        private static final long serialVersionUID = 1L;

        HeaderRenderer() {
            setFont(Fonts.semibold(12f));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(0, 8, 0, 8));
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, @Nullable Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            setText(value == null ? "" : value.toString());
            setHorizontalAlignment(column == 3 ? CENTER : LEADING);
            return this;
        }

        @Override
        public Color getForeground() {
            return Theme.palette().muted;
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Theme.palette().border);
            g.fillRect(0, getHeight() - 1, getWidth(), 1);
            super.paintComponent(g);
        }
    }
}
