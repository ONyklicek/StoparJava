package cz.nyoncode.stopar.ui.dialog;

import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.query.QueryRow;
import cz.nyoncode.stopar.core.query.Relation;
import cz.nyoncode.stopar.core.query.Sentence;
import cz.nyoncode.stopar.core.query.Shapes;
import cz.nyoncode.stopar.core.query.Subject;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QueryBuildingTest {

    private static final List<Sentence> NO_ROWS = Collections.emptyList();

    @Test
    void theThreeBoxesFoldIntoTheStrongestRelation() {
        assertEquals(Relation.CONTAINS, QueryBuilding.mainRelation(false, false, false));
        assertEquals(Relation.WHOLE_WORD, QueryBuilding.mainRelation(true, false, false));
        assertEquals(Relation.STARTS_WITH, QueryBuilding.mainRelation(false, true, false));
        assertEquals(Relation.STARTS_WITH, QueryBuilding.mainRelation(true, true, false));
        assertEquals(Relation.ENDS_WITH, QueryBuilding.mainRelation(false, false, true));
        assertEquals(Relation.ENDS_WITH, QueryBuilding.mainRelation(true, false, true));
        assertEquals(Relation.EXACT, QueryBuilding.mainRelation(false, true, true));
        assertEquals(Relation.EXACT, QueryBuilding.mainRelation(true, true, true));
    }

    @Test
    void aBeginningOrAnEndLeavesNothingForTheWholeWordBox() {
        assertTrue(QueryBuilding.wholeWordAvailable(false, false));
        assertFalse(QueryBuilding.wholeWordAvailable(true, false));
        assertFalse(QueryBuilding.wholeWordAvailable(false, true));
        assertFalse(QueryBuilding.wholeWordAvailable(true, true));
    }

    @Test
    void anEmptyBuilderBuildsAnEmptyQuery() {
        Query query = QueryBuilding.build("   ", Relation.CONTAINS, true, "", NO_ROWS, Join.ALL);
        assertTrue(query.isEmpty());
        assertTrue(query.getRows().isEmpty());
        assertEquals(QueryBuilding.NOTHING_YET, QueryBuilding.description(query));
        assertFalse(QueryBuilding.usable(query));
    }

    @Test
    void theMainBoxIsTrimmedAndCarriesTheFoldedRelation() {
        Query query = QueryBuilding.build("  faktura ", Relation.STARTS_WITH, false, "", NO_ROWS, Join.ALL);
        assertEquals(1, query.getRows().size());
        Sentence sentence = query.getRows().get(0).getSentence();
        assertEquals(Subject.TEXT, sentence.getSubject());
        assertEquals(Relation.STARTS_WITH, sentence.getRelation());
        assertEquals("faktura", sentence.getValue());
        assertEquals("Najde text, který začíná na „faktura“.", QueryBuilding.description(query));
        assertEquals(QueryBuilding.SINGLE_PATTERN_NOTE, QueryBuilding.patternNote(query));
        assertTrue(QueryBuilding.usable(query));
    }

    @Test
    void theExclusionCountsOnlyWhenTickedAndFilled() {
        Query unticked = QueryBuilding.build("faktura", Relation.CONTAINS, false, "storno", NO_ROWS, Join.ALL);
        assertEquals(1, unticked.getRows().size());

        Query blank = QueryBuilding.build("faktura", Relation.CONTAINS, true, "  ", NO_ROWS, Join.ALL);
        assertEquals(1, blank.getRows().size());

        Query ticked = QueryBuilding.build("faktura", Relation.CONTAINS, true, " storno ", NO_ROWS, Join.ALL);
        assertEquals(2, ticked.getRows().size());
        QueryRow not = ticked.getRows().get(1);
        assertTrue(not.isNegated());
        assertEquals(Relation.NOT_CONTAINS, not.getSentence().getRelation());
        assertEquals("storno", not.getSentence().getValue());
        assertEquals(1, QueryBuilding.positives(ticked));
        assertEquals(QueryBuilding.SEPARATE_PATTERNS_NOTE, QueryBuilding.patternNote(ticked));
    }

    @Test
    void drawerRowsFollowInOrderAndUnfilledOnesAreLeftOut() {
        Sentence number = new Sentence(Subject.NUMBER, Relation.GREATER_THAN, "100000");
        Sentence unfinished = new Sentence(Subject.NUMBER, Relation.BETWEEN, "1");
        Sentence shape = new Sentence(Subject.SHAPE, Relation.ANY, "");
        shape.setShape(Shapes.BUILT_IN.get(0));
        Sentence noShape = new Sentence(Subject.SHAPE, Relation.ANY, "");

        Query query = QueryBuilding.build("faktura", Relation.CONTAINS, false, "",
                Arrays.asList(number, unfinished, shape, noShape), Join.ANY);

        assertEquals(3, query.getRows().size());
        assertEquals(Subject.NUMBER, query.getRows().get(1).getSentence().getSubject());
        assertEquals(Subject.SHAPE, query.getRows().get(2).getSentence().getSubject());
        assertEquals(Join.ANY, query.getJoin());
        assertEquals(3, QueryBuilding.positives(query));
        assertNull(query.singlePattern());
        assertEquals(3, QueryBuilding.patternText(query).split("\n").length);
    }

    @Test
    void theQueryDoesNotChangeWhenTheWindowEditsItsRowsAfterwards() {
        Sentence row = new Sentence(Subject.TEXT, Relation.CONTAINS, "smlouva");
        Query query = QueryBuilding.build("", Relation.CONTAINS, false, "", Collections.singletonList(row), Join.ALL);
        row.setValue("dodatek");
        assertEquals("smlouva", query.getRows().get(0).getSentence().getValue());
    }

    @Test
    void anExpressionThatDoesNotCompileIsTheProblemAndBlocksUsing() {
        Sentence broken = new Sentence(Subject.EXPRESSION, Relation.IS, "\\d{4");
        Query query = QueryBuilding.build("faktura", Relation.CONTAINS, false, "",
                Collections.singletonList(broken), Join.ALL);
        String problem = QueryBuilding.firstProblem(query);
        assertNotNull(problem);
        assertTrue(problem.startsWith("Neplatný regulární výraz"), problem);
        assertFalse(QueryBuilding.usable(query));

        Sentence fine = new Sentence(Subject.EXPRESSION, Relation.IS, "\\d{4}/\\d{1,3}");
        Query good = QueryBuilding.build("", Relation.CONTAINS, false, "", Collections.singletonList(fine), Join.ALL);
        assertNull(QueryBuilding.firstProblem(good));
        assertEquals("\\d{4}/\\d{1,3}", QueryBuilding.patternText(good));
    }

    @Test
    void theCaptionCountsInCzech() {
        assertEquals("NÁHLED — NIC", QueryBuilding.matchCaption(0));
        assertEquals("NÁHLED — 1 SHODA", QueryBuilding.matchCaption(1));
        assertEquals("NÁHLED — 2 SHODY", QueryBuilding.matchCaption(2));
        assertEquals("NÁHLED — 4 SHODY", QueryBuilding.matchCaption(4));
        assertEquals("NÁHLED — 5 SHOD", QueryBuilding.matchCaption(5));
        assertEquals("NÁHLED — 12 SHOD", QueryBuilding.matchCaption(12));
    }

    @Test
    void theJoinWordAndTheNotes() {
        assertEquals("A ZÁROVEŇ", QueryBuilding.joinWord(Join.ALL));
        assertEquals("NEBO", QueryBuilding.joinWord(Join.ANY));
        assertEquals("Náhled počítá s nastavením v hlavním okně: nerozlišuje velikost písmen, ignoruje háčky a čárky.",
                QueryBuilding.optionsNote(false, true));
        assertEquals("Náhled počítá s nastavením v hlavním okně: rozlišuje velikost písmen, háčky a čárky rozlišuje.",
                QueryBuilding.optionsNote(true, false));
        assertEquals("1. 3. 2026", QueryBuilding.hint(Subject.DATE, Relation.IS));
        assertEquals("100000", QueryBuilding.hint(Subject.NUMBER, Relation.BETWEEN));
        assertEquals("možnosti oddělte středníkem", QueryBuilding.hint(Subject.TEXT, Relation.ONE_OF));
        assertEquals("hledaný text", QueryBuilding.hint(Subject.TEXT, Relation.CONTAINS));
        assertEquals("například kdokoli@kdekoli.cz", QueryBuilding.note(Subject.SHAPE, Shapes.BUILT_IN.get(0)));
        assertEquals("", QueryBuilding.note(Subject.SHAPE, null));
        assertEquals("Píše se jako regulární výraz.", QueryBuilding.note(Subject.EXPRESSION, null));
        assertEquals("", QueryBuilding.note(Subject.NUMBER, null));
    }

    @Test
    void thePreviewMarksEachLineWithTheMainWindowSwitches() {
        Query query = QueryBuilding.build("faktura", Relation.CONTAINS, false, "", NO_ROWS, Join.ALL);

        QueryBuilding.Preview insensitive = QueryBuilding.preview(query, QueryBuilding.SAMPLE, false, true);
        assertEquals(5, insensitive.lines.size());
        assertEquals(1, insensitive.found);
        assertEquals(Collections.singletonList(new MatchSpan(0, 7)), insensitive.lines.get(0).marks);

        QueryBuilding.Preview sensitive = QueryBuilding.preview(query, QueryBuilding.SAMPLE, true, true);
        assertEquals(0, sensitive.found);

        Query diacritics = QueryBuilding.build("zakazka", Relation.CONTAINS, false, "", NO_ROWS, Join.ALL);
        assertEquals(1, QueryBuilding.preview(diacritics, QueryBuilding.SAMPLE, false, true).found);
        assertEquals(0, QueryBuilding.preview(diacritics, QueryBuilding.SAMPLE, false, false).found);
    }

    @Test
    void anExclusionRulesTheWholeLineOut() {
        Query query = QueryBuilding.build("Kč", Relation.CONTAINS, true, "storno", NO_ROWS, Join.ALL);
        QueryBuilding.Preview preview = QueryBuilding.preview(query, QueryBuilding.SAMPLE, false, true);
        assertEquals(1, preview.found);
        assertTrue(preview.lines.get(4).marks.isEmpty());
        assertFalse(preview.lines.get(2).marks.isEmpty());
    }
}
