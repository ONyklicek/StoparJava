package cz.nyoncode.stopar.log.ui;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.log.LogFollower;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.preview.Sources;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.search.TextMatcher;
import cz.nyoncode.stopar.core.text.LogLevel;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.text.TokenKind;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.core.util.Texts;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.dialog.Surface;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.SyntaxColors;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Desktops;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JScrollBar;
import javax.swing.JTextField;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.regex.PatternSyntaxException;

/**
 * The log reader: one log file, coloured by level, following what is written to it.
 *
 * <p>Every half second a background thread asks the {@link LogFollower} for what is new; the file is
 * opened only for the moment it takes to read that and is never held, so the program writing the log,
 * a rotation renaming it and an administrator deleting it are never in the way of each other.
 *
 * <p>Scrolled to the bottom, the view follows the end of the file like {@code tail -f}; scrolled up
 * to read, it stays where it is and the new lines wait below.
 */
public final class LogWindow extends JFrame {

    private static final long serialVersionUID = 1L;

    /** How often the file is looked at. */
    static final int POLL_MILLIS = 500;

    private static final List<LogWindow> OPEN = new ArrayList<>();

    private final transient LogFollower follower;
    private final transient LogModel model = new LogModel();
    private final LogView view;
    private final JScrollPane scroll;
    private final transient ScheduledExecutorService poller;
    private final boolean exitWithLast;

    private final Map<LogLevel, JCheckBox> levelBoxes = new EnumMap<>(LogLevel.class);
    private final JTextField searchBox = Ui.field(22, "Hledat v logu – Enter skočí na další", true);
    private final JCheckBox onlyMatching = Ui.check("Jen odpovídající řádky", false);
    private final JLabel hitCounter = Ui.muted("");
    private final JCheckBox follow = Ui.check("Sledovat konec", true);
    private final JCheckBox pause = Ui.check("Pozastavit", false);
    private final JCheckBox foldAll = Ui.check("Sbalit víceřádkové záznamy", false);
    private final JLabel summary = Ui.muted("");
    private final JLabel note = new Ui.ThemedLabel("", () -> Theme.palette().caution);
    /** A plain label: its colour says whether the file is being followed. */
    private final JLabel live = new JLabel("");

    private long size;
    private long skipped;
    private boolean scrolling;
    private boolean polling;
    private long lastChange;
    private final Timer searchDelay;

