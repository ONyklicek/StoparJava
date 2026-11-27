package cz.nyoncode.stopar.log.ui;

import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.text.LogLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the reader holds: levels that carry over to a stack trace, filters, and a line still being written. */
class LogModelTest {

    private static final List<String> LOG = Arrays.asList(
            "2026-11-20 14:03:01 INFO  start",
            "2026-11-20 14:03:22 ERROR uložení selhalo",
            "java.io.IOException: disk plny",
            "\tat cz.firma.Ulozeni.uloz(Ulozeni.java:42)",
            "2026-11-20 14:03:23 bez urovne",
            "2026-11-20 14:03:24 WARN  pomale");

    @Test
    @DisplayName("A stack trace belongs to its error; a new stamp ends the entry")
    void levelsCarryOver() {
        LogModel model = new LogModel();
        model.append(LOG);

        assertEquals(LogLevel.INFO, model.level(0));
        assertEquals(LogLevel.ERROR, model.level(2));
        assertEquals(LogLevel.ERROR, model.level(3));
        assertNull(model.level(4));
        assertEquals(1, model.count(LogLevel.ERROR), "counted once, where the entry starts");
        assertEquals("    at cz.firma.Ulozeni.uloz(Ulozeni.java:42)", model.line(3), "tab laid out");
    }

    @Test
    @DisplayName("Only errors: the error with its trace; only matching: the lines with the search")
    void filters() {
        LogModel model = new LogModel();
        model.append(LOG);
        model.setShownLevels(EnumSet.of(LogLevel.ERROR));
        assertEquals(3, model.visibleCount());
        assertEquals(1, model.lineAt(0));

        model.setShownLevels(EnumSet.allOf(LogLevel.class));
        SearchOptions options = new SearchOptions();
        options.setQuery("ulozeni");
        model.setSearch(new ExpressionMatcher(options, false), true);
        assertEquals(2, model.visibleCount(), "diacritics ignored: uložení and Ulozeni");
        assertEquals(2, model.matchingCount());
    }

    @Test
    @DisplayName("A line still being written is replaced, not doubled, when it is finished")
    void partialLine() {
        LogModel model = new LogModel();
        model.append(LOG.subList(0, 1));
        model.appendPartial("2026-11-20 14:03:22 ERR");
        assertEquals(2, model.size());
        model.dropPartial();
        model.append(Collections.singletonList("2026-11-20 14:03:22 ERROR hotovo"));
        assertEquals(2, model.size());
        assertEquals("2026-11-20 14:03:22 ERROR hotovo", model.line(1));
        assertEquals(1, model.count(LogLevel.ERROR));
        assertEquals(2, model.number(1));
    }

    @Test
    @DisplayName("An error folds down to its first line; its trace still counts for the search")
    void folding() {
        LogModel model = new LogModel();
        model.append(LOG);
        assertTrue(model.foldable(1), "the error has its trace below it");
        assertFalse(model.foldable(0), "a one-line entry has nothing to fold");
        assertFalse(model.foldable(2), "a trace line is not where its entry starts");
        assertEquals(1, model.headOf(3));
        assertEquals(2, model.foldedLines(1));

        assertTrue(model.setFolded(3, true), "folding from any line of the entry");
        assertTrue(model.isFolded(1));
        assertEquals(4, model.visibleCount());
        assertEquals(-1, model.exactRowOf(2));
        assertEquals(2, model.exactRowOf(4));

        SearchOptions options = new SearchOptions();
        options.setQuery("Ulozeni.java");
        model.setSearch(new ExpressionMatcher(options, false), false);
        assertEquals(1, model.matchingCount(), "a hit folded away is still counted");
        assertEquals(3, model.nextMatch(0, 1), "and still found");
        model.setSearch(new ExpressionMatcher(options, false), true);
        assertEquals(1, model.visibleCount(), "only matching lines: folding steps aside");
        model.setSearch(null, false);

        model.setFolded(1, false);
        assertEquals(6, model.visibleCount());
    }

    @Test
    @DisplayName("Folding everything also folds entries still to come, and survives the oldest lines going")
    void foldEverything() {
        LogModel model = new LogModel();
        model.append(LOG.subList(0, 3));
        model.setAllFolded(true);
        assertEquals(2, model.visibleCount());
        model.append(LOG.subList(3, 6));
        assertEquals(4, model.visibleCount(), "the trace line that came later is folded too");
        assertEquals(2, model.foldedLines(1));

        model.appendPartial("\tat cz.firma.Dalsi");
        assertEquals(4, model.visibleCount(), "a trace line still being written is folded too");
        model.appendPartial("2026-11-20 14:03:25 ERROR dalsi");
        assertEquals(5, model.visibleCount());
        model.dropPartial();
        model.append(Arrays.asList("2026-11-20 14:03:25 ERROR dalsi", "\tat cz.firma.Dalsi.x(Dalsi.java:1)"));
        assertTrue(model.isFolded(6));
        assertEquals(1, model.foldedLines(6));
        assertEquals(0, model.foldedLines(5), "the trace line still being written was taken back from its entry");
        assertEquals(5, model.visibleCount());

        model.setAllFolded(false);
        assertEquals(8, model.visibleCount());
    }
}
