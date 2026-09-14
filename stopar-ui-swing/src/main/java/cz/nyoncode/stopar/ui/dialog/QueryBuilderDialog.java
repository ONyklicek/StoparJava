package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.query.RelationOption;
import cz.nyoncode.stopar.core.query.Sentence;
import cz.nyoncode.stopar.core.query.Shape;
import cz.nyoncode.stopar.core.query.Shapes;
import cz.nyoncode.stopar.core.query.Subject;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.component.Expander;
import cz.nyoncode.stopar.ui.theme.FieldBorder;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.FlatTextFieldUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * The query builder.
 *
 * <p>The front of it is a search box and three or four things somebody might want of it, because that
 * is what nearly every search is. The dropdowns are still there — numbers in a range, dates, named
 * forms, a hand-written expression — but behind "Složitější podmínky", where they cost nothing to
 * whoever never opens them.
 */
public final class QueryBuilderDialog {

    /** How tall the window needs to be once the drawer is open. */
    private static final int GROWN = 830;

    final JDialog dialog;
    private final AppSettings settings;
    private final boolean caseSensitive;
    private final boolean ignoreDiacritics;
    private List<Shape> shapes;

    private final JTextField mainBox;
    private final JCheckBox wholeWordBox = Ui.check("jen celá slova", false);
    private final JCheckBox startBox = Ui.check("musí být na začátku", false);
    private final JCheckBox endBox = Ui.check("musí být na konci", false);
    private final JCheckBox excludeBox = Ui.check("nesmí obsahovat", false);
    private final JTextField excludeText = Ui.field(12, "například storno", false);

    private final Expander more;
    private final Column rowList = new Column();
    private final List<ConditionRow> rows = new ArrayList<>();
    private final JButton addRow;
    private final JPanel joinRow;
    private final JRadioButton joinAll = new JRadioButton("všechno", true);
    private final JRadioButton joinAny = new JRadioButton("stačí jedno");

    private final RichText description;
    private final RichText patternError;
    private boolean queryEmpty = true;

    private final JTextArea sampleBox = new JTextArea(QueryBuilding.SAMPLE);
    private final PreviewPane preview = new PreviewPane();
    private final JLabel matchCount = Ui.caption(" ");

    private final JTextArea patternBox;
    private final RichText patternNote;
    private final JButton apply;

    private int shrinkBackTo = -1;
    private boolean refreshing;
    private @Nullable Query result;

    /**
     * Opens the builder over the owner and waits. The seed goes to the "HLEDÁM" box; the switches are the
     * main window's, used for the preview. Returns the query, or null when closed without "Použít".
     */
    public static @Nullable Query open(Window owner, AppSettings settings, String seed, boolean caseSensitive,
                                       boolean ignoreDiacritics) {
        QueryBuilderDialog builder = new QueryBuilderDialog(owner, settings, seed, caseSensitive, ignoreDiacritics);
        builder.dialog.setVisible(true);
        return builder.result;
    }