    private LogWindow(Path path, boolean exitWithLast) {
        super(path.getFileName() == null ? path.toString() : path.getFileName() + " – Stopař, čtečka logů");
        this.exitWithLast = exitWithLast;
        this.follower = new LogFollower(path);
        setIconImages(Icons.applicationImages());
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        view = new LogView(model);
        view.setOnFold(head -> {
            updateHits();
            updateSummary();
        });
        scroll = new JScrollPane(view, ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
        scroll.getVerticalScrollBar().setUnitIncrement(view.rowHeight());
        scroll.getVerticalScrollBar().addAdjustmentListener(e -> userScrolled());

        searchDelay = new Timer(250, e -> applySearch(true));
        searchDelay.setRepeats(false);

        Surface root = new Surface(new BorderLayout(0, 8), p -> p.window);
        root.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        root.add(header(path), BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        root.add(statusBar(), BorderLayout.SOUTH);
        setContentPane(root);

        installKeys();
        installPopup();
        Theme.onChange(() -> {
            scroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
            updateLevelBoxes();
            repaint();
        });

        poller = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "stopar-log-" + path.getFileName());
            thread.setDaemon(true);
            return thread;
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                poller.shutdownNow();
                synchronized (OPEN) {
                    OPEN.remove(LogWindow.this);
                }
                if (LogWindow.this.exitWithLast && openCount() == 0) {
                    System.exit(0);
                }
            }
        });

        setSize(1100, 720);
        setMinimumSize(new Dimension(640, 360));
    }

    // ---------------------------------------------------------------- opening

    /**
     * Opens a reader on a file.
     *
     * @param search what to mark and jump to first, as the search typed it; null for nothing
     * @param line   the line to show first, 0 for the end of the file
     */
    public static LogWindow open(@Nullable Window owner, Path path, @Nullable String search, int line) {
        LogWindow window = new LogWindow(path, false);
        window.show(owner, search, line);
        return window;
    }

    /** Opens readers on their own, without the search window: closing the last one ends the program. */
    public static void openStandalone(List<Path> paths) {
        for (Path path : paths) {
            new LogWindow(path, true).show(null, null, 0);
        }
    }

    /** Asks for a file and opens a reader on it. */
    public static void choose(@Nullable Window owner) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Otevřít log");
        if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION && chooser.getSelectedFile() != null) {
            open(owner, chooser.getSelectedFile().toPath(), null, 0);
        }
    }

    /** Whether a found file is worth offering the reader for: a text file read as lines. */
    public static boolean suits(FileResult file) {
        String extension = file.type().isEmpty() ? "" : "." + file.type();
        return Sources.supports(extension) || Syntax.forFileName(file.fileName()) == Syntax.LOG;
    }

    private static int openCount() {
        synchronized (OPEN) {
            return OPEN.size();
        }
    }

    private void show(@Nullable Window owner, @Nullable String search, int line) {
        synchronized (OPEN) {
            OPEN.add(this);
        }
        setLocationRelativeTo(owner);
        if (owner != null) {
            setLocation(owner.getX() + 40 + 24 * (openCount() - 1) % 200, owner.getY() + 40 + 24 * (openCount() - 1) % 200);
        }
        if (search != null && !search.isEmpty()) {
            searchBox.setText(search);
            applySearch(false);
        }
        setVisible(true);
        // The log takes the keys from the start (arrows, folding); with a search, the search box does.
        if (search == null || search.isEmpty()) {
            view.requestFocusInWindow();
        }
        int wanted = line;
        boolean[] jumped = {false};
        // The first look happens straight away; the jump waits for its lines.
        schedule(0, () -> {
            if (!jumped[0]) {
                jumped[0] = true;
                if (wanted > 0 || (search != null && !search.isEmpty())) {
                    jumpTo(wanted);
                }
            }
        });
    }

    // ---------------------------------------------------------------- layout

    private JComponent header(Path path) {
        JLabel name = Ui.heading(Ui.plain(path.getFileName() == null ? path.toString() : path.getFileName().toString()), 15f);
        JLabel where = new Ui.ThemedLabel(Ui.plain(path.toAbsolutePath().toString()), () -> Theme.palette().faint);
        where.setFont(Fonts.mono(11f));
        JPanel title = Card.clear(null);
        title.setLayout(new javax.swing.BoxLayout(title, javax.swing.BoxLayout.Y_AXIS));
        title.add(name);
        title.add(where);

        JButton openFile = Ui.button("Otevřít v editoru", null, e -> openExternally(path.toFile()));
        JButton openFolder = Ui.button("Otevřít umístění", null, e -> reveal(path.toFile()));
        JButton other = Ui.button("Jiný log…", null, e -> choose(this));
        JPanel actions = Card.clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.add(other);
        actions.add(openFolder);
        actions.add(openFile);

        JPanel top = Card.clear(new BorderLayout(10, 0));
        top.add(title, BorderLayout.CENTER);
        top.add(actions, BorderLayout.EAST);

        JPanel levels = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        for (LogLevel level : LogLevel.values()) {
            JCheckBox box = Ui.check(level.label(), true);
            box.setToolTipText("Zobrazit řádky úrovně " + level.label().toLowerCase(Locale.ROOT)
                    + " (i s pokračováním, např. výpisem výjimky). Dvojklik zobrazí jen tuto úroveň.");
            box.addActionListener(e -> applyLevels());
            box.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) {
                        for (Map.Entry<LogLevel, JCheckBox> other : levelBoxes.entrySet()) {
                            other.getValue().setSelected(other.getKey() == level);
                        }
                        applyLevels();
                    }
                }
            });
            levelBoxes.put(level, box);
            levels.add(box);
            levels.add(Box.createHorizontalStrut(14));
        }
        JButton all = Ui.button("Vše", FlatButtonUI.SUBTLE, e -> {
            for (JCheckBox box : levelBoxes.values()) {
                box.setSelected(true);
            }
            applyLevels();
        });
        all.setToolTipText("Zobrazit všechny úrovně");
        levels.add(all);
        updateLevelBoxes();

        foldAll.setToolTipText("Ukázat z každého záznamu jen první řádek, např. bez výpisu výjimky;"
                + " jednotlivé záznamy se rozbalí šipkou vedle čísla řádku (nebo šipkami ← →)");
        foldAll.addActionListener(e -> applyFolding());
        JPanel folding = Card.clear(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        folding.add(foldAll);

        searchBox.setPreferredSize(new Dimension(260, 32));
        searchBox.addActionListener(e -> step((e.getModifiers() & java.awt.event.ActionEvent.SHIFT_MASK) != 0 ? -1 : 1));
        Ui.onChange(searchBox, searchDelay::restart);
        onlyMatching.addActionListener(e -> applySearch(true));
        JButton previous = Ui.button("‹", null, e -> step(-1));
        previous.setToolTipText("Předchozí výskyt (Shift+F3)");
        JButton next = Ui.button("›", null, e -> step(1));
        next.setToolTipText("Další výskyt (F3)");
        JPanel search = Card.clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        search.add(searchBox);
        search.add(previous);
        search.add(next);
        search.add(hitCounter);
        search.add(Box.createHorizontalStrut(6));
        search.add(onlyMatching);

        follow.setToolTipText("Posouvat na konec, jak do logu přibývají řádky");
        follow.addActionListener(e -> {
            if (follow.isSelected()) {
                scrollToEnd();
            }
        });
        pause.setToolTipText("Na chvíli přestat soubor sledovat; změny se načtou po vypnutí");
        pause.addActionListener(e -> updateLive());
        JButton clear = Ui.button("Vyčistit", null, e -> clearShown());
        clear.setToolTipText("Skrýt dosavadní řádky a ukazovat jen nové");
        JPanel right = Card.clear(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.add(follow);
        right.add(pause);
        right.add(clear);

        Card card = new Card(new BorderLayout(0, 10));
        card.add(top, BorderLayout.NORTH);
        card.add(new SplitRow(levels, folding), BorderLayout.CENTER);
        card.add(new SplitRow(search, right), BorderLayout.SOUTH);
        return card;
    }

    /**
     * A row with a group on the left and one on the right; when the window is too narrow for both side by
     * side, the right one goes to a line of its own below instead of being painted over the left one.
     */
    private static final class SplitRow extends JPanel {

        private static final long serialVersionUID = 1L;
        private static final int GAP = 16;

        private final JComponent right;

        SplitRow(JComponent left, JComponent right) {
            super(new BorderLayout(GAP, 8));
            this.right = right;
            setOpaque(false);
            add(left, BorderLayout.WEST);
            add(right, BorderLayout.EAST);
        }

        @Override
        public void doLayout() {
            BorderLayout layout = (BorderLayout) getLayout();
            Component left = layout.getLayoutComponent(BorderLayout.WEST);
            boolean fits = left == null
                    || left.getPreferredSize().width + GAP + right.getPreferredSize().width <= getWidth();
            String wanted = fits ? BorderLayout.EAST : BorderLayout.SOUTH;
            if (layout.getLayoutComponent(wanted) != right) {
                remove(right);
                add(right, wanted);
                // The row is now taller or shorter: the card around it has to be laid out again.
                SwingUtilities.invokeLater(this::revalidate);
            }
            super.doLayout();
        }
    }

    private JComponent statusBar() {
        JPanel bar = Card.clear(new BorderLayout(12, 0));
        bar.setBorder(BorderFactory.createEmptyBorder(4, 2, 0, 2));
        bar.add(summary, BorderLayout.WEST);
        bar.add(note, BorderLayout.CENTER);
        bar.add(live, BorderLayout.EAST);
        return bar;
    }

    private void installKeys() {
        Ui.key(getRootPane(), "ctrl F", "find", this::focusSearch);
        Ui.key(getRootPane(), "meta F", "find-mac", this::focusSearch);
        Ui.key(getRootPane(), "F3", "next", () -> step(1));
        Ui.key(getRootPane(), "shift F3", "previous", () -> step(-1));
        Ui.key(getRootPane(), "ctrl C", "copy", this::copySelection);
        Ui.key(getRootPane(), "meta C", "copy-mac", this::copySelection);
        Ui.key(getRootPane(), "ctrl A", "all", view::selectAll);
        Ui.key(getRootPane(), "meta A", "all-mac", view::selectAll);
        Ui.key(getRootPane(), "ctrl END", "end", () -> {
            follow.setSelected(true);
            scrollToEnd();
        });
        Ui.key(getRootPane(), "ctrl HOME", "home", () -> {
            follow.setSelected(false);
            scroll.getVerticalScrollBar().setValue(0);
        });
        Ui.key(getRootPane(), "ctrl EQUALS", "bigger", () -> view.zoom(1f));
        Ui.key(getRootPane(), "ctrl PLUS", "bigger2", () -> view.zoom(1f));
        Ui.key(getRootPane(), "ctrl MINUS", "smaller", () -> view.zoom(-1f));
        Ui.key(getRootPane(), "ESCAPE", "close-search", () -> {
            if (!searchBox.getText().isEmpty()) {
                searchBox.setText("");
                applySearch(true);
            } else {
                dispose();
            }
        });
    }

    private void installPopup() {
        view.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                popup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                popup(e);
            }

            private void popup(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                JPopupMenu menu = new JPopupMenu();
                JMenuItem copy = new JMenuItem("Kopírovat vybrané řádky");
                copy.addActionListener(a -> copySelection());
                int clicked = view.rowAt(e.getY());
                JMenuItem copyEntry = new JMenuItem("Kopírovat celý záznam");
                copyEntry.setEnabled(clicked >= 0);
                copyEntry.addActionListener(a -> {
                    view.selectEntry(clicked);
                    copy(view.entryText(clicked));
                });
                JMenuItem all = new JMenuItem("Vybrat vše");
                all.addActionListener(a -> view.selectAll());
                JMenuItem from = new JMenuItem("Skrýt řádky nad tímto");
                int row = view.rowAt(e.getY());
                int line = row < 0 ? -1 : model.lineAt(row);
                int head = line < 0 ? -1 : model.headOf(line);
                boolean foldable = head >= 0 && model.foldable(head);
                boolean isFolded = foldable && model.isFolded(head);
                JMenuItem fold = new JMenuItem(isFolded ? "Rozbalit záznam" : "Sbalit záznam");
                fold.setEnabled(foldable);
                fold.addActionListener(a -> view.setFolded(row, !isFolded));
                JMenuItem foldEvery = new JMenuItem("Sbalit všechny záznamy");
                foldEvery.addActionListener(a -> {
                    foldAll.setSelected(true);
                    applyFolding();
                });
                JMenuItem unfoldEvery = new JMenuItem("Rozbalit všechny záznamy");
                unfoldEvery.addActionListener(a -> {
                    foldAll.setSelected(false);
                    applyFolding();
                });
                from.setEnabled(row > 0);
                from.addActionListener(a -> hideAbove(row));
                menu.add(copy);
                menu.add(copyEntry);
                menu.add(all);
                menu.addSeparator();
                menu.add(fold);
                menu.add(foldEvery);
                menu.add(unfoldEvery);
                menu.addSeparator();
                menu.add(from);
                menu.show(view, e.getX(), e.getY());
            }
        });
    }

    // ---------------------------------------------------------------- following

    private void schedule(long delay, @Nullable Runnable after) {
        if (poller.isShutdown()) {
            return;
        }
        try {
            poller.schedule(() -> poll(after), delay, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // closing
        }
    }

    /** One look at the file, off the event thread; the next one is planned when this one is done. */
    private void poll(@Nullable Runnable after) {
        if (pause.isSelected()) {
            schedule(POLL_MILLIS, after);
            return;
        }
        LogFollower.Update update;
        String failure = null;
        byte[] classified = new byte[0];
        try {
            update = follower.poll();
            // The levels are worked out here, so a big first read does not hold up the window.
            classified = LogModel.classify(update.lines());
        } catch (IOException | RuntimeException e) {
            update = null;
            failure = SearchEngine.describe(e);
        }
        LogFollower.Update found = update;
        byte[] classes = classified;
        String failed = failure;
        SwingUtilities.invokeLater(() -> {
            polling = true;
            try {
                if (found != null) {
                    apply(found, classes);
                } else {
                    note.setText("Log teď nejde přečíst: " + failed + " Zkouším to dál.");
                }
            } finally {
                polling = false;
            }
            updateLive();
            if (after != null) {
                after.run();
            }
        });
        schedule(update != null && update.more() ? 0 : POLL_MILLIS, null);
    }

    private void apply(LogFollower.Update update, byte[] classes) {
        if (!update.changed()) {
            return;
        }
        lastChange = System.currentTimeMillis();
        if (update.missing()) {
            note.setText("Soubor teď neexistuje (nejspíš rotace logu) – čekám, až se znovu vytvoří.");
            return;
        }
        model.dropPartial();
        boolean wasEmpty = model.size() == 0;
        if (update.reset()) {
            if (!wasEmpty) {
                note.setText("Soubor byl zkrácen nebo nahrazen novým – načteno znovu.");
            } else {
                note.setText("");
            }
            skipped = update.skipped();
            model.clear(skipped > 0 ? 0 : 1);
            view.clearSelection();
        } else if (note.getText().startsWith("Soubor teď neexistuje") || note.getText().startsWith("Log teď nejde")) {
            note.setText("");
        }
        if (update.size() >= 0) {
            size = update.size();
        }
        model.append(update.lines(), classes);
        String writing = update.partial();
        if (writing != null) {
            // The line being written is shown as it is now, and replaced once it is finished.
            model.appendPartial(writing);
        }
        updateLevelBoxes();
        updateSummary();
        updateHits();
        view.changed();
        if (follow.isSelected()) {
            scrollToEnd();
        }
    }

    private void scrollToEnd() {
        SwingUtilities.invokeLater(() -> {
            scrolling = true;
            try {
                view.revalidate();
                scroll.validate();
                JScrollBar bar = scroll.getVerticalScrollBar();
                bar.setValue(bar.getMaximum());
            } finally {
                scrolling = false;
            }
        });
    }

    /** Scrolling up to read stops following; scrolling back to the bottom starts it again. */
    private void userScrolled() {
        if (scrolling || polling) {
            return;
        }
        JScrollBar bar = scroll.getVerticalScrollBar();
        boolean atEnd = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - view.rowHeight();
        if (bar.getValueIsAdjusting() || !atEnd) {
            if (!atEnd && follow.isSelected() && bar.getMaximum() > bar.getVisibleAmount()) {
                follow.setSelected(false);
            }
        } else if (!follow.isSelected()) {
            follow.setSelected(true);
        }
    }

    private void clearShown() {
        model.clear(model.size() == 0 ? 1 : model.number(Math.max(0, model.size() - 1)) + 1);
        view.clearSelection();
        view.changed();
        updateLevelBoxes();
        updateSummary();
        updateHits();
    }

    private void hideAbove(int row) {
        if (row <= 0) {
            return;
        }
        int line = model.lineAt(row);
        List<String> kept = new ArrayList<>();
        for (int i = line; i < model.size(); i++) {
            kept.add(model.line(i));
        }
        long first = model.number(line);
        model.clear(first);
        model.append(kept);
        view.clearSelection();
        view.changed();
        updateLevelBoxes();
        updateSummary();
        updateHits();
        scroll.getVerticalScrollBar().setValue(0);
    }

    // ---------------------------------------------------------------- filters and search

    private void applyLevels() {
        Set<LogLevel> shown = EnumSet.noneOf(LogLevel.class);
        for (Map.Entry<LogLevel, JCheckBox> entry : levelBoxes.entrySet()) {
            if (entry.getValue().isSelected()) {
                shown.add(entry.getKey());
            }
        }
        model.setShownLevels(shown);
        view.clearSelection();
        view.changed();
        updateHits();
        updateSummary();
        if (follow.isSelected()) {
            scrollToEnd();
        }
    }

    private void applyFolding() {
        model.setAllFolded(foldAll.isSelected());
        view.clearSelection();
        view.changed();
        // Back to the log, so the arrows go on folding and moving there.
        view.requestFocusInWindow();
        updateHits();
        updateSummary();
        if (follow.isSelected()) {
            scrollToEnd();
        }
    }

    private void applySearch(boolean jump) {
        String text = Texts.trim(searchBox.getText());
        TextMatcher matcher = null;
        searchBox.setToolTipText(null);
        if (!text.isEmpty()) {
            SearchOptions options = new SearchOptions();
            options.setQuery(text);
            options.setIgnoreDiacritics(true);
            try {
                matcher = new ExpressionMatcher(options, false);
            } catch (PatternSyntaxException e) {
                matcher = null;
            }
        }
        model.setSearch(matcher, onlyMatching.isSelected());
        view.clearSelection();
        view.changed();
        updateHits();
        updateSummary();
        if (jump && matcher != null && !onlyMatching.isSelected()) {
            step(1);
        } else if (follow.isSelected()) {
            scrollToEnd();
        }
    }

    /** The next or previous line with the search on it, from the one looked at or from the top of the view. */
    private void step(int direction) {
        if (model.search() == null) {
            focusSearch();
            return;
        }
        int rows = model.visibleCount();
        if (rows == 0) {
            return;
        }
        int from = view.currentHit();
        if (from < 0) {
            Rectangle visible = scroll.getViewport().getViewRect();
            from = direction > 0 ? Math.max(-1, visible.y / view.rowHeight() - 1)
                    : Math.min(rows, (visible.y + visible.height) / view.rowHeight() + 1);
        }
        // From a row to a line of the file, so a hit folded away inside an entry is found too.
        int fromLine;
        if (from < 0) {
            fromLine = -1;
        } else if (from >= rows) {
            fromLine = model.size();
        } else {
            fromLine = model.lineAt(from);
        }
        int line = model.nextMatch(fromLine, direction);
        if (line < 0) {
            hitCounter.setText("nenalezeno");
            return;
        }
        boolean wrapped = direction > 0 ? line <= fromLine : line >= fromLine;
        int row = reveal(line);
        if (row < 0) {
            return;
        }
        showRow(row);
        if (wrapped) {
            note.setText(direction > 0 ? "Hledání pokračuje od začátku." : "Hledání pokračuje od konce.");
        }
    }

    /** The row a line is shown at, unfolding the entry it is folded away in; -1 when it is not shown. */
    private int reveal(int line) {
        int row = model.exactRowOf(line);
        if (row < 0 && model.setFolded(line, false)) {
            view.changed();
            updateSummary();
            row = model.exactRowOf(line);
        }
        return row;
    }

    private void showRow(int row) {
        follow.setSelected(false);
        view.setCurrentHit(row);
        Rectangle bounds = view.rowBounds(row);
        Rectangle visible = scroll.getViewport().getViewRect();
        scrolling = true;
        try {
            if (bounds.y < visible.y || bounds.y + bounds.height > visible.y + visible.height) {
                int y = Math.max(0, bounds.y - visible.height / 3);
                scroll.getViewport().setViewPosition(new java.awt.Point(visible.x, Math.min(y,
                        Math.max(0, view.getHeight() - visible.height))));
            }
        } finally {
            scrolling = false;
        }
        updateHits();
    }

    /** Shows a line of the file: the first hit of the search from there on, or the line itself. */
    private void jumpTo(int fileLine) {
        int line = 0;
        if (fileLine > 0 && model.number(0) > 0) {
            line = (int) Math.max(0, Math.min(model.size() - 1, fileLine - model.number(0)));
        }
        if (model.search() != null) {
            int hit = model.nextMatch(line - 1, 1);
            if (hit >= line) {
                int row = reveal(hit);
                if (row >= 0) {
                    showRow(row);
                    return;
                }
            }
        }
        if (fileLine > 0) {
            int row = reveal(line);
            if (row < 0) {
                row = model.rowOf(line);
            }
            if (row >= 0) {
                showRow(row);
            }
        }
    }

    private void focusSearch() {
        searchBox.requestFocusInWindow();
        searchBox.selectAll();
    }

    private void copySelection() {
        Component focus = getFocusOwner();
        if (focus instanceof JTextField) {
            ((JTextField) focus).copy();
            return;
        }
        copy(view.selectedText());
    }

    private void copy(String text) {
        if (text.isEmpty()) {
            return;
        }
        int lines = 0;
        for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
            lines++;
        }
        try {
            Desktops.copy(text);
            note.setText("Zkopírováno do schránky: " + Plural.count(lines, "řádek", "řádky", "řádků") + ".");
        } catch (IllegalStateException e) {
            note.setText("Schránku právě používá jiná aplikace.");
        }
    }

    // ---------------------------------------------------------------- status

    private void updateLevelBoxes() {
        for (Map.Entry<LogLevel, JCheckBox> entry : levelBoxes.entrySet()) {
            int count = model.count(entry.getKey());
            JCheckBox box = entry.getValue();
            box.setText(entry.getKey().label() + (count > 0 ? "  " + String.format(new Locale("cs", "CZ"), "%,d", count) : ""));
            Color ink = SyntaxColors.of(entry.getKey().kind());
            box.setForeground(ink == null ? Theme.palette().text : ink);
        }
    }

    private void updateHits() {
        if (model.search() == null) {
            hitCounter.setText("");
            return;
        }
        int matching = model.matchingCount();
        hitCounter.setText(matching == 0 ? "nenalezeno" : Plural.count(matching, "řádek", "řádky", "řádků"));
    }

    private void updateSummary() {
        StringBuilder text = new StringBuilder();
        int shown = model.visibleCount();
        text.append(Plural.count(model.size(), "řádek", "řádky", "řádků"));
        if (shown != model.size()) {
            text.append(", zobrazeno ").append(String.format(new Locale("cs", "CZ"), "%,d", shown));
        }
        text.append(" · ").append(FileResult.formatSize(size)).append(" · ").append(follower.charset().displayName());
        summary.setText(text.toString());
        if (skipped > 0 && note.getText().isEmpty()) {
            note.setText("Zobrazen konec souboru, prvních " + FileResult.formatSize(skipped) + " se nenačetlo.");
        }
    }

    private void updateLive() {
        String time = lastChange == 0 ? "" : " · změna " + new SimpleDateFormat("HH:mm:ss").format(new Date(lastChange));
        live.setText(pause.isSelected() ? "○ Pozastaveno" + time : "● Sleduje změny" + time);
        live.setForeground(pause.isSelected() ? Theme.palette().faint : SyntaxColors.of(TokenKind.STRING));
    }

    private void openExternally(File file) {
        try {
            Desktops.open(file);
        } catch (IOException | RuntimeException e) {
            note.setText("Soubor se nepodařilo otevřít.");
        }
    }

    private void reveal(File file) {
        try {
            Desktops.reveal(file);
        } catch (IOException | RuntimeException e) {
            note.setText("Složku se nepodařilo otevřít.");
        }
    }
}
