package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.query.Nodes.CharKind;
import cz.nyoncode.stopar.core.query.Nodes.KindNode;
import cz.nyoncode.stopar.core.query.Nodes.SequenceNode;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.Regexes;
import cz.nyoncode.stopar.core.search.SearchOptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDate;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from SentenceTests. A sentence is a way of putting nodes into the tree, so every case checks
 * the tree it built against real text.
 */
class SentenceTest {

    private static Sentence say(Subject subject, Relation relation, String value) {
        return new Sentence(subject, relation, value);
    }

    private static Sentence say(Subject subject, Relation relation, String value, String upper) {
        Sentence sentence = new Sentence(subject, relation, value);
        sentence.setUpper(upper);
        return sentence;
    }

    private static Sentence shaped(String name) {
        Sentence sentence = new Sentence(Subject.SHAPE, Relation.ANY, "");
        sentence.setShape(QueryTest.builtIn(name));
        return sentence;
    }

    private static List<String> found(Sentence sentence) {
        return found(sentence, "");
    }

    private static List<String> found(Sentence sentence, String text) {
        QueryNode node = sentence.build();
        return node == null ? java.util.Collections.<String>emptyList() : QueryNodeTest.found(node, text);
    }

    /** The whole line: find the shape, then run the comparison on what it captured. */
    private static boolean holds(Sentence sentence, String text) {
        QueryNode node = sentence.build();
        if (node == null) {
            return false;
        }
        ValueTest test = sentence.test();
        Matcher match = Pattern.compile(node.pattern(), Regexes.BASE_FLAGS).matcher(text);
        while (match.find()) {
            if (test == null || test.holds(match.group(test.group()))) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- text

    @ParameterizedTest
    @CsvSource({
            "CONTAINS, faktura, tady je faktura 2026, true",
            "STARTS_WITH, 2026, 2026/14 izolace, true",
            "STARTS_WITH, 2026, izolace 2026/14, false",
            "ENDS_WITH, .pdf, faktura.pdf, true",
            "EXACT, hotovo, hotovo, true",
            "EXACT, hotovo, 'hotovo, prevzato', false",
            "WHOLE_WORD, kod, ten kod tady, true",
            "WHOLE_WORD, kod, kodovani textu, false"
    })
    @DisplayName("Text says what it says")
    void textSaysWhatItSays(Relation relation, String value, String text, boolean expected) {
        assertEquals(expected, !found(say(Subject.TEXT, relation, value), text).isEmpty());
    }

    @Test
    @DisplayName("One of takes any of the options")
    void oneOfTakesAnyOfTheOptions() {
        assertEquals(java.util.Arrays.asList("vyztuz"),
                found(say(Subject.TEXT, Relation.ONE_OF, "beton;vyztuz;izolace"), "dodana vyztuz B500B"));
    }

    @Test
    @DisplayName("Not contains builds nothing on its own")
    void notContainsBuildsNothingOnItsOwn() {
        // It narrows the other rows; the query decides what to do with it.
        assertNull(say(Subject.TEXT, Relation.NOT_CONTAINS, "storno").build());
    }

    // ---------------------------------------------------------------- shapes

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "číslo zakázky|zakazka 2026/14 hotovo|2026/14",
            "IČO|ICO 27604977 Brno|27604977",
            "telefonní číslo|volejte 606 123 456 kdykoli|606 123 456",
            "e-mailová adresa|pis na rezac@example.cz prosim|rezac@example.cz",
            "PSČ|Brno 602 00 cesta|602 00",
            "webová adresa|koukni na www.priklad.cz dnes|www.priklad.cz",
            "čas|sraz v 14:30 pred domem|14:30"
    })
    @DisplayName("A form finds its own kind")
    void aFormFindsItsOwnKind(String shape, String text, String expected) {
        assertTrue(found(shaped(shape), text).contains(expected), () -> found(shaped(shape), text).toString());
    }

    @Test
    @DisplayName("A date is a subject of its own because it can be compared")
    void aDateIsASubjectOfItsOwn() {
        assertTrue(found(say(Subject.DATE, Relation.ANY, ""), "ze dne 3. 2. 2026 podpis").contains("3. 2. 2026"));
    }

