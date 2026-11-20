package cz.nyoncode.stopar.ui.main;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.preview.SheetSlice;
import cz.nyoncode.stopar.core.preview.SourceSlice;
import cz.nyoncode.stopar.core.preview.Surroundings;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.component.Elide;
import cz.nyoncode.stopar.ui.component.OccurrenceMap;
import cz.nyoncode.stopar.ui.component.PassageView;
import cz.nyoncode.stopar.ui.component.SheetView;
import cz.nyoncode.stopar.ui.component.SourceView;
import cz.nyoncode.stopar.ui.component.WrapLayout;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Palette;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * What one match looks like in its file: the passage or the spreadsheet rows, the map of all matches,
 * the counter with ‹ ›, and a chip for every block that matched. Used by the panel beside the results
 * and, wider, by the detached window; the host decides what is shown and reacts to the arrows.
 */
@NotThreadSafe
final class PreviewPane extends JPanel {

    private static final long serialVersionUID = 1L;

    private static final String PASSAGE = "passage";
    private static final String SHEET = "sheet";
    private static final String MESSAGE = "message";
    private static final String SOURCE = "source";

    private final JLabel fileName = Ui.heading("", 14f);
    private final JLabel folder = new Ui.ThemedLabel("", () -> Theme.palette().faint);
    private final JLabel counter = new Ui.ThemedLabel("", () -> Theme.palette().text);
    private final JPanel nav = Card.clear(new BorderLayout(6, 0));
    private final OccurrenceMap map;
    private final PassageView passage;
    private final SheetView sheet = new SheetView();
    private final SourceView source;
    private final JScrollPane sourceScroll;
    private final JScrollPane scroll;
    private final JPanel bodyCards = Card.clear(new CardLayout());
    private final JLabel messageTitle = Ui.heading("", 13.5f);
    private final JLabel messageNote = Ui.muted("");
    private final JPanel jumps = Card.clear(new WrapLayout(FlowLayout.LEFT, 6, 4));
    private final int visibleColumns;
    private transient IntConsumer onStep = direction -> {
    };
    private transient IntConsumer onJump = index -> {
    };
    private boolean showEmptyColumns = true;
    private boolean sourceShown;
    private String folderText = "";

