package cz.nyoncode.stopar.ui.main;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.preview.SheetSlice;
import cz.nyoncode.stopar.core.preview.Surroundings;
import cz.nyoncode.stopar.core.settings.AppSettings;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.function.Consumer;

/**
 * The preview in a window of its own, reading much further around the match than the panel does —
 * "Zobrazit více textu" doubles the reach until the file, or the budget, runs out. It can hold on to
 * one file while the selection in the main window moves on.
 */
@NotThreadSafe
final class DetachedPreview extends JDialog {

    private static final long serialVersionUID = 1L;

    private static final int FIRST_REACH = 24;
    private static final int MAX_REACH = 768;

    private final transient PreviewController controller;
    private final PreviewPane pane;
    private final JCheckBox hold = Ui.check("Držet tento soubor", false);
    private final JButton more;
    private final JLabel reachNote = Ui.faint("");
    private final JCheckBox emptyColumns = Ui.check("Prázdné sloupce", true);

    private transient @Nullable FileResult file;
    private int occurrenceIndex;
    private int matchIndex;
    private int reach = FIRST_REACH;
    private int blocksShown = -1;
    private boolean asked;
    private transient @Nullable Surroundings around;
    private transient @Nullable SheetSlice slice;

    DetachedPreview(Window owner, AppSettings settings, PreviewController controller, Consumer<FileResult> open,
                    Consumer<String> copy) {
        super(owner, "Náhled – Stopař", ModalityType.MODELESS);
        this.controller = controller;
        setIconImages(Icons.applicationImages());
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(380, 300));
        setSize(620, 560);
        setLocationRelativeTo(owner);

        pane = new PreviewPane(13.5f, 0.25f, 14, 9, hold);
        pane.onStep(this::step);
        pane.onJump(index -> showOwn(index, 0));
        emptyColumns.setSelected(settings.isShowEmptyColumns());
        pane.setShowEmptyColumns(settings.isShowEmptyColumns());
        emptyColumns.addActionListener(e -> {
            settings.setShowEmptyColumns(emptyColumns.isSelected());
            settings.save();
            pane.setShowEmptyColumns(emptyColumns.isSelected());
            redraw();
        });

        more = Ui.button("Zobrazit více textu", null, e -> {
            if (reach < MAX_REACH) {
                reach *= 2;
                asked = true;
                controller.requestDetachedContext();
            }
        });
        JPanel reachBar = Card.clear(new BorderLayout(10, 0));
        JPanel reachLeft = Card.clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        reachLeft.add(more);
        reachLeft.add(reachNote);
        reachBar.add(reachLeft, BorderLayout.WEST);
        reachBar.add(emptyColumns, BorderLayout.EAST);

        JButton openFile = Ui.button("Otevřít soubor", null, e -> {
            FileResult current = file;
            if (current != null) {
                open.accept(current);
            }
        });
        JButton copyText = Ui.button("Kopírovat text", null, e -> {
            Occurrence occurrence = shownOccurrence();
            if (occurrence != null) {
                copy.accept(occurrence.text());
            }
        });
        JButton close = Ui.button("Zavřít", FlatButtonUI.PRIMARY, e -> dispose());
        JPanel footer = Card.clear(new BorderLayout());
        JPanel footerLeft = Card.clear(new FlowLayout(FlowLayout.LEFT, 8, 0));
        footerLeft.add(openFile);
        footerLeft.add(copyText);
        footer.add(footerLeft, BorderLayout.WEST);
        footer.add(close, BorderLayout.EAST);

        JPanel south = Card.clear(new BorderLayout(0, 10));
        south.add(reachBar, BorderLayout.NORTH);
        south.add(footer, BorderLayout.SOUTH);