    @Test
    @DisplayName("A form is not found inside a longer run of digits")
    void aFormIsNotFoundInsideALongerRunOfDigits() {
        assertTrue(found(shaped("IČO"), "cislo 1234567890 tady").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"celkem 12 480,50 Kc", "celkem 12 480,50 Kc"})
    @DisplayName("A number keeps its grouped thousands")
    void aNumberKeepsItsGroupedThousands(String text) {
        // There is one number, not one per trade: a total and a lap count are the same subject.
        String expected = text.substring(7, 16);
        assertTrue(found(say(Subject.NUMBER, Relation.ANY, ""), text).contains(expected));
    }

    @Test
    @DisplayName("Every form that ships finds its own example")
    void everyFormThatShipsFindsItsOwnExample() {
        for (Shape shape : Shapes.BUILT_IN) {
            List<String> found = found(shaped(shape.name()), "napred neco a pak " + shape.example() + " a dost");
            assertFalse(found.isEmpty(), shape.name() + " nenašlo vlastní příklad „" + shape.example() + "“");
        }
    }

    // ---------------------------------------------------------------- comparison

    @ParameterizedTest
    @CsvSource({
            "GREATER_THAN, 100000, celkem 112 400 Kc, true",
            "GREATER_THAN, 100000, celkem 88 900 Kc, false",
            "LESS_THAN, 100000, celkem 88 900 Kc, true",
            "IS, '12480,50', 'celkem 12 480,50 Kc', true"
    })
    @DisplayName("A number can be compared")
    void aNumberCanBeCompared(Relation relation, String value, String text, boolean expected) {
        assertEquals(expected, holds(say(Subject.NUMBER, relation, value), text));
    }

    @Test
    @DisplayName("A number between two others")
    void aNumberBetweenTwoOthers() {
        assertTrue(holds(say(Subject.NUMBER, Relation.BETWEEN, "50000", "120000"), "celkem 112 400 Kc"));
        assertFalse(holds(say(Subject.NUMBER, Relation.BETWEEN, "50000", "100000"), "celkem 112 400 Kc"));
    }

    @ParameterizedTest
    @CsvSource({
            "GREATER_THAN, 1.3.2026, ze dne 5. 4. 2026, true",
            "GREATER_THAN, 1.3.2026, ze dne 3. 2. 2026, false",
            "LESS_THAN, 1.3.2026, ze dne 3. 2. 2026, true"
    })
    @DisplayName("A date can be compared")
    void aDateCanBeCompared(Relation relation, String value, String text, boolean expected) {
        assertEquals(expected, holds(say(Subject.DATE, relation, value), text));
    }

    @Test
    @DisplayName("A line with several numbers answers if any of them fits")
    void aLineWithSeveralNumbersAnswersIfAnyFits() {
        assertTrue(holds(say(Subject.NUMBER, Relation.GREATER_THAN, "100000"), "zaloha 20 000, celkem 112 400"));
    }