    PreviewPane(float fontSize, float lineSpacing, int visibleColumns, int mapWidth, @Nullable JComponent headerExtra) {
        super(new BorderLayout(0, 8));
        setOpaque(false);
        this.visibleColumns = visibleColumns;
        map = new OccurrenceMap(mapWidth);
        passage = new PassageView(fontSize, lineSpacing);
        source = new SourceView(Math.max(11.5f, fontSize - 1f));

        folder.setFont(Fonts.mono(11f));
        counter.setFont(Fonts.mono(12f));

        JPanel header = Card.clear(null);
        header.setLayout(new javax.swing.BoxLayout(header, javax.swing.BoxLayout.Y_AXIS));
        header.add(fileName);
        header.add(folder);
        JPanel top = Card.clear(new BorderLayout());
        top.add(header, BorderLayout.CENTER);
        if (headerExtra != null) {
            top.add(headerExtra, BorderLayout.EAST);
        }

        JButton previous = Ui.button("‹", null, e -> onStep.accept(-1));
        previous.setToolTipText("Předchozí výskyt (Shift+F3)");
        previous.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 10));
        JButton next = Ui.button("›", null, e -> onStep.accept(1));
        next.setToolTipText("Další výskyt (F3)");
        next.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 10));
        JPanel arrows = Card.clear(new FlowLayout(FlowLayout.LEFT, 6, 0));
        arrows.add(previous);
        arrows.add(counter);
        arrows.add(next);
        nav.add(arrows, BorderLayout.WEST);
        nav.add(Ui.faint("F3"), BorderLayout.EAST);
        nav.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));

        JPanel north = Card.clear(new BorderLayout(0, 6));
        north.add(top, BorderLayout.NORTH);
        north.add(nav, BorderLayout.SOUTH);

        // The passage is the view of its scroll pane directly: only then does it wrap to the width.
        scroll = new JScrollPane(passage, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
        scroll.getViewport().setBackground(Theme.palette().surface);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        Theme.onChange(() -> {
            scroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
            scroll.getViewport().setBackground(Theme.palette().surface);
        });

        JPanel sheetHolder = Card.clear(new BorderLayout());
        JScrollPane sheetScroll = new JScrollPane(sheet);
        sheetScroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
        sheetScroll.getViewport().setBackground(Theme.palette().surface);
        Theme.onChange(() -> {
            sheetScroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
            sheetScroll.getViewport().setBackground(Theme.palette().surface);
        });
        sheetHolder.add(sheetScroll, BorderLayout.CENTER);

        sourceScroll = new JScrollPane(source, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        sourceScroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
        sourceScroll.getViewport().setBackground(Theme.palette().surface);
        sourceScroll.getVerticalScrollBar().setUnitIncrement(16);
        sourceScroll.getHorizontalScrollBar().setUnitIncrement(16);
        Theme.onChange(() -> {
            sourceScroll.setBorder(BorderFactory.createLineBorder(Theme.palette().border));
            sourceScroll.getViewport().setBackground(Theme.palette().surface);
        });

        JPanel message = Card.clear(null);
        message.setLayout(new javax.swing.BoxLayout(message, javax.swing.BoxLayout.Y_AXIS));
        message.setBorder(BorderFactory.createEmptyBorder(24, 4, 0, 4));
        message.add(messageTitle);
        message.add(javax.swing.Box.createVerticalStrut(6));
        message.add(messageNote);

        bodyCards.add(scroll, PASSAGE);
        bodyCards.add(sheetHolder, SHEET);
        bodyCards.add(message, MESSAGE);
        bodyCards.add(sourceScroll, SOURCE);

        JPanel body = Card.clear(new BorderLayout(6, 0));
        body.add(map, BorderLayout.WEST);
        body.add(bodyCards, BorderLayout.CENTER);

        add(north, BorderLayout.NORTH);
        add(body, BorderLayout.CENTER);
        add(jumps, BorderLayout.SOUTH);

        passage.setMinimumSize(new Dimension(100, 100));
        showMessage("Vyberte soubor v tabulce", "Šipkami se pohybujete po řádcích, F3 skáče na další výskyt.");
    }

    void onStep(IntConsumer action) {
        this.onStep = action;
    }

    void onJump(IntConsumer action) {
        this.onJump = action;
    }

    void setShowEmptyColumns(boolean value) {
        showEmptyColumns = value;
    }

    /** No file, or a file whose match is not in its text: a title and a note instead of a passage. */
    void showMessage(String title, String note) {
        messageTitle.setText(title);
        messageNote.setText(note);
        nav.setVisible(false);
        map.show(new double[0], -1);
        jumps.removeAll();
        jumps.setVisible(false);
        ((CardLayout) bodyCards.getLayout()).show(bodyCards, MESSAGE);
        revalidate();
        repaint();
    }

    void showFile(@Nullable FileResult file) {
        fileName.setText(file == null ? "" : Ui.plain(file.fileName()));
        fileName.setToolTipText(file == null ? null : file.fullPath());
        folderText = file == null ? "" : file.folder();
        folder.setToolTipText(file == null ? null : file.folder());
        elideFolder();
    }

    @Override
    public void doLayout() {
        super.doLayout();
        elideFolder();
    }

    private void elideFolder() {
        int width = Math.max(40, folder.getParent() == null ? 200 : folder.getParent().getWidth());
        String shown = Elide.path(folderText, folder.getFontMetrics(folder.getFont()), width);
        if (!shown.equals(folder.getText())) {
            folder.setText(shown);
        }
    }

    /** One match of a file: counters, map, chips, and the passage or the slice. */
    void showMatch(FileResult file, int occurrenceIndex, int matchIndex, int flatIndex,
                   @Nullable Surroundings around, @Nullable SheetSlice slice) {
        List<Occurrence> occurrences = file.occurrences();
        Occurrence current = occurrences.get(occurrenceIndex);
        sourceShown = false;
        int total = file.keptMatches();
        String text = "Výskyt " + (flatIndex + 1) + " z " + total;
        if (file.hitCount() > total) {
            text += " (z " + file.hitCount() + ")";
        }
        counter.setText(text);
        nav.setVisible(true);
        map.show(positions(file), flatIndex);

        jumps.removeAll();
        if (occurrences.size() > 1) {
            for (int i = 0; i < occurrences.size(); i++) {
                int index = i;
                JButton chip = Ui.button(Ui.plain(occurrences.get(i).caption()), FlatButtonUI.CHIP, e -> onJump.accept(index));
                chip.setFont(Fonts.mono(11f));
                jumps.add(chip);
            }
        }
        jumps.setVisible(occurrences.size() > 1);

        SourceSlice lines = around == null ? null : around.source();
        if (slice != null) {
            sheet.show(slice, visibleColumns, showEmptyColumns);
            ((CardLayout) bodyCards.getLayout()).show(bodyCards, SHEET);
        } else if (lines != null) {
            sourceShown = true;
            source.show(lines, lines.reformatted() ? 0 : matchIndex);
            ((CardLayout) bodyCards.getLayout()).show(bodyCards, SOURCE);
        } else {
            passage.show(current, matchIndex, around);
            ((CardLayout) bodyCards.getLayout()).show(bodyCards, PASSAGE);
        }
        revalidate();
        repaint();
    }

    /** Scrolls the passage so the current match sits a third of the way down, or the sheet to the match. */
    void scrollToMatch(boolean sheetShown) {
        SwingUtilities.invokeLater(() -> {
            if (sheetShown) {
                Rectangle cell = sheet.matchCorner();
                if (cell != null) {
                    sheet.scrollRectToVisible(new Rectangle(cell.x, Math.max(0, cell.y - 40), cell.width, cell.height + 80));
                }
                return;
            }
            if (sourceShown) {
                Rectangle line = source.currentBounds();
                if (line != null) {
                    int height = sourceScroll.getViewport().getHeight();
                    int width = sourceScroll.getViewport().getWidth();
                    int y = Math.max(0, Math.min(line.y - height / 3, source.getHeight() - height));
                    int x = line.x + line.width > width ? Math.max(0, line.x - width / 3) : 0;
                    sourceScroll.getViewport().setViewPosition(new java.awt.Point(x, Math.max(0, y)));
                }
                return;
            }
            Rectangle at = passage.currentBounds();
            int viewport = scroll.getViewport().getHeight();
            int y = at == null ? 0 : Math.max(0, at.y - viewport / 3);
            scroll.getViewport().setViewPosition(new java.awt.Point(0, Math.min(y,
                    Math.max(0, passage.getHeight() - viewport))));
        });
    }

    /** Where each match sits in the kept text, weighted by each block's share of it. */
    static double[] positions(FileResult file) {
        double total = 0;
        for (Occurrence occurrence : file.occurrences()) {
            total += occurrence.text().length();
        }
        if (total <= 0) {
            total = 1;
        }
        double[] positions = new double[file.keptMatches()];
        int index = 0;
        double consumed = 0;
        for (Occurrence occurrence : file.occurrences()) {
            for (MatchSpan span : occurrence.matches()) {
                if (index < positions.length) {
                    positions[index++] = Math.max(0, Math.min(1, (consumed + span.start()) / total));
                }
            }
            consumed += Math.max(1, occurrence.text().length());
        }
        return positions;
    }

    @Override
    protected void paintComponent(Graphics g) {
        // transparent: the card behind it paints the surface
    }
}
