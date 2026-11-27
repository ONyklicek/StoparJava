package cz.nyoncode.stopar.ui.main;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.VisibleForTesting;
import cz.nyoncode.stopar.core.export.ResultArchive;
import cz.nyoncode.stopar.core.export.ResultWriter;
import cz.nyoncode.stopar.core.export.ResultWriters;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.Hit;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.ScanPhase;
import cz.nyoncode.stopar.core.model.ScanProgress;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SearchSummary;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchListener;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.component.Notice;
import cz.nyoncode.stopar.ui.dialog.HelpWindow;
import cz.nyoncode.stopar.ui.dialog.QueryBuilderDialog;
import cz.nyoncode.stopar.ui.dialog.RegexHelpPopup;
import cz.nyoncode.stopar.ui.log.LogReader;
import cz.nyoncode.stopar.ui.log.LogReaders;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Desktops;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.TransferHandler;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.GraphicsEnvironment;
import java.awt.KeyboardFocusManager;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The window: where and what to search at the top, the results with their preview below, and the status
 * line along the bottom. Worker threads never touch the table; they fill queues that a timer empties
 * five times a second.
 */
@NotThreadSafe
public final class MainWindow extends JFrame {

    private static final long serialVersionUID = 1L;

    private final transient AppSettings settings;
    private final transient SearchForm form;
    private final transient ResultsTable results;
    private final transient PreviewPane previewPane;
    private final transient PreviewController preview;
    private final transient StatusBar status;
    private final Notice notice = new Notice();

    private final JLabel resultsCaption = Ui.heading("Výsledky", 15f);
    private final JLabel resultsHits = Ui.muted("");
    private final JTextField filterBox = Ui.field(16, "Filtrovat výsledky", true);
    private final JCheckBox allHits;
    private final JCheckBox withoutText;
    private final List<JButton> exportButtons = new ArrayList<>();

    private final JSplitPane split;
    private final Card previewCard;
    private final JPanel emptyState = Card.clear(null);
    private final JLabel emptyTitle = Ui.heading("Zadejte složku a hledaný výraz", 15f);
    private final JLabel emptyHint = Ui.muted("");

    private static final Locale CZECH = new Locale("cs", "CZ");

    private final DefaultListModel<ScanError> errors = new DefaultListModel<>();
    private final JPanel errorPane = Card.clear(new BorderLayout(0, 6));

    private final transient ConcurrentLinkedQueue<FileResult> incoming = new ConcurrentLinkedQueue<>();
    private final transient ConcurrentLinkedQueue<ScanError> incomingErrors = new ConcurrentLinkedQueue<>();
    private volatile transient ScanProgress progress = new ScanProgress(ScanPhase.ENUMERATING, 0, 0, "");
    private final Timer drain;
    private transient @Nullable CancellationToken cancellation;
    /** Told when a search starts, so work started ahead of it (warming up at start-up) makes way. */
    private transient @Nullable Runnable searchStarting;
    private transient List<String> lastRoots = new ArrayList<>();
    /** The search the table shows the results of; the archive carries a record of it. */
    private transient @Nullable SearchOptions lastOptions;
    private long totalHits;

    public MainWindow(AppSettings settings) {
        super("Stopař");
        this.settings = settings;
        setIconImages(Icons.applicationImages());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(720, 560));

        form = new SearchForm(settings, new SearchForm.Actions() {
            @Override
            public void search() {
                onSearch();
            }

            @Override
            public void regexHelp(Component anchor) {
                RegexHelpPopup.show(anchor, form::insertPattern, MainWindow.this::openBuilder, () -> openHelp("regex"));
            }

            @Override
            public void notice(String message) {
                showNotice(message);
            }

            @Override
            public void forgetFolders() {
                settings.forgetFolders();
                form.refreshHistory();
                showNotice("Historie složek je smazaná a složky se nebudou ukládat.");
            }

            @Override
            public void clearHistory() {
                onClearHistory();
            }
        });

        results = new ResultsTable(settings);
        previewPane = new PreviewPane(13f, 0.2f, 7, 8, null);
        preview = new PreviewController(previewPane, form::buildOptions, new PreviewController.Neighbours() {
            @Override
            public @Nullable FileResult move(FileResult from, int direction) {
                List<FileResult> rows = results.visibleRows();
                int next = rows.indexOf(from) + direction;
                if (next < 0 || next >= rows.size()) {
                    return null;
                }
                FileResult target = rows.get(next);
                selecting = true;
                try {
                    results.select(target);
                } finally {
                    selecting = false;
                }
                return target;
            }

            @Override
            public void notice(String message) {
                showNotice(message);
            }
        });
        status = new StatusBar(this::toggleErrors, () -> openHelp(null), logChooser(), this::applyTheme);

