package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.query.Nodes.CharKind;
import cz.nyoncode.stopar.core.query.Nodes.KindNode;
import cz.nyoncode.stopar.core.query.Nodes.RepeatKind;
import cz.nyoncode.stopar.core.query.Nodes.RepeatNode;
import cz.nyoncode.stopar.core.query.Nodes.SequenceNode;
import cz.nyoncode.stopar.core.query.Nodes.TextNode;
import cz.nyoncode.stopar.core.search.SearchOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from QueryTests: rows, how they go together, and the comparisons a single expression could
 * never do.
 */
class QueryTest {

    static QueryRow row(Subject subject, Relation relation, String value) {
        return row(subject, relation, value, "");
    }

    static QueryRow row(Subject subject, Relation relation, String value, String upper) {
        Sentence sentence = new Sentence(subject, relation, value);
        sentence.setUpper(upper);
        return QueryRow.from(sentence);
    }

    static Shape builtIn(String name) {
        return Objects.requireNonNull(Shapes.named(Shapes.BUILT_IN, name), name);
    }

    static QueryRow shaped(String name) {
        Sentence sentence = new Sentence(Subject.SHAPE, Relation.ANY, "");
        sentence.setShape(builtIn(name));
        return QueryRow.from(sentence);
    }

    static Query ask(Join join, QueryRow... rows) {
        Query query = new Query();
        query.setJoin(join);
        query.getRows().addAll(Arrays.asList(rows));
        return query;
    }

    private static List<String> found(Query query, String text) {
        SearchOptions options = new SearchOptions();
        options.setIgnoreDiacritics(true);
        List<String> found = new ArrayList<>();
        for (MatchSpan span : new QueryMatcher(query, options).matches(text)) {
            found.add(text.substring(span.start(), span.end()));
        }
        return found;
    }

    // ---------------------------------------------------------------- all of them

    @Test
    @DisplayName("All wants every row, and that is the whole point")
    void allWantsEveryRow() {
        // Two different places in one line at once: an expression finds one place.
        Query query = ask(Join.ALL,
                row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                row(Subject.NUMBER, Relation.GREATER_THAN, "100000"));

        assertFalse(found(query, "faktura 2026/14, celkem 112 400 Kc").isEmpty());
        assertTrue(found(query, "faktura 2026/14, celkem 88 900 Kc").isEmpty());
        assertTrue(found(query, "objednavka, celkem 112 400 Kc").isEmpty());
    }

    @Test
    @DisplayName("All highlights every row that found something")
    void allHighlightsEveryRowThatFoundSomething() {
        Query query = ask(Join.ALL, row(Subject.TEXT, Relation.CONTAINS, "faktura"), shaped("číslo zakázky"));

        assertEquals(Arrays.asList("faktura", "2026/14"), found(query, "faktura 2026/14 hotovo"));
    }

    @Test
    @DisplayName("Any is enough with one")
    void anyIsEnoughWithOne() {
        Query query = ask(Join.ANY,
                row(Subject.TEXT, Relation.STARTS_WITH, "2026"),
                row(Subject.TEXT, Relation.CONTAINS, "izolace"));

        assertFalse(found(query, "2026/14 beton").isEmpty());
        assertFalse(found(query, "dodana izolace").isEmpty());
        assertTrue(found(query, "beton C20/25").isEmpty());
    }

    // ---------------------------------------------------------------- not

    @Test
    @DisplayName("A forbidden row rules the text out whatever the join is")
    void aForbiddenRowRulesTheTextOut() {
        Query query = ask(Join.ALL,
                row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                row(Subject.TEXT, Relation.NOT_CONTAINS, "storno"));

        // The highlight stays on the word somebody was looking for.
        assertEquals(Arrays.asList("faktura"), found(query, "tady je faktura 2026"));
        assertTrue(found(query, "faktura 2026 storno").isEmpty());
    }

    @Test
    @DisplayName("A forbidden row on its own finds nothing rather than everything")
    void aForbiddenRowOnItsOwnFindsNothing() {
        Query query = ask(Join.ALL, row(Subject.TEXT, Relation.NOT_CONTAINS, "storno"));
        assertTrue(found(query, "cokoli jineho").isEmpty());
        assertTrue(new QueryMatcher(query, new SearchOptions()).isEmpty());
    }

    @Test
    @DisplayName("An empty query finds nothing")
    void anEmptyQueryFindsNothing() {
        assertTrue(found(ask(Join.ALL), "cokoli").isEmpty());
        assertTrue(found(ask(Join.ALL, row(Subject.TEXT, Relation.CONTAINS, "  ")), "cokoli").isEmpty());
        assertTrue(ask(Join.ALL, row(Subject.TEXT, Relation.CONTAINS, "  ")).isEmpty());
    }

    // ---------------------------------------------------------------- values

    @Test
    @DisplayName("A row whose shape matches but whose value does not is not a hit")
    void aRowWhoseValueDoesNotHoldIsNotAHit() {
        Query query = ask(Join.ALL, row(Subject.NUMBER, Relation.GREATER_THAN, "100000"));

        assertTrue(found(query, "celkem 88 900 Kc").isEmpty());
        assertEquals(Arrays.asList("112 400"), found(query, "celkem 112 400 Kc"));
    }

