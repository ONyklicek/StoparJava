package cz.nyoncode.stopar.core.help;

import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The help promises exactly the wildcards the matcher treats as wildcards. */
class HelpContentTest {

    @Test
    @DisplayName("The wildcard table and the matcher cannot drift apart")
    void wildcardTableMatchesTheMatcher() {
        Set<Character> listed = new HashSet<>();
        for (HelpContent.Row row : HelpContent.WILDCARDS) {
            assertEquals(1, row.term().length(), row.term());
            assertTrue(ExpressionMatcher.isWildcard(row.term().charAt(0)), row.term());
            assertFalse(row.meaning().isEmpty());
            listed.add(row.term().charAt(0));
        }
        for (char c = 0x20; c < 0x7F; c++) {
            assertEquals(listed.contains(c), ExpressionMatcher.isWildcard(c), String.valueOf(c));
        }
    }

    @Test
    @DisplayName("Every table of the help is filled in")
    void everyTableIsFilledIn() {
        assertFalse(HelpContent.REGEX_SYNTAX.isEmpty());
        assertFalse(HelpContent.REGEX_EXAMPLES.isEmpty());
        assertFalse(HelpContent.FORMATS.isEmpty());
        assertFalse(HelpContent.SHORTCUTS.isEmpty());
    }

    @Test
    @DisplayName("Every example expression in the help is one the search accepts")
    void everyExampleExpressionIsValid() {
        for (HelpContent.Row row : HelpContent.REGEX_EXAMPLES) {
            cz.nyoncode.stopar.core.search.SearchOptions options = new cz.nyoncode.stopar.core.search.SearchOptions();
            options.setQuery(row.term());
            options.setUseRegex(true);
            assertEquals(null, ExpressionMatcher.validate(options), row.term());
        }
    }
}