    QueryBuilderDialog(@Nullable Window owner, AppSettings settings, String seed, boolean caseSensitive,
                       boolean ignoreDiacritics) {
        this.settings = settings;
        this.caseSensitive = caseSensitive;
        this.ignoreDiacritics = ignoreDiacritics;
        this.shapes = new ArrayList<>(settings.knownShapes());

        dialog = new JDialog(owner, "Co hledat", Dialog.ModalityType.DOCUMENT_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setIconImages(Icons.applicationImages());

        // ------------------------------------------------ the one box that matters
        mainBox = Ui.field(20, "například faktura", false);
        mainBox.setFont(Fonts.ui(16f));
        mainBox.setPreferredSize(new Dimension(200, 42));
        mainBox.getAccessibleContext().setAccessibleName("Hledám");
        if (Texts.hasText(seed)) {
            mainBox.setText(seed);
        }

        Column top = new Column();
        top.add(Ui.caption("HLEDÁM"), 10);
        JPanel captionGap = Card.clear(new BorderLayout());
        captionGap.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        captionGap.add(mainBox, BorderLayout.CENTER);
        top.add(captionGap);

        // ------------------------------------------------ the few things people actually want
        JPanel boxes = new JPanel();
        boxes.setOpaque(false);
        boxes.setLayout(new BoxLayout(boxes, BoxLayout.Y_AXIS));
        for (JCheckBox box : new JCheckBox[] {wholeWordBox, startBox, endBox}) {
            box.setAlignmentX(Component.LEFT_ALIGNMENT);
            box.setBorder(BorderFactory.createEmptyBorder(1, 0, 3, 0));
            boxes.add(box);
        }
        excludeText.setEnabled(false);
        excludeText.getAccessibleContext().setAccessibleName("Nesmí obsahovat");
        JPanel options = Card.clear(new GridBagLayout());
        options.setBorder(BorderFactory.createEmptyBorder(14, 2, 0, 0));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.gridy = 0;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(0, 0, 0, 32);
        options.add(boxes, c);
        c.gridx = 1;
        c.insets = new Insets(0, 0, 0, 10);
        options.add(excludeBox, c);
        c.gridx = 2;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.insets = new Insets(0, 0, 0, 0);
        options.add(excludeText, c);
        excludeBox.setBorder(BorderFactory.createEmptyBorder(7, 0, 7, 0));
        top.add(options);

        // ------------------------------------------------ the drawer
        Column drawer = new Column();
        RichText drawerNote = RichText.plain("Tady se dá hledat i číslo v rozmezí, datum, e-mailová adresa nebo cokoli, "
                + "co si sami pojmenujete.", Fonts.ui(12f), () -> Theme.palette().muted);
        drawerNote.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
        drawer.add(drawerNote);
        drawer.add(rowList);

        addRow = Ui.button("Přidat podmínku", null, e -> addRow());
        JButton editShapes = Ui.button("Upravit tvary…", null, e -> editShapes());
        editShapes.setToolTipText("Pojmenované tvary — e-mail, IČO, cokoli si přidáte");
        JPanel drawerButtons = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        drawerButtons.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));
        drawerButtons.add(addRow);
        drawerButtons.add(Box.createHorizontalStrut(6));
        drawerButtons.add(editShapes);
        drawer.add(drawerButtons);

        ButtonGroup join = new ButtonGroup();
        join.add(joinAll);
        join.add(joinAny);
        joinAll.setOpaque(false);
        joinAny.setOpaque(false);
        joinRow = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        joinRow.setBorder(BorderFactory.createEmptyBorder(12, 0, 0, 0));
        JLabel mustHold = Ui.muted("Musí platit:");
        joinRow.add(mustHold);
        joinRow.add(Box.createHorizontalStrut(10));
        joinRow.add(joinAll);
        joinRow.add(Box.createHorizontalStrut(14));
        joinRow.add(joinAny);
        joinRow.setVisible(false);
        drawer.add(joinRow);

