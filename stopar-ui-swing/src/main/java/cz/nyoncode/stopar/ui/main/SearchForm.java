package cz.nyoncode.stopar.ui.main;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.search.TermList;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.ui.component.CappedScroll;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.component.Expander;
import cz.nyoncode.stopar.ui.component.FolderRow;
import cz.nyoncode.stopar.ui.component.SegmentedSwitch;
import cz.nyoncode.stopar.ui.component.TermRow;
import cz.nyoncode.stopar.ui.dialog.TermListDialog;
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
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import javax.swing.TransferHandler;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.HierarchyBoundsAdapter;
import java.awt.event.HierarchyEvent;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The two cards at the top of the window: where to look (folders) and what to look for (mode, query,
 * further terms, switches and the advanced filters). It turns what is on screen into
 * {@link SearchOptions} and back from {@link AppSettings}; it does not run anything itself.
 */
@NotThreadSafe
final class SearchForm {

    /** What the form asks the window to do. */
    interface Actions {
        void search();

        void regexHelp(Component anchor);

        void notice(String message);

        void forgetFolders();

        void clearHistory();
    }

    /** Rows on screen before the stack scrolls. */
    private static final int FOLDER_ROWS_SHOWN = 4;
    private static final int TERM_ROWS_SHOWN = 5;
    private static final int FOLDER_ROW = 38;
    private static final int TERM_ROW = 40;

    private final AppSettings settings;
    private final Actions actions;

    private final JPanel root = Card.clear(null);
    private final List<FolderRow> folderRows = new ArrayList<>();
    private final JPanel folderStack = Card.clear(null);
    private final CappedScroll folderScroll;
    private final JButton addFolder;
    private final JCheckBox forget = Ui.check("Nepamatovat si složky", false);
    private final JButton clearHistory;

    private final SegmentedSwitch modeSwitch;
    private final JTextField queryBox = Ui.field(30, null, true);
    private final JButton searchButton;
    private final List<TermRow> termRows = new ArrayList<>();
    private final JPanel termStack = Card.clear(null);
    private final CappedScroll termScroll;
    private final JButton addTerm;
    private final JButton loadTerms;
    private final JButton clearTerms;
    private final JLabel termCount = Ui.muted("");
    private final JPanel joinPanel = Card.clear(new FlowLayout(FlowLayout.LEFT, 10, 0));
    private final JRadioButton joinAll = new JRadioButton("všechny výrazy");
    private final JRadioButton joinAny = new JRadioButton("kterýkoli z nich");
    private final JLabel queryError = new Ui.ThemedLabel("", () -> Theme.palette().caution);

    private final JCheckBox caseBox = Ui.check("Rozlišovat velikost písmen", false);
    private final JCheckBox wholeWordBox = Ui.check("Celé slovo", false);
    private final JCheckBox regexBox = Ui.check("Regulární výraz", false);
    private final JCheckBox diacriticsBox = Ui.check("Ignorovat diakritiku", true);
    private final JCheckBox subfoldersBox = Ui.check("Včetně podsložek", true);
    private final JCheckBox zipBox = Ui.check("Prohledávat i ZIP", false);

    private final JTextField extensionsBox = Ui.field(12, "prázdné = všechny soubory", false);
    private final JTextField excludedFoldersBox = Ui.field(12, null, false);
    private final JTextField maxSizeBox = Ui.field(4, null, false);
    private final JTextField parallelismBox = Ui.field(3, null, false);
    private final JTextField excludedFilesBox = Ui.field(20, "například *.tmp; ~*.docx", false);
    private final JCheckBox hiddenBox = Ui.check("Prohledávat i skryté složky a soubory", false);
    private final Expander filters;

    /** A query put together in the builder; it wins over the typed text until the text is edited. */
    private @Nullable Query composed;
    private boolean settingQueryText;
    private boolean searching;