        JPanel content = new JPanel(new BorderLayout(0, 10)) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(Theme.palette().surface);
                g.fillRect(0, 0, getWidth(), getHeight());
            }
        };
        content.setBorder(BorderFactory.createEmptyBorder(14, 16, 14, 16));
        content.add(pane, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);
        setContentPane(content);

        Ui.key(getRootPane(), "ESCAPE", "close", this::dispose);
        Ui.key(getRootPane(), "F3", "next", () -> step(1));
        Ui.key(getRootPane(), "shift F3", "previous", () -> step(-1));

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                controller.detach();
            }
        });
        ((JComponent) getContentPane()).revalidate();
    }

    int reach() {
        return reach;
    }

    @Nullable FileResult shownFile() {
        return file;
    }

    @Nullable Occurrence shownOccurrence() {
        FileResult current = file;
        if (current == null || current.nameOnly() || occurrenceIndex >= current.occurrences().size()) {
            return null;
        }
        return current.occurrences().get(occurrenceIndex);
    }

    /** The main window moved; ignored while "Držet tento soubor" is ticked. */
    void showFromMain(FileResult target, int occurrence, int match) {
        if (hold.isSelected() && file != null) {
            return;
        }
        showFile(target, occurrence, match);
    }

    private void showFile(FileResult target, int occurrence, int match) {
        boolean sameBlock = target == file && occurrence == occurrenceIndex;
        file = target;
        occurrenceIndex = occurrence;
        matchIndex = match;
        if (!sameBlock) {
            reach = FIRST_REACH;
            blocksShown = -1;
            asked = false;
            around = null;
            slice = null;
        }
        pane.showFile(target);
        redraw();
    }

    private void showOwn(int occurrence, int match) {
        FileResult current = file;
        if (current != null) {
            showFile(current, occurrence, match);
            controller.requestDetachedContext();
        }
    }

    /** Within this file only; the main window is where stepping rolls into other files. */
    private void step(int direction) {
        FileResult current = file;
        if (current == null || current.nameOnly() || current.occurrences().isEmpty()) {
            return;
        }
        int occurrence = occurrenceIndex;
        int match = matchIndex + direction;
        while (occurrence >= 0 && occurrence < current.occurrences().size()) {
            if (match >= 0 && match < current.occurrences().get(occurrence).count()) {
                showOwn(occurrence, match);
                return;
            }
            occurrence += direction;
            if (occurrence < 0 || occurrence >= current.occurrences().size()) {
                return;
            }
            match = direction > 0 ? 0 : current.occurrences().get(occurrence).count() - 1;
        }
    }

    /** Surroundings read by the controller; kept only when they belong to what is shown and are not narrower. */
    void offerSurroundings(FileResult target, Occurrence occurrence, @Nullable Surroundings value, @Nullable SheetSlice sheet) {
        if (target != file || occurrence != shownOccurrence()) {
            return;
        }
        int blocks = sheet != null ? sheet.lines().size() : value == null ? 0 : value.blocks();
        if (around != null || slice != null) {
            int previous = slice != null ? slice.lines().size() : around == null ? 0 : around.blocks();
            if (blocks < previous) {
                return;
            }
        }
        boolean grew = blocks > blocksShown;
        around = value;
        slice = sheet;
        redraw();
        boolean truncated = sheet != null ? sheet.truncated() : value != null && value.truncated();
        String what = sheet != null ? "list" : "text";
        more.setText(sheet != null ? "Zobrazit více řádků" : "Zobrazit více textu");
        if (!truncated) {
            reachNote.setText("Zobrazen celý " + what + " souboru.");
            more.setVisible(false);
        } else if ((asked && !grew) || reach >= MAX_REACH) {
            reachNote.setText("Zobrazena část souboru – víc se do náhledu nevejde, otevřete soubor.");
            more.setVisible(false);
        } else {
            reachNote.setText("Zobrazena část souboru.");
            more.setVisible(true);
        }
        blocksShown = Math.max(blocksShown, blocks);
        asked = false;
    }

    private void redraw() {
        FileResult current = file;
        if (current == null) {
            return;
        }
        if (current.nameOnly() || current.occurrences().isEmpty()) {
            String reason = current.unreadableReason();
            pane.showMessage(reason != null ? reason : "Shoda je v názvu souboru.", "Uvnitř souboru není co ukázat.");
            more.setVisible(false);
            reachNote.setText("");
            return;
        }
        pane.showMatch(current, occurrenceIndex, matchIndex,
                PreviewController.flatIndex(current, occurrenceIndex, matchIndex), around, slice);
        pane.scrollToMatch(slice != null);
        emptyColumns.setVisible(slice != null);
        Occurrence occurrence = shownOccurrence();
        if (around == null && slice == null && occurrence != null && occurrence.blockIndex() < 0) {
            reachNote.setText("Text pochází z hrubého prohledání, okolí z něj přečíst nejde.");
            more.setVisible(false);
        }
    }
}
