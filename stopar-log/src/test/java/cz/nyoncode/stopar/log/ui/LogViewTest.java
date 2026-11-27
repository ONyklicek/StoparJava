package cz.nyoncode.stopar.log.ui;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Entries as the reader selects and copies them. */
class LogViewTest {

    private static final String NL = System.lineSeparator();

    private static final List<String> LOG = Arrays.asList(
            "2026-11-20 14:03:01 INFO  start",
            "2026-11-20 14:03:22 ERROR uložení selhalo",
            "java.io.IOException: disk plny",
            "\tat cz.firma.Ulozeni.uloz(Ulozeni.java:42)",
            "2026-11-20 14:03:24 WARN  pomale");

    @Test
    @DisplayName("An entry is its first line and the lines that carry it on")
    void entryRows() {
        LogModel model = new LogModel();
        model.append(LOG);
        LogView view = new LogView(model);

        assertArrayEquals(new int[] {1, 3}, view.entryRows(2));
        assertArrayEquals(new int[] {0, 0}, view.entryRows(0));
        view.selectEntry(3);
        assertEquals(LOG.get(1) + NL + LOG.get(2) + NL + "    at cz.firma.Ulozeni.uloz(Ulozeni.java:42)" + NL,
                view.selectedText());
    }

    @Test
    @DisplayName("A folded entry is copied whole, with the lines folded away under it")
    void copiesFoldedEntryWhole() {
        LogModel model = new LogModel();
        model.append(LOG);
        model.setFolded(1, true);
        LogView view = new LogView(model);

        view.selectRow(1);
        assertEquals(3, view.selectedText().split(NL).length);
        view.selectEntry(2);
        assertEquals(LOG.get(4) + NL, view.selectedText(), "row 2 is the next entry once the error is folded");
        assertEquals(3, view.entryText(1).split(NL).length);
    }

    @Test
    @DisplayName("Left folds, right unfolds; down and up go from entry to entry")
    void arrowKeys() {
        LogModel model = new LogModel();
        model.append(LOG);
        LogView view = new LogView(model);

        view.selectRow(2);
        press(view, "LEFT");
        org.junit.jupiter.api.Assertions.assertTrue(model.isFolded(1), "folded from a line of its trace");
        assertEquals(3, model.visibleCount());
        assertEquals(1, view.selectedRow(), "the error line stays selected");
        press(view, "RIGHT");
        assertEquals(5, model.visibleCount());

        view.selectRow(0);
        press(view, "DOWN");
        assertEquals(3, view.selectedText().split(NL).length, "the error with its trace, whole");
        press(view, "DOWN");
        assertEquals(LOG.get(4) + NL, view.selectedText());
        press(view, "UP");
        assertEquals(LOG.get(1) + NL, view.selectedText().split(NL)[0] + NL);
        press(view, "shift UP");
        assertEquals(4, view.selectedText().split(NL).length, "Shift adds the entry above");
    }

    private static void press(LogView view, String stroke) {
        Object name = view.getInputMap(javax.swing.JComponent.WHEN_FOCUSED).get(javax.swing.KeyStroke.getKeyStroke(stroke));
        view.getActionMap().get(name).actionPerformed(new java.awt.event.ActionEvent(view, 0, stroke));
    }
}
