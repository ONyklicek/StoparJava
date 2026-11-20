package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.search.TermList;
import cz.nyoncode.stopar.core.util.Plural;
import cz.nyoncode.stopar.ui.component.Card;
import cz.nyoncode.stopar.ui.theme.FlatButtonUI;
import cz.nyoncode.stopar.ui.theme.Fonts;
import cz.nyoncode.stopar.ui.theme.Icons;
import cz.nyoncode.stopar.ui.theme.Theme;
import cz.nyoncode.stopar.ui.util.Ui;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.WindowConstants;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * The terms as one block of text, one per line: typed, pasted from an e-mail or a spreadsheet, or
 * read from a file. Easier than a hundred little boxes when the list came from somebody else.
 */
public final class TermListDialog {

    static final String INTRO = "Jeden hledaný výraz nebo název souboru na řádek. Seznam sem můžete napsat, vložit "
            + "(třeba sloupec z Excelu) nebo načíst ze souboru TXT či CSV. Prázdné řádky a opakování se vynechají.";

    final JDialog dialog;
    final JTextArea text = new JTextArea();
    private final JLabel count = Ui.muted("");
    private @Nullable List<String> result;

    /**
     * Opens the dialog over the owner and waits.
     *
     * @return the terms to search for, in order; null when cancelled. Empty means "no terms".
     */
    public static @Nullable List<String> open(@Nullable Window owner, List<String> current) {
        TermListDialog editor = new TermListDialog(owner, current);
        editor.dialog.setVisible(true);
        return editor.result;
    }

    TermListDialog(@Nullable Window owner, List<String> current) {
        dialog = new JDialog(owner, "Seznam hledaných výrazů", Dialog.ModalityType.DOCUMENT_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setIconImages(Icons.applicationImages());

        RichText intro = RichText.plain(INTRO, Fonts.ui(13f), () -> Theme.palette().muted);
        intro.setBorder(BorderFactory.createEmptyBorder(14, 18, 12, 18));

        text.setFont(Fonts.mono(13f));
        text.setLineWrap(false);
        text.setText(String.join("\n", current));
        text.setCaretPosition(text.getDocument().getLength());
        text.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        text.getAccessibleContext().setAccessibleName("Seznam hledaných výrazů");
        Ui.onChange(text, this::updateCount);

        JScrollPane scroller = new JScrollPane(text);
        scroller.setBorder(BorderFactory.createEmptyBorder());
        scroller.getVerticalScrollBar().setUnitIncrement(18);
        Card frame = new Card(new BorderLayout(), 2, 10);
        frame.add(scroller, BorderLayout.CENTER);
        JPanel framePad = Card.clear(new BorderLayout());
        framePad.setBorder(BorderFactory.createEmptyBorder(0, 18, 0, 18));
        framePad.add(frame, BorderLayout.CENTER);

        JButton load = Ui.button("Načíst ze souboru…", null, e -> load());
        load.setToolTipText("Přidá výrazy ze souboru TXT (jeden na řádek) nebo CSV (první sloupec)");
        JButton clear = Ui.button("Vymazat", null, e -> {
            text.setText("");
            text.requestFocusInWindow();
        });
        JPanel tools = Card.clear(new FlowLayout(FlowLayout.LEFT, 0, 0));
        tools.add(load);
        tools.add(Box.createHorizontalStrut(7));
        tools.add(clear);
        tools.add(Box.createHorizontalStrut(14));
        tools.add(count);

        JButton cancel = Ui.button("Zrušit", null, e -> dialog.dispose());
        JButton use = Ui.button("Použít", FlatButtonUI.PRIMARY, e -> {
            result = terms();
            dialog.dispose();
        });
        JPanel buttons = Card.clear(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.add(cancel);
        buttons.add(Box.createHorizontalStrut(8));
        buttons.add(use);

        JPanel south = Card.clear(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(12, 18, 14, 18));
        south.add(tools, BorderLayout.WEST);
        south.add(buttons, BorderLayout.EAST);

        Surface root = new Surface(new BorderLayout(), p -> p.window);
        root.add(intro, BorderLayout.NORTH);
        root.add(framePad, BorderLayout.CENTER);
        root.add(south, BorderLayout.SOUTH);
        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(null);

        Ui.key(dialog.getRootPane(), "ESCAPE", "cancel", dialog::dispose);
        Ui.key(dialog.getRootPane(), "ctrl ENTER", "use", use::doClick);
        Ui.key(dialog.getRootPane(), "meta ENTER", "use-mac", use::doClick);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                text.requestFocusInWindow();
            }
        });

        updateCount();
        dialog.setSize(620, 520);
        dialog.setMinimumSize(new Dimension(460, 340));
        dialog.setLocationRelativeTo(owner);
    }

    /** What is written, as the list the search gets: tabs from a spreadsheet keep the first column. */
    List<String> terms() {
        String written = text.getText();
        return TermList.parse(written.replace('\t', ';'), written.indexOf('\t') >= 0);
    }

    private void updateCount() {
        int n = terms().size();
        count.setText(n == 0 ? "" : Plural.count(n, "výraz", "výrazy", "výrazů"));
    }

    private void load() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Načíst seznam hledaných výrazů");
        chooser.setFileFilter(new FileNameExtensionFilter("Seznam (*.txt, *.csv)", "txt", "csv"));
        if (chooser.showOpenDialog(dialog) != JFileChooser.APPROVE_OPTION || chooser.getSelectedFile() == null) {
            return;
        }
        File file = chooser.getSelectedFile();
        try {
            List<String> read = TermList.read(file.toPath());
            String before = text.getText();
            StringBuilder added = new StringBuilder(before);
            if (!before.isEmpty() && !before.endsWith("\n")) {
                added.append('\n');
            }
            added.append(String.join("\n", read));
            text.setText(added.toString());
        } catch (IOException | RuntimeException e) {
            count.setText("Soubor " + file.getName() + " se nepodařilo načíst.");
        }
    }
}