        Card drawerCard = new Card(new BorderLayout(), 12, 10);
        drawerCard.add(drawer, BorderLayout.CENTER);
        JPanel drawerPad = Card.clear(new BorderLayout());
        drawerPad.setBorder(BorderFactory.createEmptyBorder(0, 10, 10, 10));
        drawerPad.add(drawerCard, BorderLayout.CENTER);
        more = new Expander("Složitější podmínky", drawerPad, false);
        more.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(14, 0, 0, 0), more.getBorder()));
        top.add(more);

        // ------------------------------------------------ the sentence, unframed
        description = RichText.plain(QueryBuilding.NOTHING_YET, Fonts.ui(15f),
                () -> queryEmpty ? Theme.palette().faint : Theme.palette().text).leading(6);
        description.setBorder(BorderFactory.createEmptyBorder(18, 0, 0, 0));
        top.add(description);
        patternError = RichText.plain("", Fonts.ui(12f), () -> Theme.palette().caution);
        patternError.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        top.add(patternError);

        // ------------------------------------------------ the only framed thing
        sampleBox.setFont(Fonts.mono(12f));
        sampleBox.setMargin(new Insets(4, 4, 4, 4));
        sampleBox.getAccessibleContext().setAccessibleName("Zkušební text");
        JScrollPane sampleScroll = new JScrollPane(sampleBox);
        sampleScroll.setBorder(BorderFactory.createCompoundBorder(new FieldBorder(), BorderFactory.createEmptyBorder(-4, -8, -4, -8)));
        sampleScroll.setPreferredSize(new Dimension(100, 100));
        sampleScroll.setMinimumSize(new Dimension(40, 40));

        JScrollPane previewScroll = new JScrollPane(preview);
        previewScroll.setBorder(BorderFactory.createEmptyBorder());
        previewScroll.setOpaque(false);
        previewScroll.getViewport().setOpaque(false);
        previewScroll.setPreferredSize(new Dimension(100, 100));
        previewScroll.setMinimumSize(new Dimension(40, 40));

        JPanel sampleColumn = Card.clear(new BorderLayout(0, 6));
        sampleColumn.add(Ui.caption("ZKUŠEBNÍ TEXT"), BorderLayout.NORTH);
        sampleColumn.add(sampleScroll, BorderLayout.CENTER);
        JPanel previewColumn = Card.clear(new BorderLayout(0, 6));
        previewColumn.add(matchCount, BorderLayout.NORTH);
        previewColumn.add(previewScroll, BorderLayout.CENTER);
        JPanel test = Card.clear(new GridLayout(1, 2, 12, 0));
        test.add(sampleColumn);
        test.add(previewColumn);

        RichText optionsNote = RichText.plain(QueryBuilding.optionsNote(caseSensitive, ignoreDiacritics), Fonts.ui(11.5f),
                () -> Theme.palette().faint);
        optionsNote.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));

        Card testCard = new Card(new BorderLayout(), 12, 12);
        testCard.add(test, BorderLayout.CENTER);
        testCard.add(optionsNote, BorderLayout.SOUTH);
        JPanel testPad = Card.clear(new BorderLayout());
        testPad.setBorder(BorderFactory.createEmptyBorder(16, 0, 0, 0));
        testPad.add(testCard, BorderLayout.CENTER);

        // ------------------------------------------------ buttons
        patternBox = new ThemedArea();
        patternBox.setEditable(false);
        patternBox.setLineWrap(true);
        patternBox.setFont(Fonts.mono(11.5f));
        patternBox.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        patternBox.getAccessibleContext().setAccessibleName("Zápis výrazu");
        patternNote = RichText.plain(QueryBuilding.SINGLE_PATTERN_NOTE, Fonts.ui(11.5f), () -> Theme.palette().faint);
        patternNote.setBorder(BorderFactory.createEmptyBorder(5, 0, 0, 0));
        Column patternContent = Column.padded(0, 12, 10, 12);
        patternContent.add(patternBox);
        patternContent.add(patternNote);
        Expander patternExpander = new Expander("Zápis výrazu", patternContent, false);
        patternExpander.setFont(Fonts.ui(12f));

        JButton close = Ui.button("Zavřít", null, e -> dialog.dispose());
        apply = Ui.button("Použít", FlatButtonUI.PRIMARY, e -> apply());
        apply.setBorder(BorderFactory.createEmptyBorder(6, 16, 6, 16));
        JPanel buttons = Card.clear(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(close);
        buttons.add(Box.createHorizontalStrut(8));
        buttons.add(apply);

        JPanel bottom = Card.clear(new GridBagLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(14, 0, 16, 0));
        GridBagConstraints b = new GridBagConstraints();
        b.gridx = 0;
        b.gridy = 0;
        b.weightx = 1;
        b.anchor = GridBagConstraints.NORTHWEST;
        bottom.add(new FixedWidth(patternExpander, 380), b);
        b.gridx = 1;
        b.weightx = 0;
        b.anchor = GridBagConstraints.NORTHEAST;
        b.insets = new Insets(4, 12, 0, 0);
        bottom.add(buttons, b);

        // ------------------------------------------------ the window
        Fit content = new Fit(top, testPad, bottom);
        content.setBorder(BorderFactory.createEmptyBorder(4, 22, 0, 22));
        JScrollPane scroller = new JScrollPane(content, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.getVerticalScrollBar().setUnitIncrement(24);
        scroller.setOpaque(false);
        scroller.getViewport().setOpaque(false);
        Surface root = new Surface(new BorderLayout(), p -> p.window);
        root.add(scroller, BorderLayout.CENTER);
        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(apply);

        // ------------------------------------------------ behaviour
        Ui.onChange(mainBox, this::refresh);
        Ui.onChange(excludeText, this::refresh);
        Ui.onChange(sampleBox, this::refresh);
        for (JCheckBox box : new JCheckBox[] {wholeWordBox, startBox, endBox, excludeBox}) {
            box.addActionListener(e -> refresh());
        }
        joinAll.addActionListener(e -> refresh());
        joinAny.addActionListener(e -> refresh());
        more.onToggle(this::drawerToggled);
        Ui.key(dialog.getRootPane(), "ESCAPE", "close", dialog::dispose);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                mainBox.requestFocusInWindow();
                mainBox.setCaretPosition(mainBox.getDocument().getLength());
            }
        });

        dialog.setSize(720, 660);
        dialog.setMinimumSize(new Dimension(640, 560));
        dialog.setLocationRelativeTo(owner);
        refresh();
    }

    // ---------------------------------------------------------------- the drawer

    private void addRow() {
        ConditionRow row = new ConditionRow(this);
        rows.add(row);
        rowList.add(row.panel);
        more.setExpanded(true);
        refresh();
        rowList.revalidate();
        row.subject.requestFocusInWindow();
    }

    private void removeRow(ConditionRow row) {
        rows.remove(row);
        rowList.remove(row.panel);
        rowList.revalidate();
        rowList.repaint();
        refresh();
        addRow.requestFocusInWindow();
    }

    private void editShapes() {
        if (!ShapeEditorDialog.open(dialog, settings)) {
            return;
        }
        shapes = new ArrayList<>(settings.knownShapes());
        for (ConditionRow row : rows) {
            row.shapesChanged();
        }
        refresh();
    }

    /**
     * Opening the drawer would otherwise push the trial text off the bottom, so the window grows with it —
     * and shrinks back only if it was this that grew it.
     */
    private void drawerToggled(boolean expanded) {
        if (expanded) {
            if (dialog.getHeight() >= GROWN) {
                return;
            }
            int room = workAreaHeight() - 40;
            int height = Math.min(GROWN, room);
            if (height > dialog.getHeight()) {
                shrinkBackTo = dialog.getHeight();
                dialog.setSize(dialog.getWidth(), height);
                keepOnScreen();
            }
        } else if (shrinkBackTo > 0) {
            dialog.setSize(dialog.getWidth(), shrinkBackTo);
            shrinkBackTo = -1;
        }
    }

    private int workAreaHeight() {
        GraphicsConfiguration config = dialog.getGraphicsConfiguration();
        if (config == null) {
            return GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds().height;
        }
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
        return config.getBounds().height - insets.top - insets.bottom;
    }

    private void keepOnScreen() {
        GraphicsConfiguration config = dialog.getGraphicsConfiguration();
        if (config == null) {
            return;
        }
        Rectangle screen = config.getBounds();
        Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
        int bottom = screen.y + screen.height - insets.bottom;
        if (dialog.getY() + dialog.getHeight() > bottom) {
            dialog.setLocation(dialog.getX(), Math.max(screen.y + insets.top, bottom - dialog.getHeight()));
        }
    }

    // ---------------------------------------------------------------- the query

    private Query build() {
        List<Sentence> sentences = new ArrayList<>();
        for (ConditionRow row : rows) {
            sentences.add(row.sentence);
        }
        return QueryBuilding.build(mainBox.getText(),
                QueryBuilding.mainRelation(wholeWordBox.isSelected(), startBox.isSelected(), endBox.isSelected()),
                excludeBox.isSelected(), excludeText.getText(), sentences, joinAny.isSelected() ? Join.ANY : Join.ALL);
    }

    /** Every control ends up here; rebuilding the query is cheap. */
    void refresh() {
        if (refreshing) {
            return;
        }
        refreshing = true;
        try {
            boolean start = startBox.isSelected();
            boolean end = endBox.isSelected();
            if (!QueryBuilding.wholeWordAvailable(start, end) && wholeWordBox.isSelected()) {
                wholeWordBox.setSelected(false);
            }
            wholeWordBox.setEnabled(QueryBuilding.wholeWordAvailable(start, end));
            excludeText.setEnabled(excludeBox.isSelected());

            // The joining word belongs above a line only when there is something above it.
            boolean above = !Texts.trim(mainBox.getText()).isEmpty();
            String word = QueryBuilding.joinWord(joinAny.isSelected() ? Join.ANY : Join.ALL);
            for (int i = 0; i < rows.size(); i++) {
                rows.get(i).showJoin(above || i > 0, word);
            }

            Query query = build();
            boolean joinVisible = QueryBuilding.positives(query) >= 2;
            if (joinRow.isVisible() != joinVisible) {
                joinRow.setVisible(joinVisible);
                joinRow.getParent().revalidate();
            }

            queryEmpty = query.isEmpty();
            description.setText(QueryBuilding.description(query));
            description.repaint();

            patternBox.setText(QueryBuilding.patternText(query));
            patternNote.setText(QueryBuilding.patternNote(query));

            String problem = QueryBuilding.firstProblem(query);
            patternError.setText(problem == null ? "" : problem);
            apply.setEnabled(problem == null && !query.isEmpty());

            if (problem != null || query.isEmpty()) {
                matchCount.setText(" ");
                preview.show(new ArrayList<>());
                return;
            }
            QueryBuilding.Preview shown = QueryBuilding.preview(query, sampleBox.getText(), caseSensitive, ignoreDiacritics);
            matchCount.setText(QueryBuilding.matchCaption(shown.found));
            preview.show(shown.lines);
        } finally {
            refreshing = false;
        }
    }

    private void apply() {
        Query query = build();
        if (!QueryBuilding.usable(query)) {
            return;
        }
        result = query;
        dialog.dispose();
    }

    // ---------------------------------------------------------------- one condition

    /** One line in the drawer: subject, relation, the value it needs, and a ✕. */
    private static final class ConditionRow {
        final Sentence sentence = new Sentence();
        final Column panel = new Column();
        final JComboBox<Subject> subject = new JComboBox<>(Subject.values());
        final JComboBox<RelationOption> relation = new JComboBox<>();
        final JComboBox<Shape> shape = new JComboBox<>();
        final JTextField value = Ui.field(8, null, false);
        final JLabel and = Ui.muted("a");
        final JTextField upper = Ui.field(6, null, false);
        final JLabel joinLabel;
        final RichText note;
        private final QueryBuilderDialog owner;
        private boolean syncing;

        ConditionRow(QueryBuilderDialog owner) {
            this.owner = owner;
            panel.setBorder(BorderFactory.createEmptyBorder(0, 0, 8, 0));

            joinLabel = new Ui.ThemedLabel("A ZÁROVEŇ", () -> Theme.palette().faint);
            joinLabel.setFont(Fonts.semibold(10f));
            joinLabel.setBorder(BorderFactory.createEmptyBorder(0, 2, 4, 0));
            panel.add(joinLabel);

            subject.setSelectedItem(sentence.getSubject());
            subject.getAccessibleContext().setAccessibleName("Co");
            relation.getAccessibleContext().setAccessibleName("Jak");
            shape.getAccessibleContext().setAccessibleName("Tvar");
            value.getAccessibleContext().setAccessibleName("Hodnota");
            upper.getAccessibleContext().setAccessibleName("Horní mez");
            size(subject, 164);
            size(relation, 158);
            size(upper, 100);
            shape.setMaximumRowCount(14);

            JPanel holder = Card.clear(new GridBagLayout());
            GridBagConstraints c = new GridBagConstraints();
            c.gridy = 0;
            c.fill = GridBagConstraints.HORIZONTAL;
            c.weightx = 1;
            c.gridx = 0;
            holder.add(shape, c);
            c.gridx = 1;
            holder.add(value, c);
            c.gridx = 2;
            c.weightx = 0;
            c.fill = GridBagConstraints.NONE;
            c.insets = new Insets(0, 6, 0, 0);
            holder.add(and, c);
            c.gridx = 3;
            holder.add(upper, c);

            JButton remove = Ui.iconButton(Icons.Glyph.REMOVE, "Odebrat", FlatButtonUI.SUBTLE, e -> owner.removeRow(this));

            JPanel line = Card.clear(new GridBagLayout());
            GridBagConstraints l = new GridBagConstraints();
            l.gridy = 0;
            l.gridx = 0;
            l.insets = new Insets(0, 0, 0, 6);
            line.add(subject, l);
            l.gridx = 1;
            line.add(relation, l);
            l.gridx = 2;
            l.weightx = 1;
            l.fill = GridBagConstraints.HORIZONTAL;
            line.add(holder, l);
            l.gridx = 3;
            l.weightx = 0;
            l.fill = GridBagConstraints.NONE;
            l.insets = new Insets(0, 0, 0, 0);
            line.add(remove, l);
            panel.add(line);

            note = RichText.plain("", Fonts.ui(11.5f), () -> Theme.palette().faint);
            note.setBorder(BorderFactory.createEmptyBorder(4, 2, 0, 0));
            panel.add(note);

            shapesChanged();
            syncRelations();
            syncVisibility();

            subject.addActionListener(e -> {
                Subject chosen = subject.getItemAt(Math.max(0, subject.getSelectedIndex()));
                if (syncing || chosen == null || chosen == sentence.getSubject()) {
                    return;
                }
                sentence.setSubject(chosen);
                // The relations differ per subject; "začíná na" under a date is not a question.
                if (!Sentence.fits(chosen, sentence.getRelation())) {
                    sentence.setRelation(Sentence.defaultFor(chosen));
                }
                syncRelations();
                syncVisibility();
                owner.refresh();
            });
            relation.addActionListener(e -> {
                int index = relation.getSelectedIndex();
                if (syncing || index < 0) {
                    return;
                }
                RelationOption chosen = relation.getItemAt(index);
                if (chosen.relation() == sentence.getRelation()) {
                    return;
                }
                sentence.setRelation(chosen.relation());
                syncVisibility();
                owner.refresh();
            });
            shape.addActionListener(e -> {
                if (syncing) {
                    return;
                }
                int index = shape.getSelectedIndex();
                sentence.setShape(index < 0 ? null : shape.getItemAt(index));
                syncVisibility();
                owner.refresh();
            });
            Ui.onChange(value, () -> {
                sentence.setValue(value.getText());
                owner.refresh();
            });
            Ui.onChange(upper, () -> {
                sentence.setUpper(upper.getText());
                owner.refresh();
            });
        }

        private static void size(JComponent component, int width) {
            Dimension preferred = component.getPreferredSize();
            component.setPreferredSize(new Dimension(width, Math.max(32, preferred.height)));
            component.setMinimumSize(new Dimension(Math.min(width, 80), Math.max(32, preferred.height)));
        }

        void showJoin(boolean visible, String word) {
            joinLabel.setText(word);
            if (joinLabel.isVisible() != visible) {
                joinLabel.setVisible(visible);
                panel.revalidate();
            }
        }

        private void syncRelations() {
            syncing = true;
            try {
                DefaultComboBoxModel<RelationOption> model = new DefaultComboBoxModel<>();
                int selected = 0;
                List<RelationOption> options = Sentence.relationsFor(sentence.getSubject());
                for (int i = 0; i < options.size(); i++) {
                    model.addElement(options.get(i));
                    if (options.get(i).relation() == sentence.getRelation()) {
                        selected = i;
                    }
                }
                relation.setModel(model);
                relation.setSelectedIndex(selected);
            } finally {
                syncing = false;
            }
        }

        /** The list of shapes changed under the row: the one chosen stays chosen if it still exists by name. */
        void shapesChanged() {
            syncing = true;
            try {
                Shape chosen = sentence.getShape();
                Shape kept = chosen == null ? null : Shapes.named(owner.shapes, chosen.name());
                DefaultComboBoxModel<Shape> model = new DefaultComboBoxModel<>();
                for (Shape each : owner.shapes) {
                    model.addElement(each);
                }
                shape.setModel(model);
                shape.setSelectedIndex(kept == null ? -1 : owner.shapes.indexOf(kept));
                sentence.setShape(kept);
            } finally {
                syncing = false;
            }
            syncVisibility();
        }

        private void syncVisibility() {
            Subject current = sentence.getSubject();
            boolean needsShape = current == Subject.SHAPE;
            boolean needsValue = current != Subject.SHAPE && sentence.needsValue();
            boolean needsUpper = needsValue && sentence.needsUpper();
            shape.setVisible(needsShape);
            value.setVisible(needsValue);
            and.setVisible(needsUpper);
            upper.setVisible(needsUpper);
            value.putClientProperty(FlatTextFieldUI.PLACEHOLDER, QueryBuilding.hint(current, sentence.getRelation()));
            value.repaint();
            String text = QueryBuilding.note(current, sentence.getShape());
            note.setText(text);
            note.setVisible(!text.isEmpty());
            panel.revalidate();
            panel.repaint();
        }
    }

    // ---------------------------------------------------------------- layout helpers

    /** A read-only text area on the plate a chip uses, in whichever theme is in force. */
    private static final class ThemedArea extends JTextArea {
        private static final long serialVersionUID = 1L;

        @Override
        public Color getBackground() {
            return RichText.chipColour(Theme.palette());
        }

        @Override
        public boolean isOpaque() {
            return true;
        }
    }

    /** A component held at a width, or less when there is not that much room. */
    private static final class FixedWidth extends JPanel {
        private static final long serialVersionUID = 1L;

        private final int width;

        FixedWidth(JComponent inside, int width) {
            super(new BorderLayout());
            this.width = width;
            setOpaque(false);
            add(inside, BorderLayout.CENTER);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(width, super.getPreferredSize().height);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(Math.min(width, 160), super.getPreferredSize().height);
        }
    }

    /**
     * The window's content: the top as tall as it needs, the buttons under it, and the test area taking
     * what is left but never less than 150 pixels. When even that does not fit the whole thing scrolls.
     */
    private static final class Fit extends JPanel implements Scrollable {
        private static final long serialVersionUID = 1L;
        private static final int TEST_MINIMUM = 210;

        private final Column top;
        private final JComponent test;
        private final JComponent bottom;

        Fit(Column top, JComponent test, JComponent bottom) {
            super(new BorderLayout());
            this.top = top;
            this.test = test;
            this.bottom = bottom;
            setOpaque(false);
            add(top, BorderLayout.NORTH);
            add(test, BorderLayout.CENTER);
            add(bottom, BorderLayout.SOUTH);
        }

        private int needed(int width) {
            Insets insets = getInsets();
            int inner = Math.max(0, width - insets.left - insets.right);
            return insets.top + insets.bottom + top.heightFor(inner) + bottom.getPreferredSize().height
                    + Math.max(TEST_MINIMUM, test.getMinimumSize().height);
        }

        @Override
        public Dimension getPreferredSize() {
            Container parent = getParent();
            int width = parent instanceof JViewport && parent.getWidth() > 0 ? parent.getWidth() : 720;
            return new Dimension(width, needed(width));
        }

        @Override
        public void doLayout() {
            // BorderLayout asks the top for its preferred height; tell it the width first.
            Insets insets = getInsets();
            int inner = Math.max(0, getWidth() - insets.left - insets.right);
            top.setPreferredSize(new Dimension(inner, top.heightFor(inner)));
            super.doLayout();
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 24;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return orientation == SwingConstants.VERTICAL ? visibleRect.height : visibleRect.width;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            Container parent = getParent();
            return parent instanceof JViewport && parent.getHeight() >= needed(parent.getWidth());
        }
    }
}