    SearchForm(AppSettings settings, Actions actions) {
        this.settings = settings;
        this.actions = actions;
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));

        // ---------------------------------------------------------------- where
        folderStack.setLayout(new BoxLayout(folderStack, BoxLayout.Y_AXIS));
        // Four folders on screen; more scroll, so the results keep their room.
        folderScroll = new CappedScroll(folderStack, () -> cap(FOLDER_ROWS_SHOWN, FOLDER_ROW, 0.13));
        addFolder = Ui.button("Přidat složku", FlatButtonUI.SUBTLE, e -> addFolderRow("").focusField());
        addFolder.setIcon(Icons.glyph(Icons.Glyph.ADD, 14));
        clearHistory = Ui.button("Vymazat historii", FlatButtonUI.SUBTLE, e -> actions.clearHistory());
        forget.addActionListener(e -> {
            settings.setRememberFolders(!forget.isSelected());
            if (forget.isSelected()) {
                actions.forgetFolders();
            } else {
                settings.save();
            }
        });

        JPanel whereFooter = Card.clear(new BorderLayout());
        whereFooter.add(addFolder, BorderLayout.WEST);
        JPanel whereRight = Card.clear(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        whereRight.add(forget);
        whereRight.add(clearHistory);
        whereFooter.add(whereRight, BorderLayout.EAST);

        Card where = new Card(new BorderLayout(0, 6));
        where.add(Ui.caption("KDE HLEDAT"), BorderLayout.NORTH);
        where.add(folderScroll, BorderLayout.CENTER);
        where.add(whereFooter, BorderLayout.SOUTH);

        // ---------------------------------------------------------------- what
        modeSwitch = new SegmentedSwitch(settings.getMode());
        modeSwitch.onChange(mode -> {
            applyModeAvailability(mode);
            validateLive();
        });

        queryBox.setFont(Fonts.ui(14f));
        queryBox.setPreferredSize(new Dimension(300, 36));
        queryBox.addActionListener(e -> actions.search());
        Ui.onChange(queryBox, () -> {
            if (!settingQueryText) {
                composed = null;
            }
            validateLive();
        });

        searchButton = Ui.button("Hledat", FlatButtonUI.PRIMARY, e -> actions.search());
        searchButton.setPreferredSize(new Dimension(116, 36));
        searchButton.setFont(Fonts.semibold(13.5f));

        termStack.setLayout(new BoxLayout(termStack, BoxLayout.Y_AXIS));
        termScroll = new CappedScroll(termStack, () -> cap(TERM_ROWS_SHOWN, TERM_ROW, 0.17));
        addTerm = Ui.button("Přidat výraz", FlatButtonUI.SUBTLE, e -> {
            forgetComposedQuery();
            TermRow row = addTermRow();
            termScroll.reveal(row);
            row.focusField();
        });
        addTerm.setIcon(Icons.glyph(Icons.Glyph.ADD, 14));
        loadTerms = Ui.button("Seznam výrazů…", FlatButtonUI.SUBTLE, e -> editTermList());
        loadTerms.setToolTipText("Zadat, vložit nebo načíst ze souboru TXT či CSV celý seznam hledaných výrazů "
                + "nebo názvů souborů, jeden na řádek");
        clearTerms = Ui.button("Odebrat všechny", FlatButtonUI.SUBTLE, e -> {
            clearTermRows();
            validateLive();
        });
        clearTerms.setVisible(false);
        installListPaste(queryBox);

        ButtonGroup join = new ButtonGroup();
        join.add(joinAll);
        join.add(joinAny);
        joinAll.setOpaque(false);
        joinAny.setOpaque(false);
        joinAll.addActionListener(e -> settings.setTermJoin(Join.ALL));
        joinAny.addActionListener(e -> settings.setTermJoin(Join.ANY));
        joinPanel.add(Ui.muted("Soubor musí obsahovat:"));
        joinPanel.add(joinAll);
        joinPanel.add(joinAny);
        joinPanel.setVisible(false);

        queryError.setVisible(false);
        queryError.setBorder(BorderFactory.createEmptyBorder(4, 2, 0, 0));

        JPanel queryGrid = Card.clear(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.gridy = 0;
        c.gridx = 0;
        c.anchor = GridBagConstraints.NORTHWEST;
        c.insets = new Insets(0, 0, 0, 10);
        queryGrid.add(modeSwitch, c);
        c.gridx = 1;
        c.weightx = 1;
        c.fill = GridBagConstraints.HORIZONTAL;
        JPanel fields = Card.clear(null);
        fields.setLayout(new BoxLayout(fields, BoxLayout.Y_AXIS));
        queryBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        queryBox.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        termScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        fields.add(queryBox);
        fields.add(termScroll);
        queryGrid.add(fields, c);
        c.gridx = 2;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        c.insets = new Insets(0, 0, 0, 0);
        queryGrid.add(searchButton, c);

        c.gridy = 1;
        c.gridx = 1;
        c.gridwidth = 2;
        c.fill = GridBagConstraints.HORIZONTAL;
        JPanel termFooter = Card.clear(new BorderLayout());
        JPanel termButtons = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        termButtons.add(addTerm);
        termButtons.add(loadTerms);
        termButtons.add(clearTerms);
        termButtons.add(Box.createHorizontalStrut(6));
        termButtons.add(termCount);
        termFooter.add(termButtons, BorderLayout.WEST);
        termFooter.add(joinPanel, BorderLayout.CENTER);
        queryGrid.add(termFooter, c);
        c.gridy = 2;
        queryGrid.add(queryError, c);

        JButton regexHelp = new JButton("?");
        regexHelp.putClientProperty(FlatButtonUI.VARIANT, FlatButtonUI.CHIP);
        regexHelp.updateUI();
        regexHelp.setToolTipText("Tahák regulárních výrazů");
        regexHelp.addActionListener(e -> actions.regexHelp(regexHelp));
        regexBox.addActionListener(e -> validateLive());

        JPanel options = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        options.add(caseBox);
        options.add(Box.createHorizontalStrut(18));
        options.add(wholeWordBox);
        options.add(Box.createHorizontalStrut(18));
        options.add(regexBox);
        options.add(Box.createHorizontalStrut(4));
        options.add(regexHelp);
        options.add(Box.createHorizontalStrut(18));
        options.add(diacriticsBox);
        options.add(Box.createHorizontalStrut(18));
        options.add(subfoldersBox);
        options.add(Box.createHorizontalStrut(18));
        options.add(zipBox);

        filters = new Expander("Rozšířené filtry", buildFilters(), settings.isFiltersExpanded());
        filters.onToggle(settings::setFiltersExpanded);

        JPanel whatBody = Card.clear(null);
        whatBody.setLayout(new BoxLayout(whatBody, BoxLayout.Y_AXIS));
        for (JComponent part : new JComponent[] {queryGrid, options, filters}) {
            part.setAlignmentX(Component.LEFT_ALIGNMENT);
        }
        whatBody.add(queryGrid);
        whatBody.add(Box.createVerticalStrut(10));
        whatBody.add(options);
        whatBody.add(Box.createVerticalStrut(10));
        whatBody.add(filters);

        Card what = new Card(new BorderLayout(0, 8));
        what.add(Ui.caption("CO HLEDAT"), BorderLayout.NORTH);
        what.add(whatBody, BorderLayout.CENTER);

        where.setAlignmentX(Component.LEFT_ALIGNMENT);
        what.setAlignmentX(Component.LEFT_ALIGNMENT);
        root.add(where);
        root.add(Box.createVerticalStrut(10));
        root.add(what);

        // The stacks take a share of the window, so they give room back when the window gets smaller.
        root.addHierarchyBoundsListener(new HierarchyBoundsAdapter() {
            @Override
            public void ancestorResized(HierarchyEvent e) {
                folderScroll.revalidate();
                termScroll.revalidate();
            }
        });

        restore();
    }

    /** At most {@code rows} rows, at most that share of the window, at least one row. */
    private int cap(int rows, int row, double share) {
        Component window = root.getTopLevelAncestor();
        int height = window == null ? 800 : window.getHeight();
        return Math.max(row, Math.min(rows * row, (int) (height * share)));
    }

    private JPanel buildFilters() {
        JPanel grid = Card.clear(new GridBagLayout());
        grid.setBorder(BorderFactory.createEmptyBorder(4, 12, 12, 12));
        extensionsBox.setToolTipText("například docx;xlsx;pdf");
        maxSizeBox.setToolTipText("Soubory větší než tolik MB se prohledají jen podle názvu; prázdné nebo 0 = bez omezení");
        parallelismBox.setToolTipText("Kolik souborů se čte najednou");
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(4, 0, 4, 8);
        c.anchor = GridBagConstraints.WEST;
        c.gridy = 0;
        addPair(grid, c, 0, "Přípony", extensionsBox, 1);
        addPair(grid, c, 2, "Vynechat složky", excludedFoldersBox, 1);
        addPair(grid, c, 4, "Max. MB", maxSizeBox, 0);
        addPair(grid, c, 6, "Souběžně", parallelismBox, 0);
        c.gridy = 1;
        c.gridx = 0;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        grid.add(Ui.muted("Vynechat soubory"), c);
        c.gridx = 1;
        c.gridwidth = 7;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        grid.add(excludedFilesBox, c);
        c.gridy = 2;
        c.gridx = 0;
        c.gridwidth = 8;
        c.fill = GridBagConstraints.NONE;
        grid.add(hiddenBox, c);
        return grid;
    }

    private static void addPair(JPanel grid, GridBagConstraints c, int x, String label, JTextField field, double weight) {
        c.gridx = x;
        c.gridwidth = 1;
        c.weightx = 0;
        c.fill = GridBagConstraints.NONE;
        grid.add(Ui.muted(label), c);
        c.gridx = x + 1;
        c.weightx = weight;
        c.fill = GridBagConstraints.HORIZONTAL;
        field.setPreferredSize(new Dimension(weight > 0 ? 160 : 70, 32));
        field.setMinimumSize(new Dimension(weight > 0 ? 80 : 60, 32));
        grid.add(field, c);
    }

    JComponent component() {
        return root;
    }

    // ---------------------------------------------------------------- settings

    private void restore() {
        caseBox.setSelected(settings.isCaseSensitive());
        wholeWordBox.setSelected(settings.isWholeWord());
        regexBox.setSelected(settings.isUseRegex());
        diacriticsBox.setSelected(settings.isIgnoreDiacritics());
        subfoldersBox.setSelected(settings.isIncludeSubfolders());
        zipBox.setSelected(settings.isSearchZip());
        hiddenBox.setSelected(settings.isIncludeHidden());
        extensionsBox.setText(settings.getExtensions());
        excludedFoldersBox.setText(settings.getExcludedFolders());
        excludedFilesBox.setText(settings.getExcludedFiles());
        maxSizeBox.setText(settings.getMaxFileSizeMb() <= 0 ? "" : String.valueOf(settings.getMaxFileSizeMb()));
        parallelismBox.setText(String.valueOf(settings.getMaxDegreeOfParallelism()));
        forget.setSelected(!settings.isRememberFolders());
        (settings.getTermJoin() == Join.ALL ? joinAll : joinAny).setSelected(true);

        List<String> folders = settings.getFolders();
        if (folders.isEmpty() && !settings.getRecentFolders().isEmpty()) {
            folders = settings.getRecentFolders().subList(0, 1);
        }
        if (folders.isEmpty()) {
            addFolderRow("");
        } else {
            for (String folder : folders) {
                addFolderRow(folder);
            }
        }
        applyModeAvailability(settings.getMode());
    }

    /** What is on screen as options for a run. */
    SearchOptions buildOptions() {
        SearchOptions o = new SearchOptions();
        List<String> roots = new ArrayList<>();
        for (FolderRow row : folderRows) {
            roots.add(row.path());
        }
        o.setRoots(roots);
        o.setQuery(composed != null ? "" : queryBox.getText());
        List<String> terms = new ArrayList<>();
        if (composed == null) {
            for (TermRow row : termRows) {
                terms.add(row.term());
            }
        }
        o.setTerms(terms);
        o.setTermJoin(joinAll.isSelected() ? Join.ALL : Join.ANY);
        o.setComposed(composed);
        o.setMode(modeSwitch.mode());
        o.setCaseSensitive(caseBox.isSelected());
        o.setWholeWord(wholeWordBox.isSelected());
        o.setUseRegex(regexBox.isSelected());
        o.setIgnoreDiacritics(diacriticsBox.isSelected());
        o.setIncludeSubfolders(subfoldersBox.isSelected());
        o.setIncludeHidden(hiddenBox.isSelected());
        o.setSearchZip(zipBox.isSelected());
        o.setExtensions(extensionsBox.getText());
        o.setExcludedFolders(excludedFoldersBox.getText());
        o.setExcludedFiles(excludedFilesBox.getText());
        o.setMaxFileSizeMb(parseSize(maxSizeBox.getText()));
        o.setMaxDegreeOfParallelism(parseNumber(parallelismBox.getText(), SearchOptions.Defaults.parallelism()));
        return o;
    }

    /** Blank or 0 means no limit; anything unreadable falls back to 200. */
    static int parseSize(String text) {
        String trimmed = Texts.trim(text);
        if (trimmed.isEmpty()) {
            return 0;
        }
        int value = parseNumber(trimmed, 200);
        return value < 0 ? 200 : value;
    }

    static int parseNumber(String text, int fallback) {
        try {
            int value = Integer.parseInt(Texts.trim(text));
            return value > 0 ? value : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- folders

    FolderRow addFolderRow(String folder) {
        FolderRow row = new FolderRow(folder, settings.getRecentFolders());
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.onRemove(() -> removeFolderRow(row));
        row.onPicked(() -> queryBox.requestFocusInWindow());
        row.onEnter(actions::search);
        folderRows.add(row);
        folderStack.add(row);
        updateFolderRows();
        folderScroll.reveal(row);
        return row;
    }

    private void removeFolderRow(FolderRow row) {
        if (folderRows.size() <= 1) {
            row.setPath("");
            return;
        }
        folderRows.remove(row);
        folderStack.remove(row);
        updateFolderRows();
    }

    private void updateFolderRows() {
        for (FolderRow row : folderRows) {
            row.setRemovable(folderRows.size() > 1);
        }
        folderStack.revalidate();
        folderStack.repaint();
        folderScroll.revalidate();
        root.revalidate();
    }

    void refreshHistory() {
        for (FolderRow row : folderRows) {
            row.showHistory(settings.getRecentFolders());
        }
    }

    /** Dropped folders fill empty rows first, then get rows of their own. */
    void setPaths(List<String> folders) {
        List<String> existing = new ArrayList<>();
        for (FolderRow row : folderRows) {
            existing.add(row.path().toLowerCase(java.util.Locale.ROOT));
        }
        for (String folder : folders) {
            if (existing.contains(folder.toLowerCase(java.util.Locale.ROOT))) {
                continue;
            }
            FolderRow empty = null;
            for (FolderRow row : folderRows) {
                if (row.path().isEmpty()) {
                    empty = row;
                    break;
                }
            }
            if (empty != null) {
                empty.setPath(folder);
            } else {
                addFolderRow(folder);
            }
            existing.add(folder.toLowerCase(java.util.Locale.ROOT));
        }
        queryBox.requestFocusInWindow();
    }

    void focusFirstFolder() {
        folderRows.get(0).focusField();
    }

    /** Folders that are typed but do not exist. */
    static List<String> missing(List<String> roots) {
        List<String> missing = new ArrayList<>();
        for (String root : roots) {
            if (!new File(root).isDirectory()) {
                missing.add(root);
            }
        }
        return missing;
    }

    // ---------------------------------------------------------------- terms

    private TermRow addTermRow() {
        TermRow[] holder = new TermRow[1];
        TermRow row = new TermRow(() -> removeTermRow(holder[0]), () -> {
            forgetComposedQueryQuietly();
            validateLive();
        }, actions::search);
        holder[0] = row;
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        termRows.add(row);
        termStack.add(row);
        updateTermRows();
        return row;
    }

    private void removeTermRow(TermRow row) {
        termRows.remove(row);
        termStack.remove(row);
        updateTermRows();
        validateLive();
    }

    private void clearTermRows() {
        termRows.clear();
        termStack.removeAll();
        updateTermRows();
    }

    private void updateTermRows() {
        joinPanel.setVisible(!termRows.isEmpty());
        clearTerms.setVisible(termRows.size() > 1);
        termCount.setText(termRows.size() < TERM_ROWS_SHOWN ? ""
                : Plural.count(termRows.size() + (queryBox.getText().isEmpty() ? 0 : 1L), "výraz", "výrazy", "výrazů"));
        termStack.revalidate();
        termStack.repaint();
        termScroll.revalidate();
        root.revalidate();
    }

    /**
     * The terms as one block of text to edit, paste into or fill from a file. What comes back replaces
     * every term on screen, so lines deleted there are gone here too.
     */
    private void editTermList() {
        List<String> current = composed != null ? new ArrayList<>() : buildOptions().termList();
        List<String> edited = TermListDialog.open(SwingUtilities.getWindowAncestor(root), current);
        if (edited == null) {
            return;
        }
        forgetComposedQuery();
        clearTermRows();
        queryBox.setText("");
        if (edited.isEmpty()) {
            validateLive();
            queryBox.requestFocusInWindow();
            return;
        }
        useTerms(edited, "ze seznamu");
    }

    /**
     * Fills the query and the further terms from a list. A list of names is almost always "any of
     * these": no file is called a hundred things at once, so the join switches to that.
     */
    void useTerms(List<String> terms, String from) {
        if (terms.isEmpty()) {
            return;
        }
        boolean wasComposed = composed != null;
        forgetComposedQuery();
        List<String> rest = terms;
        if (wasComposed || Texts.isBlank(queryBox.getText())) {
            queryBox.setText(terms.get(0));
            rest = terms.subList(1, terms.size());
        }
        for (String term : rest) {
            addTermRow().setTerm(term);
        }
        if (terms.size() > 1 && !joinAny.isSelected()) {
            joinAny.setSelected(true);
            settings.setTermJoin(Join.ANY);
        }
        updateTermRows();
        validateLive();
        actions.notice("Načteno " + Plural.count(terms.size(), "výraz", "výrazy", "výrazů") + " " + from
                + (termRows.isEmpty() ? "." : "; soubor musí obsahovat kterýkoli z nich."));
    }

    /**
     * Several lines pasted into the query box — a column copied out of Excel — become one term each,
     * instead of one long line with the breaks turned into spaces.
     */
    private void installListPaste(JTextField box) {
        TransferHandler original = box.getTransferHandler();
        box.setTransferHandler(new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean importData(TransferSupport support) {
                List<String> lines = pastedLines(support);
                if (lines.size() > 1) {
                    if (Texts.isBlank(box.getSelectedText()) || box.getSelectedText().equals(box.getText())) {
                        box.setText("");
                    }
                    useTerms(lines, "ze schránky");
                    return true;
                }
                return original != null && original.importData(support);
            }

            @Override
            public boolean canImport(TransferSupport support) {
                return original != null && original.canImport(support);
            }

            @Override
            public int getSourceActions(JComponent c) {
                return original == null ? NONE : original.getSourceActions(c);
            }

            @Override
            protected Transferable createTransferable(JComponent c) {
                return new StringSelection(box.getSelectedText() == null ? "" : box.getSelectedText());
            }

            @Override
            protected void exportDone(JComponent source, Transferable data, int action) {
                if (action == MOVE) {
                    box.replaceSelection("");
                }
            }
        });
    }

    private static List<String> pastedLines(TransferHandler.TransferSupport support) {
        try {
            if (!support.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                return new ArrayList<>();
            }
            Object data = support.getTransferable().getTransferData(DataFlavor.stringFlavor);
            String text = data == null ? "" : data.toString();
            if (text.indexOf('\n') < 0 && text.indexOf('\r') < 0) {
                return new ArrayList<>();
            }
            // Tab-separated, as Excel copies cells: the first column, the same as from a CSV.
            return TermList.parse(text.replace('\t', ';'), text.indexOf('\t') >= 0);
        } catch (UnsupportedFlavorException | IOException | RuntimeException e) {
            return new ArrayList<>();
        }
    }

    // ---------------------------------------------------------------- query

    void focusQuery() {
        queryBox.requestFocusInWindow();
        queryBox.selectAll();
    }

    void setQuery(String text) {
        queryBox.setText(text);
    }

    String queryText() {
        return regexBox.isSelected() ? "" : queryBox.getText();
    }

    boolean caseSensitive() {
        return caseBox.isSelected();
    }

    boolean ignoreDiacritics() {
        return diacriticsBox.isSelected();
    }

    SearchMode mode() {
        return modeSwitch.mode();
    }

    /** Takes a query from the builder: the box shows it in words and the extra terms go. */
    void useComposed(Query query) {
        clearTermRows();
        composed = query;
        settingQueryText = true;
        try {
            queryBox.setText(query.describe());
        } finally {
            settingQueryText = false;
        }
        regexBox.setSelected(false);
        clearError();
    }

    boolean hasComposed() {
        Query query = composed;
        return query != null && !query.isEmpty();
    }

    private void forgetComposedQuery() {
        if (composed != null) {
            composed = null;
            settingQueryText = true;
            try {
                queryBox.setText("");
            } finally {
                settingQueryText = false;
            }
        }
    }

    private void forgetComposedQueryQuietly() {
        composed = null;
    }

    /** Inserts regex text at the caret, replacing any selection, and ticks "Regulární výraz". */
    void insertPattern(String pattern) {
        forgetComposedQuery();
        queryBox.replaceSelection(pattern);
        regexBox.setSelected(true);
        queryBox.requestFocusInWindow();
        validateLive();
    }

    /** The first reason the typed terms cannot be searched for, or null. */
    @Nullable String firstTermProblem(SearchOptions options) {
        List<String> terms = options.termList();
        if (terms.isEmpty()) {
            return "Zadejte hledaný výraz.";
        }
        boolean names = options.getMode() == SearchMode.FILE_NAMES;
        for (String term : terms) {
            String problem = ExpressionMatcher.validate(options.forTerm(term), names);
            if (problem != null) {
                return problem;
            }
        }
        return null;
    }

    private void validateLive() {
        SearchOptions options = buildOptions();
        if (options.termList().isEmpty() || !regexBox.isSelected()) {
            clearError();
            return;
        }
        String problem = firstTermProblem(options);
        if (problem == null) {
            clearError();
        } else {
            showError(problem);
        }
    }

    void showError(String message) {
        queryError.setText(message);
        queryError.setVisible(true);
        root.revalidate();
    }

    void clearError() {
        if (queryError.isVisible()) {
            queryError.setVisible(false);
            root.revalidate();
        }
    }

    /** File-name mode never opens a file, so the options that only apply to content are greyed out. */
    private void applyModeAvailability(SearchMode mode) {
        boolean content = mode != SearchMode.FILE_NAMES;
        zipBox.setToolTipText(content
                ? "Hledat i v souborech uvnitř archivů ZIP"
                : "Hledat i v názvech souborů uvnitř archivů ZIP");
        maxSizeBox.setEnabled(content);
        queryBox.putClientProperty(FlatTextFieldUI.PLACEHOLDER, mode == SearchMode.FILE_NAMES
                ? "název souboru, může být i s hvězdičkou: faktura*2026*.pdf"
                : "hledaný výraz, hvězdička zastoupí cokoli: faktura*2026");
        queryBox.repaint();
    }

    // ---------------------------------------------------------------- running

    void setSearching(boolean value) {
        searching = value;
        searchButton.setText(value ? "Zastavit" : "Hledat");
        searchButton.putClientProperty(FlatButtonUI.VARIANT, value ? FlatButtonUI.CAUTION : FlatButtonUI.PRIMARY);
        searchButton.repaint();
        for (FolderRow row : folderRows) {
            row.setEnabled(!value);
        }
        addFolder.setEnabled(!value);
        addTerm.setEnabled(!value);
        loadTerms.setEnabled(!value);
        clearTerms.setEnabled(!value);
        modeSwitch.setEnabled(!value);
        filters.setEnabled(!value);
    }

    boolean isSearching() {
        return searching;
    }

    /** Whether the focus sits in the part of the form where Enter means "search". */
    boolean ownsFocus(@Nullable Component focus) {
        for (Component c = focus; c != null; c = c.getParent()) {
            if (c == folderStack || c == termStack || c == queryBox) {
                return true;
            }
        }
        return false;
    }

    /** The form into the settings, for saving on close. */
    void capture() {
        settings.captureFrom(buildOptions());
        settings.setFiltersExpanded(filters.isExpanded());
    }
}
