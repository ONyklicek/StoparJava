package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.Hit;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.Chars;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ported from MatcherTests: the single expression built from a typed query. */
class ExpressionMatcherTest {

    private static ExpressionMatcher build(String query) {
        return build(query, false, true, false, false, false);
    }

    private static ExpressionMatcher build(String query, boolean nameMask, boolean diacritics,
                                           boolean caseSensitive, boolean wholeWord, boolean regex) {
        SearchOptions options = new SearchOptions();
        options.setQuery(query);
        options.setIgnoreDiacritics(diacritics);
        options.setCaseSensitive(caseSensitive);
        options.setWholeWord(wholeWord);
        options.setUseRegex(regex);
        return new ExpressionMatcher(options, nameMask);
    }

    private static ExpressionMatcher mask(String query) {
        return build(query, true, true, false, false, false);
    }

    private static ExpressionMatcher wholeWord(String query) {
        return build(query, false, true, false, true, false);
    }

    private static ExpressionMatcher regex(String query) {
        return build(query, false, true, false, false, true);
    }

    private static MatchSpan single(List<MatchSpan> spans) {
        assertEquals(1, spans.size(), () -> "expected one match, got " + spans);
        return spans.get(0);
    }

    private static String cut(String text, MatchSpan span) {
        return text.substring(span.start(), span.end());
    }

    @ParameterizedTest
    @ValueSource(chars = {'￾', '￿', '﷐', '\uD800', '\uDC00'})
    @DisplayName("Survives the code points a binary file decodes to")
    void survivesTheCodePointsABinaryFileDecodesTo(char rubbish) {
        // Two bytes FE FF anywhere at an even offset in a .ppt or a .msg become U+FFFE, and a lone
        // surrogate is what half of a UTF-16 pair becomes. Neither may take the file out of the search.
        String text = "Zákazka " + rubbish + " 4471";
        MatchSpan span = single(build("Zakazka").matches(text));

        assertEquals("Zákazka", cut(text, span));
    }

    @Test
    @DisplayName("Finds an amount typed with an ordinary space")
    void findsAnAmountTypedWithAnOrdinarySpace() {
        // A spreadsheet groups thousands with U+00A0. Nobody types that.
        String text = "celkem 12 480,50 Kč";
        MatchSpan span = single(build("12 480,50").matches(text));

        assertEquals("12 480,50", cut(text, span));
    }

    @Test
    @DisplayName("An expression that runs away says so instead of finding nothing")
    void anExpressionThatRunsAwaySaysSo() {
        // (a+)+$ was the classic, but Java 9+ memoises plain greedy group loops and answers it at
        // once. A backreference switches that memo off, so this one still backtracks exponentially
        // on every JDK and has to be stopped by the five-second clock.
        ExpressionMatcher matcher = build("(a+)+\\1?$", false, false, false, false, true);

        assertThrows(QueryTooSlowException.class, () -> matcher.matches(Searches.repeat('a', 44) + "!"));
    }

    @Test
    @DisplayName("Finds text ignoring diacritics")
    void findsTextIgnoringDiacritics() {
        assertEquals(1, build("Zakazka").matches("Zákazka číslo 4471").size());
    }

    /**
     * The reason folding carries an index map: stripping diacritics is not length preserving, so
     * without it the highlight would sit a character or two off the actual match.
     */
    @Test
    @DisplayName("Reports the position in the original text, not the folded one")
    void reportsPositionInTheOriginalText() {
        String text = "Řezáč našel Zákazku dnes";
        assertEquals("Zákazku", cut(text, single(build("Zakazku").matches(text))));
    }

    @Test
    @DisplayName("Folding off means the accents have to match")
    void foldingOffMeansTheAccentsHaveToMatch() {
        assertTrue(build("Zakazka", false, false, false, false, false).matches("Zákazka").isEmpty());
        assertEquals(1, build("Zákazka", false, false, false, false, false).matches("Zákazka").size());
    }

    @Test
    @DisplayName("Case sensitivity changes the outcome")
    void caseSensitivityChangesTheOutcome() {
        assertTrue(build("zákazka", false, false, true, false, false).matches("Zákazka").isEmpty());
        assertEquals(1, build("Zákazka", false, false, true, false, false).matches("Zákazka").size());
    }

    @Test
    @DisplayName("Whole word rejects a longer word")
    void wholeWordRejectsALongerWord() {
        assertEquals(1, wholeWord("kod").matches("ten kód tady").size());
        assertTrue(wholeWord("kod").matches("kódování").isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
            "faktura*2026*.pdf, faktura-2026-0042.pdf, true",
            "faktura*2026*.pdf, faktura-2025-0042.pdf, false",
            "faktura*2026*.pdf, kopie faktura-2026-0042.pdf, false",
            "smlouva.???x, smlouva.docx, true",
            "smlouva.???x, smlouva.doc, false"
    })
    @DisplayName("A mask with both ends written out is the whole name")
    void aMaskWithBothEndsWrittenOutIsTheWholeName(String mask, String name, boolean expected) {
        assertEquals(expected, mask(mask).isMatch(name));
    }

    /**
     * Only the end that was written out is an anchor. Somebody who types faktura* means the names
     * that start with it.
     */
    @ParameterizedTest
    @CsvSource({
            "faktura*, faktura-2026.pdf, true",
            "faktura*, kopie-faktura-2026.pdf, false",
            "*.pdf, faktura-2026.pdf, true",
            "*.pdf, faktura-2026.pdf.txt, false"
    })
    @DisplayName("One end of a mask anchors and the other does not")
    void oneEndOfAMaskAnchorsAndTheOtherDoesNot(String mask, String name, boolean expected) {
        assertEquals(expected, mask(mask).isMatch(name));
    }