    @Test
    @DisplayName("A line with several values answers on the one that fits")
    void aLineWithSeveralValuesAnswersOnTheOneThatFits() {
        assertEquals(Arrays.asList("112 400"),
                found(ask(Join.ALL, row(Subject.NUMBER, Relation.GREATER_THAN, "100000")), "zaloha 20 000, celkem 112 400"));
    }

    @Test
    @DisplayName("Dates compare as dates and not as text")
    void datesCompareAsDates() {
        Query query = ask(Join.ALL, row(Subject.DATE, Relation.GREATER_THAN, "1.3.2026"));

        assertFalse(found(query, "ze dne 5. 4. 2026").isEmpty());
        assertTrue(found(query, "ze dne 3. 2. 2026").isEmpty());
    }

    @Test
    @DisplayName("Three rows at once hold together")
    void threeRowsAtOnceHoldTogether() {
        Query query = ask(Join.ALL,
                row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                row(Subject.NUMBER, Relation.BETWEEN, "50000", "200000"),
                row(Subject.TEXT, Relation.NOT_CONTAINS, "storno"));

        assertFalse(found(query, "faktura c. 12 za 112 400 Kc").isEmpty());
        assertTrue(found(query, "faktura c. 12 za 112 400 Kc storno").isEmpty());
        assertTrue(found(query, "faktura c. 12 za 12 400 Kc").isEmpty());
    }

    // ---------------------------------------------------------------- diacritics still fold

    @Test
    @DisplayName("The rows fold diacritics the way the search does")
    void theRowsFoldDiacritics() {
        assertFalse(found(ask(Join.ALL, row(Subject.TEXT, Relation.CONTAINS, "zakazka")), "Zákazka 4471").isEmpty());
    }

    // ---------------------------------------------------------------- reading back

    @Test
    @DisplayName("The query reads back as one sentence")
    void theQueryReadsBackAsOneSentence() {
        assertEquals("Najde text, který obsahuje „faktura“ a zároveň obsahuje číslo větší než 100000 "
                        + "a zároveň neobsahuje „storno“.",
                ask(Join.ALL,
                        row(Subject.TEXT, Relation.CONTAINS, "faktura"),
                        row(Subject.NUMBER, Relation.GREATER_THAN, "100000"),
                        row(Subject.TEXT, Relation.NOT_CONTAINS, "storno")).describe());
    }

    @Test
    @DisplayName("Any reads back as or")
    void anyReadsBackAsOr() {
        assertEquals("Najde text, který obsahuje „beton“ nebo obsahuje „izolace“.",
                ask(Join.ANY,
                        row(Subject.TEXT, Relation.CONTAINS, "beton"),
                        row(Subject.TEXT, Relation.CONTAINS, "izolace")).describe());
    }

    @Test
    @DisplayName("An empty query reads back as nothing")
    void anEmptyQueryReadsBackAsNothing() {
        assertEquals("", ask(Join.ALL).describe());
    }

    // ---------------------------------------------------------------- the single-expression form

    @Test
    @DisplayName("One plain row still has an expression of its own")
    void onePlainRowStillHasAnExpression() {
        assertEquals("faktura", ask(Join.ALL, row(Subject.TEXT, Relation.CONTAINS, "faktura")).singlePattern());
    }

    @Test
    @DisplayName("Anything more than that says so rather than pretending")
    void anythingMoreHasNoSinglePattern() {
        // A comparison and a negation have no single-expression form.
        assertNull(ask(Join.ALL,
                row(Subject.TEXT, Relation.CONTAINS, "a"),
                row(Subject.TEXT, Relation.CONTAINS, "b")).singlePattern());
        assertNull(ask(Join.ALL, row(Subject.NUMBER, Relation.GREATER_THAN, "100")).singlePattern());
        assertNull(ask(Join.ALL, row(Subject.TEXT, Relation.NOT_CONTAINS, "x")).singlePattern());
    }

    // ---------------------------------------------------------------- opening a row up

    @Test
    @DisplayName("A row reads as a sentence until somebody edits its nodes")
    void aRowReadsAsASentenceUntilEdited() {
        QueryRow row = row(Subject.TEXT, Relation.STARTS_WITH, "2026");
        assertTrue(row.readsAsSentence());
        assertEquals("začíná na „2026“", row.describe());

        ((SequenceNode) Objects.requireNonNull(row.getNode())).getParts().add(new KindNode(CharKind.DIGIT));

        assertFalse(row.readsAsSentence());
        assertTrue(row.describe().contains("číslice"), row.describe());
    }

    @Test
    @DisplayName("An edited row is still searched for")
    void anEditedRowIsStillSearchedFor() {
        QueryRow row = row(Subject.TEXT, Relation.CONTAINS, "faktura");
        ((TextNode) Objects.requireNonNull(row.getNode())).setText("objednavka");

        assertFalse(row.readsAsSentence());
        assertEquals(Arrays.asList("objednavka"), found(ask(Join.ALL, row), "nova objednavka 2026"));
    }

    @Test
    @DisplayName("A row built by hand out of nodes works like any other")
    void aRowBuiltByHandWorksLikeAnyOther() {
        QueryRow row = new QueryRow();
        row.setNode(new RepeatNode(new KindNode(CharKind.DIGIT), RepeatKind.EXACTLY, 4, 3));

        assertFalse(row.readsAsSentence());
        assertEquals(Arrays.asList("2026"), found(ask(Join.ALL, row), "rok 2026"));
    }
}