        drain = new Timer(200, e -> drainTick());

        allHits = Ui.check("Exportovat všechny nálezy", settings.isExportAllHits());
        allHits.addActionListener(e -> settings.setExportAllHits(allHits.isSelected()));
        withoutText = Ui.check("Bez textu z dokumentů", settings.isExportWithoutText());
        withoutText.setToolTipText("Export ani archiv nebudou obsahovat ukázky textu z dokumentů");
        withoutText.addActionListener(e -> settings.setExportWithoutText(withoutText.isSelected()));

        previewCard = buildPreviewCard();
        split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, buildTableCard(), previewCard);
        split.setResizeWeight(1.0);
        split.setContinuousLayout(true);
        split.setBorder(BorderFactory.createEmptyBorder());
        split.setOpaque(false);
        previewCard.setVisible(false);

        JPanel content = new JPanel(new BorderLayout(0, 10)) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Theme.palette().window);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        content.setBorder(BorderFactory.createEmptyBorder(12, 14, 8, 14));
        content.add(form.component(), BorderLayout.NORTH);
        content.add(buildResultsArea(), BorderLayout.CENTER);
        content.add(status.component(), BorderLayout.SOUTH);
        setContentPane(content);

        installKeys();
        installDrop();
        restoreWindow();
        updateEmptyState(null);

        results.table().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !selecting) {
                FileResult selected = results.selected();
                showPreviewCard(selected != null);
                preview.show(selected, 0, 0);
                logReader.setVisible(selected != null && suitsLog(selected));
            } else if (!e.getValueIsAdjusting()) {
                showPreviewCard(results.selected() != null);
            }
        });

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                onClose();
            }
        });
        Theme.onChange(() -> {
            status.markTheme(Theme.mode());
            repaint();
        });
    }

    private boolean selecting;
    private final JButton logReader = Ui.button("Čtečka logů", null, e -> openPreviewedLog());

    private void openPreviewedLog() {
        FileResult file = preview.file();
        if (file != null) {
            openLog(file);
        }
    }

    // ---------------------------------------------------------------- layout

    private JComponent buildResultsArea() {
        JPanel header = Card.clear(new BorderLayout(10, 0));
        JPanel left = Card.clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.add(resultsCaption);
        left.add(resultsHits);
        filterBox.setPreferredSize(new Dimension(240, 32));
        Ui.onChange(filterBox, () -> {
            results.setFilter(filterBox.getText());
            updateCaption();
        });
        left.add(Box.createHorizontalStrut(8));
        left.add(filterBox);
        header.add(left, BorderLayout.WEST);

        JPanel right = Card.clear(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton columnsButton = Ui.button("Sloupce", null, null);
        columnsButton.addActionListener(e -> results.showColumnMenu(columnsButton));
        right.add(columnsButton);
        right.add(allHits);
        right.add(withoutText);
        for (ResultWriter writer : ResultWriters.available()) {
            JButton button = Ui.button(writer.id().toUpperCase(Locale.ROOT), null, e -> export(writer));
            button.setToolTipText("Uložit výsledky jako " + writer.description());
            exportButtons.add(button);
            right.add(button);
        }
        JButton archive = Ui.button("Zabalit do ZIP", null, e -> archive());
        archive.setIcon(Icons.glyph(Icons.Glyph.ARCHIVE, 15));
        archive.setToolTipText("Zabalit nalezené soubory do jednoho archivu ZIP se záznamem o hledání; z prohledaných archivů jen soubory, které odpovídají");
        exportButtons.add(archive);
        right.add(archive);
        header.add(right, BorderLayout.EAST);

        buildErrorPane();

        JLayeredPane layers = new JLayeredPane();
        layers.setLayout(new OverlayLayout());
        layers.add(split, JLayeredPane.DEFAULT_LAYER);
        emptyState.setLayout(new javax.swing.BoxLayout(emptyState, javax.swing.BoxLayout.Y_AXIS));
        JLabel glyph = new JLabel(Icons.glyph(Icons.Glyph.SEARCH, 36, Theme.palette().faint));
        for (JComponent c : new JComponent[] {glyph, emptyTitle, emptyHint}) {
            c.setAlignmentX(Component.CENTER_ALIGNMENT);
        }
        emptyState.add(glyph);
        emptyState.add(Box.createVerticalStrut(10));
        emptyState.add(emptyTitle);
        emptyState.add(Box.createVerticalStrut(4));
        emptyState.add(emptyHint);
        layers.add(emptyState, JLayeredPane.PALETTE_LAYER);
        layers.add(notice, JLayeredPane.POPUP_LAYER);

        JPanel area = Card.clear(new BorderLayout(0, 8));
        area.add(header, BorderLayout.NORTH);
        area.add(layers, BorderLayout.CENTER);
        area.add(errorPane, BorderLayout.SOUTH);
        return area;
    }

    /** The split fills the layer; the empty state sits over the table; the notice floats at the bottom. */
    private final class OverlayLayout implements LayoutManager {
        @Override
        public void addLayoutComponent(String name, Component comp) {
        }

        @Override
        public void removeLayoutComponent(Component comp) {
        }

        @Override
        public Dimension preferredLayoutSize(Container parent) {
            return split.getPreferredSize();
        }

        @Override
        public Dimension minimumLayoutSize(Container parent) {
            return new Dimension(300, 200);
        }

        @Override
        public void layoutContainer(Container parent) {
            int w = parent.getWidth();
            int h = parent.getHeight();
            split.setBounds(0, 0, w, h);
            int tableWidth = previewCard.isVisible() ? split.getDividerLocation() : w;
            Dimension empty = emptyState.getPreferredSize();
            emptyState.setBounds((tableWidth - empty.width) / 2, Math.max(40, (h - empty.height) / 2), empty.width, empty.height);
            Dimension size = notice.getPreferredSize();
            int noticeWidth = Math.min(w - 40, Math.max(size.width, 320));
            notice.setBounds((w - noticeWidth) / 2, h - size.height - 16, noticeWidth, size.height);
        }
    }

    private JComponent buildTableCard() {
        Card card = new Card(new BorderLayout(), 1, 14);
        JScrollPane scroll = new JScrollPane(results.table());
        scroll.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        card.add(scroll, BorderLayout.CENTER);
        card.setMinimumSize(new Dimension(260, 100));

        results.table().addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    FileResult row = results.rowAt(results.table().rowAtPoint(e.getPoint()));
                    if (row != null) {
                        openFile(row);
                    }
                }
            }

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
                int row = results.table().rowAtPoint(e.getPoint());
                if (row >= 0) {
                    results.table().getSelectionModel().setSelectionInterval(row, row);
                }
                FileResult selected = results.selected();
                if (selected != null) {
                    contextMenu(selected).show(results.table(), e.getX(), e.getY());
                }
            }
        });
        return card;
    }

    private JPopupMenu contextMenu(FileResult row) {
        JPopupMenu menu = new JPopupMenu();
        JMenuItem open = new JMenuItem("Otevřít soubor");
        open.addActionListener(e -> openFile(row));
        JMenuItem reveal = new JMenuItem("Otevřít umístění");
        reveal.addActionListener(e -> revealFile(row));
        JMenuItem log = new JMenuItem("Otevřít ve čtečce logů");
        log.setVisible(LogReaders.get() != null);
        log.setEnabled(suitsLog(row));
        log.addActionListener(e -> openLog(row));
        JMenuItem copyPath = new JMenuItem("Kopírovat celou cestu");
        copyPath.addActionListener(e -> copy(row.fullPath()));
        JMenuItem copyPreview = new JMenuItem("Kopírovat náhled");
        copyPreview.addActionListener(e -> {
            Hit hit = row.firstHit();
            copy(hit == null ? row.preview() : hit.previewMarked());
        });
        menu.add(open);
        menu.add(reveal);
        menu.add(log);
        menu.addSeparator();
        menu.add(copyPath);
        menu.add(copyPreview);
        return menu;
    }

    private Card buildPreviewCard() {
        Card card = new Card(new BorderLayout(0, 8));
        card.add(Ui.caption("NÁHLED"), BorderLayout.NORTH);
        card.add(previewPane, BorderLayout.CENTER);
        JButton open = Ui.button("Otevřít soubor", null, e -> {
            FileResult file = preview.file();
            if (file != null) {
                openFile(file);
            }
        });
        JButton reveal = Ui.button("Otevřít složku", null, e -> {
            FileResult file = preview.file();
            if (file != null) {
                revealFile(file);
            }
        });
        logReader.setToolTipText("Otevřít ve čtečce logů: barevně, s filtrem úrovní a průběžným sledováním (Ctrl+L)");
        logReader.setVisible(false);
        JButton detach = Ui.iconButton(Icons.Glyph.DETACH, "Náhled v samostatném okně (Ctrl+P)", null, e -> detachPreview());
        JPanel footer = Card.clear(new BorderLayout());
        JPanel buttons = Card.clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        buttons.add(open);
        buttons.add(reveal);
        buttons.add(logReader);
        footer.add(buttons, BorderLayout.WEST);
        footer.add(detach, BorderLayout.EAST);
        card.add(footer, BorderLayout.SOUTH);
        card.setMinimumSize(new Dimension(300, 100));
        return card;
    }

    private void showPreviewCard(boolean visible) {
        if (previewCard.isVisible() == visible) {
            return;
        }
        previewCard.setVisible(visible);
        if (visible) {
            int width = (int) Math.max(320, Math.min(470, getWidth() * 0.32));
            split.setDividerLocation(Math.max(260, split.getWidth() - width - split.getDividerSize()));
        }
        split.revalidate();
    }

    private void buildErrorPane() {
        JList<ScanError> list = new JList<>(errors);
        list.setCellRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean isSelected, boolean focus) {
                super.getListCellRendererComponent(l, value, index, isSelected, false);
                ScanError error = (ScanError) value;
                setText("<html><b>" + escape(error.path()) + "</b>&nbsp;&nbsp;<span style='color:"
                        + hex(Theme.palette().muted) + "'>" + escape(error.reason()) + "</span></html>");
                setBorder(BorderFactory.createEmptyBorder(3, 8, 3, 8));
                return this;
            }
        });
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(200, 150));
        JPanel top = Card.clear(new BorderLayout());
        top.add(Ui.caption("NEPŘEČTENÉ SOUBORY"), BorderLayout.WEST);
        top.add(Ui.button("Zavřít", FlatButtonUI.SUBTLE, e -> toggleErrors()), BorderLayout.EAST);
        errorPane.add(top, BorderLayout.NORTH);
        errorPane.add(scroll, BorderLayout.CENTER);
        errorPane.setVisible(false);
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static String hex(java.awt.Color colour) {
        return String.format("#%02x%02x%02x", colour.getRed(), colour.getGreen(), colour.getBlue());
    }

    private void toggleErrors() {
        errorPane.setVisible(!errorPane.isVisible() && !errors.isEmpty());
        errorPane.revalidate();
    }

    // ---------------------------------------------------------------- searching

    private void onSearch() {
        if (form.isSearching()) {
            CancellationToken token = cancellation;
            if (token != null) {
                token.cancel();
            }
            status.setStatus("Zastavuji…");
            return;
        }

        SearchOptions options = form.buildOptions();
        List<String> roots = options.rootList();
        List<String> missing = SearchForm.missing(roots);
        if (roots.isEmpty() || missing.size() == roots.size()) {
            form.showError(roots.isEmpty() ? "Zadejte složku, ve které se má hledat."
                    : roots.size() == 1 ? "Zadaná složka neexistuje nebo není dostupná."
                    : "Ani jedna ze zadaných složek neexistuje nebo není dostupná.");
            form.focusFirstFolder();
            return;
        }
        String problem = form.hasComposed() ? null : form.firstTermProblem(options);
        if (problem != null) {
            form.showError(problem);
            form.focusQuery();
            return;
        }
        if (!missing.isEmpty()) {
            showNotice(missing.size() == 1
                    ? "Složka " + missing.get(0) + " není dostupná, hledá se jen ve zbývajících."
                    : "Nedostupné složky (" + missing.size() + ") se přeskočily, hledá se jen ve zbývajících.");
        }
        form.clearError();
        warnAboutUnreadableFilter(options);
        for (int i = roots.size() - 1; i >= 0; i--) {
            settings.addRecentFolder(roots.get(i));
        }
        form.refreshHistory();

        lastRoots = roots;
        lastOptions = options;
        preview.setRanMode(options.getMode());
        preview.forget();
        results.clear();
        errors.clear();
        incoming.clear();
        incomingErrors.clear();
        totalHits = 0;
        status.setErrors(0);
        errorPane.setVisible(false);
        emptyState.setVisible(false);
        showPreviewCard(false);
        preview.show(null, 0, 0);
        updateCaption();

        Runnable starting = searchStarting;
        if (starting != null) {
            starting.run();
        }
        form.setSearching(true);
        progress = new ScanProgress(ScanPhase.ENUMERATING, 0, 0, "");
        status.setProgress(-1);
        status.setStatus("Procházím strukturu…");

        CancellationToken token = new CancellationToken();
        cancellation = token;
        drain.start();

        Thread worker = new Thread(() -> {
            SearchSummary summary = null;
            Throwable failure = null;
            try {
                summary = new SearchEngine().run(options, token, new SearchListener() {
                    @Override
                    public void resultFound(FileResult result) {
                        incoming.add(result);
                    }

                    @Override
                    public void errorFound(ScanError error) {
                        incomingErrors.add(error);
                    }

                    @Override
                    public void progressChanged(ScanProgress value) {
                        progress = value;
                    }
                });
            } catch (RuntimeException | Error e) {
                failure = e;
            }
            SearchSummary finished = summary;
            Throwable failed = failure;
            SwingUtilities.invokeLater(() -> finish(options, finished, failed));
        }, "stopar-search");
        worker.setDaemon(true);
        worker.start();
    }

    private void finish(SearchOptions options, @Nullable SearchSummary summary, @Nullable Throwable failure) {
        drain.stop();
        drainQueues();
        form.setSearching(false);
        cancellation = null;
        status.setCurrentFile("");
        if (summary == null) {
            status.setProgress(0);
            status.setStatus("Připraven");
            showFailure(failure == null ? new IllegalStateException() : failure);
            return;
        }
        status.setProgress(100);
        status.setStatus((summary.cancelled() ? "Zastaveno – " : "Hotovo – ") + found(results.size()) + aside(summary));
        updateEmptyState(options);
        updateCaption();
    }

    /** An extension no reader opens would otherwise produce an empty table and no reason for it. */
    private void warnAboutUnreadableFilter(SearchOptions options) {
        if (options.getMode() == SearchMode.FILE_NAMES) {
            return;
        }
        List<String> unreadable = Extractors.standard().unreadable(options.extensionSet());
        if (unreadable.isEmpty()) {
            return;
        }
        StringBuilder list = new StringBuilder();
        for (String extension : unreadable) {
            if (list.length() > 0) {
                list.append(", ");
            }
            list.append(extension.startsWith(".") ? extension.substring(1) : extension);
        }
        showNotice(options.getMode() == SearchMode.CONTENT
                ? "Do souborů " + list + " Stopař nevidí — hledat v nich obsah nelze."
                : "Do souborů " + list + " Stopař nevidí — hledá se v nich jen podle názvu.");
    }

    private void drainTick() {
        boolean added = drainQueues();
        ScanProgress now = progress;
        CancellationToken token = cancellation;
        boolean stopping = token != null && token.isCancelled();
        if (now.phase() == ScanPhase.ENUMERATING) {
            // The search runs while the walk goes on, so there is a count to show but no share of a whole yet.
            status.setProgress(-1);
            status.setStatus(stopping ? "Zastavuji…"
                    : now.total() == 0 ? "Procházím strukturu…"
                    : "Hledám… prohledáno " + count(now.processed()) + " z dosud nalezených " + count(now.total()));
        } else if (now.phase() == ScanPhase.SEARCHING) {
            status.setProgress(now.percent());
            status.setStatus(stopping ? "Zastavuji…" : "Hledám…");
        }
        status.setCurrentFile(now.currentFile());
        if (added) {
            updateCaption();
        }
    }

    private boolean drainQueues() {
        List<FileResult> batch = new ArrayList<>();
        FileResult result;
        while ((result = incoming.poll()) != null) {
            batch.add(result);
            totalHits += result.hitCount();
        }
        if (!batch.isEmpty()) {
            // The row somebody picked stays picked as rows stream in, but the view stays where it was
            // scrolled to: jumping back to the selection every tick made the table impossible to scroll.
            FileResult selected = results.selected();
            selecting = true;
            try {
                results.addAll(batch);
                if (selected != null && results.selected() != selected) {
                    results.select(selected, false);
                }
            } finally {
                selecting = false;
            }
        }
        ScanError error;
        boolean newErrors = false;
        while ((error = incomingErrors.poll()) != null) {
            errors.addElement(error);
            newErrors = true;
        }
        if (newErrors) {
            status.setErrors(errors.size());
        }
        return !batch.isEmpty();
    }

    /** A count as Czech writes it, thousands apart: 12 345. */
    static String count(int value) {
        return String.format(CZECH, "%,d", value);
    }

    /** Czech needs three forms; "nalezeno 1 souborů" reads as a bug. */
    static String found(int count) {
        if (count == 0) {
            return "nic nenalezeno";
        }
        if (count == 1) {
            return "nalezen 1 soubor";
        }
        if (count <= 4) {
            return "nalezeny " + count + " soubory";
        }
        return "nalezeno " + count + " souborů";
    }

    /** What the search deliberately did not do belongs in the headline, not in a list nobody opens. */
    static String aside(SearchSummary summary) {
        List<String> parts = new ArrayList<>();
        int big = summary.filesTooBig();
        if (big > 0) {
            parts.add(big == 1 ? "1 soubor byl příliš velký"
                    : big <= 4 ? big + " soubory byly příliš velké" : big + " souborů bylo příliš velkých");
        }
        int slow = summary.filesTooSlow();
        if (slow > 0) {
            parts.add(slow == 1 ? "u 1 souboru byl výraz příliš složitý" : "u " + slow + " souborů byl výraz příliš složitý");
        }
        return parts.isEmpty() ? "" : " · " + String.join(", ", parts);
    }

    private void updateCaption() {
        long files;
        long hits;
        if (!results.isFiltered()) {
            files = results.size();
            hits = totalHits;
        } else {
            files = 0;
            hits = 0;
            for (FileResult row : results.visibleRows()) {
                files++;
                hits += row.hitCount();
            }
        }
        resultsCaption.setText(files == 0 ? "Výsledky" : Plural.count(files, "soubor", "soubory", "souborů"));
        resultsHits.setText(hits == 0 ? "" : "· " + Plural.count(hits, "výskyt", "výskyty", "výskytů"));
    }

    private void updateEmptyState(@Nullable SearchOptions options) {
        if (options == null) {
            emptyTitle.setText("Zadejte složku a hledaný výraz");
            emptyHint.setText("Složku jde do okna i přetáhnout.");
            emptyState.setVisible(true);
            return;
        }
        if (results.size() > 0) {
            emptyState.setVisible(false);
            return;
        }
        List<String> hints = new ArrayList<>();
        if (options.isCaseSensitive()) {
            hints.add("vypnout rozlišování velikosti písmen");
        }
        if (!options.isIgnoreDiacritics()) {
            hints.add("zapnout ignorování diakritiky");
        }
        if (options.isWholeWord()) {
            hints.add("vypnout hledání celého slova");
        }
        if (options.getMode() == SearchMode.FILE_NAMES) {
            hints.add("přepnout na režim Obsah");
        }
        if (options.termList().size() > 1 && options.getTermJoin() == Join.ALL) {
            hints.add("hledat kterýkoli z výrazů místo všech");
        }
        String hint;
        if (hints.isEmpty()) {
            hint = "Zkuste jiný výraz nebo jinou složku.";
        } else if (hints.size() == 1) {
            hint = "Zkuste " + hints.get(0) + ".";
        } else {
            hint = "Zkuste " + String.join(", ", hints.subList(0, hints.size() - 1)) + " nebo " + hints.get(hints.size() - 1) + ".";
        }
        emptyTitle.setText("Nic nenalezeno");
        emptyHint.setText(hint);
        emptyState.setVisible(true);
    }

    // ---------------------------------------------------------------- files

    private void openFile(FileResult row) {
        File file = new File(row.fullPath());
        if (!file.exists()) {
            showNotice("Soubor už neexistuje: " + row.fileName());
            return;
        }
        if (Desktops.isExecutable(row.fullPath())) {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Soubor „" + row.fileName() + "“ je program nebo skript a po otevření se spustí.\nOpravdu ho otevřít?",
                    "Otevřít soubor", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (answer != JOptionPane.YES_OPTION) {
                return;
            }
        }
        try {
            Desktops.open(file);
        } catch (Exception e) {
            showNotice("Soubor se nepodařilo otevřít: " + row.fileName());
        }
    }

    /** The log reader on a found file, at the line being previewed, with what was searched for marked. */
    private void openLog(FileResult row) {
        File file = new File(row.fullPath());
        if (!file.exists()) {
            showNotice("Soubor už neexistuje: " + row.fileName());
            return;
        }
        int line = 0;
        Occurrence shown = preview.file() == row ? preview.occurrence() : row.firstOccurrence();
        if (shown != null && shown.location().startsWith("Řádek ")) {
            try {
                line = Integer.parseInt(shown.location().substring("Řádek ".length()).trim());
            } catch (NumberFormatException e) {
                line = 0;
            }
        }
        LogReader reader = LogReaders.get();
        if (reader != null) {
            reader.open(this, file.toPath(), searchedText(), line);
        }
    }

    /** Opens a log the user picks; null when the log reader is not there. */
    private @Nullable Runnable logChooser() {
        LogReader reader = LogReaders.get();
        return reader == null ? null : () -> reader.choose(this);
    }

    /** Whether the log reader is there and suits a found file. */
    private static boolean suitsLog(FileResult row) {
        LogReader reader = LogReaders.get();
        return reader != null && reader.suits(row);
    }

    /** What the last search looked for, as plain text the reader can mark; null when it was not plain text. */
    private @Nullable String searchedText() {
        SearchOptions options = lastOptions;
        if (options == null || options.isUseRegex() || options.getComposed() != null) {
            return null;
        }
        List<String> terms = options.termList();
        return terms.isEmpty() ? null : terms.get(0);
    }

    private void revealFile(FileResult row) {
        try {
            Desktops.reveal(new File(row.fullPath()));
        } catch (Exception e) {
            showNotice("Složku se nepodařilo otevřít.");
        }
    }

    private void copy(String text) {
        try {
            Desktops.copy(text);
        } catch (IllegalStateException e) {
            showNotice("Schránku právě používá jiná aplikace.");
        }
    }

    // ---------------------------------------------------------------- export

    private void export(ResultWriter writer) {
        List<FileResult> rows = results.visibleRows();
        if (rows.isEmpty()) {
            showNotice("Není co exportovat.");
            return;
        }
        File target = chooseTarget("stopar-nalezy" + writer.extension(), writer.description(), writer.extension());
        if (target == null) {
            return;
        }
        boolean all = allHits.isSelected();
        boolean text = !withoutText.isSelected();
        busy(true, "Ukládám…");
        runInBackground(() -> {
            try {
                ResultWriters.write(writer, target.toPath(), rows, all, text);
                return "Uloženo: " + target.getName() + (text ? " – včetně ukázek textu z dokumentů." : " – bez textu z dokumentů.");
            } catch (Exception e) {
                return "Export se nezdařil: " + SearchEngine.describe(e);
            }
        });
    }

    /** Packs the files on screen into one ZIP, keeping their folders relative to where they were found. */
    private void archive() {
        List<FileResult> rows = results.visibleRows();
        if (rows.isEmpty()) {
            showNotice("Není co zabalit.");
            return;
        }
        File target = chooseTarget("stopar-nalezy.zip", "Archiv ZIP", ".zip");
        if (target == null) {
            return;
        }
        List<String> roots = new ArrayList<>(lastRoots);
        SearchOptions search = lastOptions;
        boolean all = allHits.isSelected();
        boolean text = !withoutText.isSelected();
        boolean withList = settings.isArchiveWithList();
        CancellationToken token = new CancellationToken();
        busy(true, "Balím soubory…");
        List<ScanError> skipped = new ArrayList<>();
        runInBackground(() -> {
            try {
                ResultArchive.Report report = ResultArchive.write(target.toPath(), rows, roots, withList, all, text, search, token,
                        (done, total, path) -> SwingUtilities.invokeLater(() -> {
                            status.setProgress(total == 0 ? 100 : done * 100.0 / total);
                            status.setCurrentFile(path);
                        }));
                skipped.addAll(report.skipped());
                String message = "Zabaleno " + Plural.count(report.files(), "soubor", "soubory", "souborů")
                        + " do " + target.getName() + ".";
                if (!report.skipped().isEmpty()) {
                    message += " " + report.skipped().size() + " se nepodařilo přidat, jsou mezi nepřečtenými.";
                }
                return message;
            } catch (CancelledException e) {
                return "Balení zastaveno.";
            } catch (Exception e) {
                return "Archiv se nepodařilo vytvořit: " + SearchEngine.describe(e);
            }
        }, () -> {
            for (ScanError error : skipped) {
                errors.addElement(error);
            }
            status.setErrors(errors.size());
            status.setCurrentFile("");
        });
    }

    private @Nullable File chooseTarget(String name, String description, String extension) {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Uložit jako");
        chooser.setFileFilter(new FileNameExtensionFilter(description + " (*" + extension + ")", extension.substring(1)));
        chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), name));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return null;
        }
        File file = chooser.getSelectedFile();
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith(extension)) {
            file = new File(file.getParentFile(), file.getName() + extension);
        }
        if (file.exists() && JOptionPane.showConfirmDialog(this, "Soubor „" + file.getName() + "“ už existuje. Přepsat ho?",
                "Uložit jako", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return null;
        }
        return file;
    }

    private void busy(boolean value, String text) {
        for (JButton button : exportButtons) {
            button.setEnabled(!value);
        }
        status.setProgress(value ? -1 : 100);
        status.setStatus(value ? text : "Připraven");
    }

    private void runInBackground(java.util.function.Supplier<String> work) {
        runInBackground(work, () -> {
        });
    }

    private void runInBackground(java.util.function.Supplier<String> work, Runnable after) {
        Thread thread = new Thread(() -> {
            // Whatever happens, the buttons come back: an export that failed on a class it could not load
            // (a JAR on a lost network share) would otherwise leave them disabled for good.
            String message = "Nepodařilo se dokončit.";
            try {
                message = work.get();
            } catch (RuntimeException | Error e) {
                message = "Nepodařilo se dokončit: " + SearchEngine.describe(e);
            } finally {
                String said = message;
                SwingUtilities.invokeLater(() -> {
                    busy(false, "");
                    after.run();
                    showNotice(said);
                });
            }
        }, "stopar-export");
        thread.setDaemon(true);
        thread.start();
    }

    // ---------------------------------------------------------------- windows

    private void openBuilder() {
        Query query = QueryBuilderDialog.open(this, settings, form.queryText(), form.caseSensitive(), form.ignoreDiacritics());
        if (query != null && !query.isEmpty()) {
            form.useComposed(query);
            showNotice("Hledá se podle sestaveného dotazu. Přepsáním textu se vrátíte k obyčejnému hledání.");
        }
    }

    private void openHelp(@Nullable String chapter) {
        HelpWindow.show(this, chapter);
    }

    private void detachPreview() {
        DetachedPreview window = new DetachedPreview(this, settings, preview, this::openFile, this::copy);
        preview.attach(window);
        window.setVisible(true);
    }

    private void applyTheme(Theme.Mode mode) {
        settings.setTheme(mode.setting());
        Theme.apply(mode);
    }

    private void onClearHistory() {
        if (settings.getRecentFolders().isEmpty()) {
            showNotice("Historie složek je prázdná.");
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this, "Smazat historii složek, ve kterých se hledalo?",
                "Vymazat historii", JOptionPane.YES_NO_OPTION);
        if (answer == JOptionPane.YES_OPTION) {
            settings.forgetFolders();
            form.refreshHistory();
            showNotice("Historie složek je smazaná.");
        }
    }

    void showNotice(String message) {
        notice.show(message);
        notice.getParent().doLayout();
    }

    /** Something went wrong that nothing else caught: listed with the unread files and said in a notice. */
    /** What to run, on the event thread, whenever a search is about to start. */
    public void onSearchStarting(Runnable action) {
        searchStarting = action;
    }

    public void showFailure(Throwable failure) {
        String message = failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        errors.addElement(new ScanError("Aplikace", message));
        status.setErrors(errors.size());
        showNotice("Něco se pokazilo: " + message);
    }

    /** Types the query and runs it; for rendering the window in development. */
    @VisibleForTesting
    void debugSearch(String query) {
        form.setQuery(query);
        onSearch();
    }

    @VisibleForTesting
    void debugSelectFirst() {
        FileResult first = results.rowAt(0);
        if (first != null) {
            results.select(first);
        }
    }

    // ---------------------------------------------------------------- keys, drop, window state

    private void installKeys() {
        Ui.key(getRootPane(), "ESCAPE", "stop", () -> {
            if (form.isSearching()) {
                onSearch();
            }
        });
        Ui.key(getRootPane(), "F1", "help", () -> openHelp(null));
        Ui.key(getRootPane(), "F3", "next", () -> preview.step(1));
        Ui.key(getRootPane(), "shift F3", "previous", () -> preview.step(-1));
        Ui.key(getRootPane(), "ctrl P", "detach", this::detachPreview);
        Ui.key(getRootPane(), "ctrl L", "log", () -> {
            FileResult row = results.selected();
            if (row != null && suitsLog(row)) {
                openLog(row);
            }
        });
        Ui.key(getRootPane(), "ctrl F", "find", form::focusQuery);
        Ui.key(getRootPane(), "meta F", "find-mac", form::focusQuery);
        Ui.key(getRootPane(), "ENTER", "search", () -> {
            Component focus = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (!form.isSearching() && form.ownsFocus(focus)) {
                onSearch();
            }
        });
    }

    /** Folders dropped anywhere on the window fill the folder rows; a dropped file stands for its folder. */
    private void installDrop() {
        TransferHandler handler = new TransferHandler() {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean canImport(TransferSupport support) {
                return support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
            }

            @Override
            public boolean importData(TransferSupport support) {
                try {
                    Object data = support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    List<String> folders = new ArrayList<>();
                    if (data instanceof List) {
                        for (Object item : (List<?>) data) {
                            if (item instanceof File) {
                                File file = (File) item;
                                File folder = file.isDirectory() ? file : file.getParentFile();
                                if (folder != null && !folders.contains(folder.getAbsolutePath())) {
                                    folders.add(folder.getAbsolutePath());
                                }
                            }
                        }
                    }
                    if (folders.isEmpty()) {
                        return false;
                    }
                    form.setPaths(folders);
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }
        };
        setTransferHandler(handler);
        ((JComponent) getContentPane()).setTransferHandler(handler);
        results.table().setTransferHandler(handler);
    }

    private void restoreWindow() {
        Rectangle work = GraphicsEnvironment.isHeadless()
                ? new Rectangle(0, 0, 1280, 800)
                : GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        int width = (int) Math.max(720, Math.min(work.width, settings.getWindowWidth()));
        int height = (int) Math.max(560, Math.min(work.height, settings.getWindowHeight()));
        setSize(width, height);
        setLocationRelativeTo(null);
        if (settings.isWindowMaximized()) {
            setExtendedState(getExtendedState() | Frame.MAXIMIZED_BOTH);
        }
    }

    /** Always ends the application: a failure while storing state (a JAR on a lost network share) must not keep the window open. */
    private void onClose() {
        try {
            CancellationToken token = cancellation;
            if (token != null) {
                token.cancel();
            }
            form.capture();
            results.storeWidths();
            boolean maximized = (getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH;
            settings.setWindowMaximized(maximized);
            if (!maximized) {
                settings.setWindowWidth(getWidth());
                settings.setWindowHeight(getHeight());
            }
            settings.save();
            preview.shutdown();
        } finally {
            try {
                dispose();
            } finally {
                System.exit(0);
            }
        }
    }
}