    /** The reported fault: *AM018116* marked the whole of the name, so the preview told nothing. */
    @ParameterizedTest
    @ValueSource(strings = {"*AM018116*", "%AM018116%", "**AM018116**", "AM018116"})
    @DisplayName("A wildcard on the edge marks the text and not the line")
    void aWildcardOnTheEdgeMarksTheTextAndNotTheLine(String query) {
        String name = "Nabidka AM018116 revize.pdf";
        assertEquals("AM018116", cut(name, single(mask(query).matches(name))));
    }

    /** A star in the content is what a person means by it, not the character itself. */
    @ParameterizedTest
    @ValueSource(strings = {"faktura*2026", "faktura%2026", "*faktura*2026*"})
    @DisplayName("Wildcards work inside a document too")
    void wildcardsWorkInsideADocumentToo(String query) {
        assertTrue(build(query).isMatch("Vystavena faktura č. 14/2026 na jméno"));
    }

    @Test
    @DisplayName("A mask is not anchored to a block of text")
    void aMaskIsNotAnchoredToABlockOfText() {
        assertTrue(build("faktura*2026.pdf").isMatch("příloha faktura 14/2026.pdf byla odeslána"));
    }

    @Test
    @DisplayName("A wildcard takes as little as it can")
    void aWildcardTakesAsLittleAsItCan() {
        String text = "faktura 1/2026 a faktura 2/2026";
        assertEquals("faktura 1/2026", cut(text, build("faktura*2026").matches(text).get(0)));
    }

    @Test
    @DisplayName("A wildcard does not run on to the next line")
    void aWildcardDoesNotRunOnToTheNextLine() {
        assertFalse(build("faktura*2026").isMatch("faktura\r\nč. 14/2026"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"*", "%%"})
    @DisplayName("A query of nothing but wildcards still finds the line")
    void aQueryOfNothingButWildcardsStillFindsTheLine(String query) {
        assertTrue(build(query).isMatch("faktura 14/2026"));
    }

    @Test
    @DisplayName("Wildcards keep out of a regular expression")
    void wildcardsKeepOutOfARegularExpression() {
        // There * is repetition and % is an ordinary character.
        assertTrue(regex("ab*c").isMatch("ac"));
        assertFalse(regex("ab*c").isMatch("a-c"));
        assertTrue(regex("21 %").isMatch("sazba 21 % z ceny"));
        assertFalse(regex("21 %").isMatch("21 kusů"));
    }

    @Test
    @DisplayName("A mask is folded and bounded like any other query")
    void aMaskIsFoldedAndBoundedLikeAnyOtherQuery() {
        assertTrue(build("zakazka*2026").isMatch("Zakázka č. 4471/2026"));
        assertTrue(wholeWord("smlouv?").isMatch("nová smlouva zde"));
        assertFalse(wholeWord("smlouv?").isMatch("podle smlouvami zde"));
    }

    @Test
    @DisplayName("An invalid expression is reported before the search runs")
    void invalidExpressionIsReportedBeforeTheSearchRuns() {
        SearchOptions broken = new SearchOptions();
        broken.setQuery("[");
        broken.setUseRegex(true);
        assertNotNull(ExpressionMatcher.validate(broken));

        SearchOptions fine = new SearchOptions();
        fine.setQuery("\\d{4}");
        fine.setUseRegex(true);
        assertNull(ExpressionMatcher.validate(fine));

        assertNotNull(ExpressionMatcher.validate(new SearchOptions()));
    }

    /** A pattern that can match nothing would otherwise never advance the scan. */
    @Test
    @DisplayName("Zero-length matches do not loop")
    void zeroLengthMatchesDoNotLoop() {
        for (MatchSpan span : regex(".*").matches("krátký text")) {
            assertTrue(span.length() > 0);
        }
    }

    @Test
    @DisplayName("Fold maps every position back to the original")
    void foldMapsEveryPositionBackToTheOriginal() {
        String original = "Příliš žluťoučký kůň";
        Folding folding = Folding.fold(original);

        assertEquals("Prilis zlutoucky kun", folding.text());
        assertEquals(folding.text().length() + 1, folding.map().length);
        assertEquals(original.length(), folding.map()[folding.map().length - 1]);
    }

    @Test
    @DisplayName("Letters that do not decompose are folded from the table")
    void lettersThatDoNotDecomposeAreFoldedFromTheTable() {
        assertEquals("Lodz", Folding.fold("Łódz").text());
        assertEquals("strasse", Folding.fold("straße").text());
    }

    @Test
    @DisplayName("The preview keeps the highlight on the match")
    void previewKeepsTheHighlightOnTheMatch() {
        String text = "Nějaký delší text, ve kterém se skrývá Zákazka 4471 a pokračuje dál a dál a dál.";
        MatchSpan span = single(build("Zakazka").matches(text));
        Hit hit = Hit.build("Řádek 1", text, span);

        assertEquals("Zákazka", hit.preview().substring(hit.previewMatchStart(),
                hit.previewMatchStart() + hit.previewMatchLength()));
        assertTrue(hit.previewMarked().contains("«Zákazka»"));
    }

    @ParameterizedTest
    @ValueSource(chars = {'￾', '￿', '﷐', '﷯'})
    @DisplayName("Noncharacters are recognised")
    void noncharactersAreRecognised(char c) {
        assertTrue(Chars.isNoncharacter(c));
        assertFalse(Chars.isNoncharacter('Z'));
    }
}
