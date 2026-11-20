package cz.nyoncode.stopar.ui.log;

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
import static org.junit.jupiter.api.Assertions.assertNull;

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
}