    @Test
    @DisplayName("A value that cannot be read simply does not hold")
    void aValueThatCannotBeReadDoesNotHold() {
        assertNull(ValueTest.number("nic"));
        assertNull(ValueTest.date("32.13.2026"));
        assertNull(ValueTest.date("30.2.2026"));
        assertFalse(holds(say(Subject.NUMBER, Relation.GREATER_THAN, "nesmysl"), "celkem 112 400"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"12 480,50|12480.5", "12 480,50|12480.5", "12480.5|12480.5", "-7|-7"})
    @DisplayName("Numbers are read the way documents write them")
    void numbersAreReadTheWayDocumentsWriteThem(String text, double expected) {
        assertEquals(Double.valueOf(expected), ValueTest.number(text));
    }

    @ParameterizedTest
    @ValueSource(strings = {"3. 2. 2026", "3.2.2026", "03.02.2026", "3.2.26", "2026-02-03"})
    @DisplayName("Dates are read the way documents write them")
    void datesAreReadTheWayDocumentsWriteThem(String text) {
        assertEquals(LocalDate.of(2026, 2, 3), ValueTest.date(text));
    }

    // ---------------------------------------------------------------- menus stay honest

    @Test
    @DisplayName("Every subject offers relations and the first one fits")
    void everySubjectOffersRelations() {
        for (Subject subject : Subject.values()) {
            assertFalse(Sentence.relationsFor(subject).isEmpty());
            assertTrue(Sentence.fits(subject, Sentence.defaultFor(subject)));
        }
    }

    @Test
    @DisplayName("A relation that belongs to another subject is turned down")
    void aRelationOfAnotherSubjectIsTurnedDown() {
        assertFalse(Sentence.fits(Subject.TEXT, Relation.GREATER_THAN));
        assertFalse(Sentence.fits(Subject.NUMBER, Relation.STARTS_WITH));
        assertFalse(Sentence.fits(Subject.SHAPE, Relation.BETWEEN));
    }

    @Test
    @DisplayName("Every filled sentence builds an expression the engine accepts")
    void everyFilledSentenceBuildsAValidExpression() {
        for (Subject subject : Subject.values()) {
            for (RelationOption option : Sentence.relationsFor(subject)) {
                Sentence sentence = say(subject, option.relation(), "2026", "3000");
                if (subject == Subject.SHAPE) {
                    sentence.setShape(Shapes.BUILT_IN.get(0));
                }
                QueryNode node = sentence.build();
                if (node == null) {
                    continue;
                }
                SearchOptions options = new SearchOptions();
                options.setQuery(node.pattern());
                options.setUseRegex(true);
                assertNull(ExpressionMatcher.validate(options), subject + " " + option.relation());
                assertFalse(sentence.describe().isEmpty());
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"NUMBER, obsahuje číslo větší než 100000", "DATE, obsahuje datum větší než 100000"})
    @DisplayName("The subject is declined for the sentence")
    void theSubjectIsDeclinedForTheSentence(Subject subject, String expected) {
        // "obsahuje částka" is the sort of Czech that reads as a bug rather than as a program.
        assertEquals(expected, say(subject, Relation.GREATER_THAN, "100000").describe());
    }

    @Test
    @DisplayName("A form says its own name")
    void aFormSaysItsOwnName() {
        assertEquals("obsahuje e-mailová adresa", shaped("e-mailová adresa").describe());
    }

    // ---------------------------------------------------------------- staying a sentence

    @Test
    @DisplayName("A sentence recognises the subtree it built")
    void aSentenceRecognisesTheSubtreeItBuilt() {
        Sentence sentence = say(Subject.TEXT, Relation.STARTS_WITH, "2026");
        assertTrue(sentence.stillDescribes(sentence.build()));
    }

    @Test
    @DisplayName("A sentence lets go once the subtree is edited")
    void aSentenceLetsGoOnceTheSubtreeIsEdited() {
        Sentence sentence = say(Subject.TEXT, Relation.STARTS_WITH, "2026");
        QueryNode built = sentence.build();

        assertNotNull(built);
        ((SequenceNode) built).getParts().add(new KindNode(CharKind.DIGIT));

        assertFalse(sentence.stillDescribes(built));
    }

    @Test
    @DisplayName("A sentence does not recognise somebody else's subtree")
    void aSentenceDoesNotRecogniseSomebodyElsesSubtree() {
        assertFalse(say(Subject.TEXT, Relation.CONTAINS, "faktura")
                .stillDescribes(say(Subject.TEXT, Relation.EXACT, "faktura").build()));
    }

    @Test
    @DisplayName("An unfinished sentence builds nothing")
    void anUnfinishedSentenceBuildsNothing() {
        assertNull(say(Subject.TEXT, Relation.CONTAINS, "   ").build());
        assertNull(say(Subject.NUMBER, Relation.BETWEEN, "10").build());
        assertNotNull(say(Subject.NUMBER, Relation.ANY, "").build());

        // A form with no form chosen is not finished either.
        assertNull(new Sentence(Subject.SHAPE, Relation.ANY, "").build());
        assertTrue(found(new Sentence(Subject.SHAPE, Relation.ANY, "")).isEmpty());
    }

    @Test
    @DisplayName("A copy is a sentence of its own")
    void aCopyIsASentenceOfItsOwn() {
        Sentence original = say(Subject.NUMBER, Relation.BETWEEN, "1", "2");
        Sentence copy = original.copy();
        copy.setValue("5");

        assertEquals("1", original.getValue());
        assertEquals("2", copy.getUpper());
    }
}
