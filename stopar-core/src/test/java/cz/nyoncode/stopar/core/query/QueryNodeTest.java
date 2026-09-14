package cz.nyoncode.stopar.core.query;

import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.query.Nodes.AnchorKind;
import cz.nyoncode.stopar.core.query.Nodes.AnchorNode;
import cz.nyoncode.stopar.core.query.Nodes.BackreferenceNode;
import cz.nyoncode.stopar.core.query.Nodes.CharKind;
import cz.nyoncode.stopar.core.query.Nodes.CharsNode;
import cz.nyoncode.stopar.core.query.Nodes.ChoiceNode;
import cz.nyoncode.stopar.core.query.Nodes.GroupNode;
import cz.nyoncode.stopar.core.query.Nodes.KindNode;
import cz.nyoncode.stopar.core.query.Nodes.LookNode;
import cz.nyoncode.stopar.core.query.Nodes.RawNode;
import cz.nyoncode.stopar.core.query.Nodes.RepeatKind;
import cz.nyoncode.stopar.core.query.Nodes.RepeatNode;
import cz.nyoncode.stopar.core.query.Nodes.SequenceNode;
import cz.nyoncode.stopar.core.query.Nodes.TextNode;
import cz.nyoncode.stopar.core.search.ExpressionMatcher;
import cz.nyoncode.stopar.core.search.Regexes;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from QueryNodeTests. Every case checks what the expression finds in real text rather than
 * what the expression looks like — the string is an implementation detail and the behaviour is not.
 */
class QueryNodeTest {

    static List<String> found(QueryNode node, String text) {
        String pattern = node.pattern();
        List<String> found = new ArrayList<>();
        if (pattern.isEmpty()) {
            return found;
        }
        SearchOptions options = new SearchOptions();
        options.setQuery(pattern);
        options.setUseRegex(true);
        options.setIgnoreDiacritics(false);
        for (MatchSpan span : new ExpressionMatcher(options).matches(text)) {
            found.add(text.substring(span.start(), span.end()));
        }
        return found;
    }

    private static List<String> list(String... values) {
        return Arrays.asList(values);
    }

    private static TextNode text(String text) {
        return new TextNode(text);
    }

    private static KindNode kind(CharKind kind) {
        return new KindNode(kind);
    }

    private static RepeatNode repeat(QueryNode inner, RepeatKind kind, int minimum, int maximum) {
        return new RepeatNode(inner, kind, minimum, maximum);
    }

    private static RepeatNode digits(RepeatKind kind, int minimum) {
        return repeat(kind(CharKind.DIGIT), kind, minimum, 3);
    }

    private static ChoiceNode choice(QueryNode... options) {
        return new ChoiceNode(Arrays.asList(options));
    }

    // ---------------------------------------------------------------- leaves

    @Test
    @DisplayName("Text is taken exactly as typed")
    void textIsTakenExactlyAsTyped() {
        // Characters that mean something in an expression have to mean nothing here.
        assertEquals(list("cena (2026)"), found(text("cena (2026)"), "tady je cena (2026) a dost"));
    }

    static Stream<Arguments> kinds() {
        return Stream.of(
                Arguments.of(CharKind.DIGIT, "a1b2", list("1", "2")),
                Arguments.of(CharKind.LETTER, "a1b2", list("a", "b")),
                Arguments.of(CharKind.WHITESPACE, "a b", list(" ")),
                Arguments.of(CharKind.NOT_DIGIT, "1a", list("a")));
    }

    @ParameterizedTest
    @MethodSource("kinds")
    @DisplayName("A kind of character matches that kind")
    void aKindOfCharacterMatchesThatKind(CharKind kind, String text, List<String> expected) {
        assertEquals(expected, found(kind(kind), text));
    }

    @Test
    @DisplayName("A set of characters matches one of them")
    void aSetOfCharactersMatchesOneOfThem() {
        assertEquals(list("b", "c"), found(new CharsNode("bc", false), "abcd"));
    }

    @Test
    @DisplayName("A negated set matches anything else")
    void aNegatedSetMatchesAnythingElse() {
        assertEquals(list("a", "d"), found(new CharsNode("bc", true), "abcd"));
    }

    @Test
    @DisplayName("A set keeps the hyphen as a range")
    void aSetKeepsTheHyphenAsARange() {
        // "0-9" typed into the box is somebody asking for a range, not for three characters.
        assertEquals(list("4", "7"), found(new CharsNode("0-9", false), "a4b7"));
    }

    @Test
    @DisplayName("A set survives the characters that would break it")
    void aSetSurvivesTheCharactersThatWouldBreakIt() {
        assertEquals(list("]", "^"), found(new CharsNode("]^\\", false), "a]b^c"));
        // Java also reads [ and && inside a class.
        assertEquals(list("[", "&", "&"), found(new CharsNode("[&&", false), "a[b&&c"));
    }

    @Test
    @DisplayName("A start anchor holds its place")
    void anAnchorHoldsItsPlace() {
        SequenceNode node = new SequenceNode(new AnchorNode(AnchorKind.START), text("2026"));
        assertEquals(list("2026"), found(node, "2026 rok"));
        assertEquals(list(), found(node, "rok 2026"));
    }

    @Test
    @DisplayName("An end anchor holds the end")
    void anEndAnchorHoldsTheEnd() {
        assertEquals(list(".pdf"), found(new SequenceNode(text(".pdf"), new AnchorNode(AnchorKind.END)), "faktura.pdf"));
    }

    // ---------------------------------------------------------------- branches

    @Test
    @DisplayName("A sequence is one thing after another")
    void aSequenceIsOneThingAfterAnother() {
        SequenceNode node = new SequenceNode(
                digits(RepeatKind.EXACTLY, 4),
                text("/"),
                repeat(kind(CharKind.DIGIT), RepeatKind.BETWEEN, 1, 3));
        assertEquals(list("2026/14"), found(node, "zakazka 2026/14 hotovo"));
    }

    @Test
    @DisplayName("A choice takes whichever is there")
    void aChoiceTakesWhicheverIsThere() {
        assertEquals(list("výztuž"), found(choice(text("beton"), text("výztuž"), text("izolace")), "dodána výztuž B500B"));
    }

    @Test
    @DisplayName("A choice does not swallow what stands beside it")
    void aChoiceDoesNotSwallowWhatStandsBesideIt() {
        // Alternation binds loosest: without brackets "ab|cd" plus "!" reads as "ab" or "cd!".
        SequenceNode node = new SequenceNode(choice(text("ab"), text("cd")), text("!"));

        assertEquals(list("cd!"), found(node, "cd!"));
        assertEquals(list(), found(node, "cd?"));
    }

    static Stream<Arguments> repetitions() {
        return Stream.of(
                Arguments.of(RepeatKind.OPTIONAL, "ac", list("ac")),
                Arguments.of(RepeatKind.ZERO_OR_MORE, "abbbc", list("abbbc")),
                Arguments.of(RepeatKind.ONE_OR_MORE, "ac", list()),
                Arguments.of(RepeatKind.EXACTLY, "abbc", list("abbc")));
    }

    @ParameterizedTest
    @MethodSource("repetitions")
    @DisplayName("Repetition counts")
    void repetitionCounts(RepeatKind kind, String text, List<String> expected) {
        assertEquals(expected, found(new SequenceNode(text("a"), repeat(text("b"), kind, 2, 2), text("c")), text));
    }

    @Test
    @DisplayName("Repetition wraps what is longer than one token")
    void repetitionWrapsWhatIsLongerThanOneToken() {
        // Without the brackets the quantifier would apply to the last letter only.
        assertEquals(list("abab"), found(repeat(text("ab"), RepeatKind.EXACTLY, 2, 3), "xababy"));
    }

    @Test
    @DisplayName("Repetition can be asked to take as little as possible")
    void repetitionCanBeAskedToTakeAsLittleAsPossible() {
        SequenceNode greedy = new SequenceNode(text("<"), repeat(kind(CharKind.ANY), RepeatKind.ONE_OR_MORE, 1, 3), text(">"));
        RepeatNode shortest = repeat(kind(CharKind.ANY), RepeatKind.ONE_OR_MORE, 1, 3);
        shortest.setShortest(true);
        SequenceNode lazy = new SequenceNode(text("<"), shortest, text(">"));

        assertEquals(list("<a><b>"), found(greedy, "<a><b>"));
        assertEquals(list("<a>", "<b>"), found(lazy, "<a><b>"));
    }

    // ---------------------------------------------------------------- groups and lookaround

    @Test
    @DisplayName("A named group keeps the value for later")
    void aNamedGroupKeepsTheValueForLater() {
        GroupNode node = new GroupNode(digits(RepeatKind.ONE_OR_MORE, 1), "castka");

        Matcher match = Pattern.compile(node.pattern(), Regexes.BASE_FLAGS).matcher("celkem 12480 Kc");

        assertTrue(match.find());
        assertEquals("12480", match.group("castka"));
    }

    static Stream<Arguments> looks() {
        return Stream.of(
                Arguments.of(false, false, "faktura 2026", list("faktura")),
                Arguments.of(false, false, "faktura x", list()),
                Arguments.of(false, true, "faktura x", list("faktura")),
                Arguments.of(false, true, "faktura 2026", list()));
    }

    @ParameterizedTest
    @MethodSource("looks")
    @DisplayName("A look-ahead tests what follows without taking it")
    void aLookAheadTestsWhatFollowsWithoutTakingIt(boolean behind, boolean negative, String text, List<String> expected) {
        LookNode look = new LookNode(new SequenceNode(text(" "), digits(RepeatKind.EXACTLY, 4)), behind, negative);
        assertEquals(expected, found(new SequenceNode(text("faktura"), look), text));
    }

    @Test
    @DisplayName("A look-behind tests what came before")
    void aLookBehindTestsWhatCameBefore() {
        SequenceNode node = new SequenceNode(new LookNode(text("č. "), true, false), digits(RepeatKind.ONE_OR_MORE, 1));

        assertEquals(list("120"), found(node, "faktura č. 120"));
        assertEquals(list(), found(node, "faktura 120"));
    }

    @Test
    @DisplayName("The same text can be asked for twice")
    void theSameTextCanBeAskedForTwice() {
        SequenceNode node = new SequenceNode(
                new GroupNode(digits(RepeatKind.EXACTLY, 4), "rok"),
                text("-"),
                new BackreferenceNode("rok"));

        assertEquals(list("2026-2026"), found(node, "obdobi 2026-2026 konec"));
        assertEquals(list(), found(node, "obdobi 2026-2027 konec"));
    }

    // ---------------------------------------------------------------- the escape hatch

    @Test
    @DisplayName("A hand-written piece goes in as it is")
    void aHandWrittenPieceGoesInAsItIs() {
        // This is what makes the set complete: a construction with no button still fits.
        assertEquals(list("aaa"), found(new RawNode("a{3}"), "xaaay"));
    }

    @Test
    @DisplayName("A hand-written piece composes with the rest")
    void aHandWrittenPieceComposesWithTheRest() {
        assertEquals(list("č.120"), found(new SequenceNode(text("č."), new RawNode("\\d{3}")), "faktura č.120"));
    }

    @Test
    @DisplayName("A hand-written piece is bracketed before it is repeated")
    void aHandWrittenPieceIsBracketedBeforeItIsRepeated() {
        assertEquals(list("ababab"), found(repeat(new RawNode("ab"), RepeatKind.EXACTLY, 3, 3), "xababab"));
    }

    // ---------------------------------------------------------------- reading back

    @Test
    @DisplayName("The tree reads back as a sentence")
    void theTreeReadsBackAsASentence() {
        SequenceNode node = new SequenceNode(
                new AnchorNode(AnchorKind.WORD_BOUNDARY),
                digits(RepeatKind.EXACTLY, 4),
                text("/"),
                repeat(kind(CharKind.DIGIT), RepeatKind.BETWEEN, 1, 3));

        assertEquals("okraj slova, pak číslice (4×), pak text „/“, pak číslice (1× až 3×)", node.describe());
    }

    @Test
    @DisplayName("A choice reads back as one")
    void aChoiceReadsBackAsOne() {
        assertEquals("buď text „beton“, nebo text „výztuž“", choice(text("beton"), text("výztuž")).describe());
    }

    @Test
    @DisplayName("A look reads back as a condition")
    void aLookReadsBackAsACondition() {
        assertEquals("za tím nesmí následovat text „storno“", new LookNode(text("storno"), false, true).describe());
    }

    @Test
    @DisplayName("A named group says what it remembers")
    void aNamedGroupSaysWhatItRemembers() {
        assertEquals("číslice (jednou i vícekrát) — zapamatovat jako „castka“",
                new GroupNode(digits(RepeatKind.ONE_OR_MORE, 1), "castka").describe());
    }

    // ---------------------------------------------------------------- nothing produces nonsense

    @Test
    @DisplayName("An empty node contributes nothing")
    void anEmptyNodeContributesNothing() {
        assertEquals("", text("").pattern());
        assertEquals("", new CharsNode().pattern());
        assertEquals("", new RawNode().pattern());
        assertEquals("", new SequenceNode().pattern());
        assertEquals("", new ChoiceNode().pattern());
        assertEquals("", new RepeatNode(text(""), RepeatKind.ONE_OR_MORE, 1, 3).pattern());
        assertEquals("", new GroupNode(new SequenceNode(), null).pattern());
        assertEquals("", new LookNode(text(""), false, false).pattern());
    }

    @Test
    @DisplayName("Every kind of node builds something the engine accepts")
    void everyKindOfNodeBuildsSomethingTheEngineAccepts() {
        RepeatNode digits = digits(RepeatKind.ONE_OR_MORE, 1);
        RepeatNode between = repeat(text("ab"), RepeatKind.BETWEEN, 2, 5);
        between.setShortest(true);

        List<QueryNode> nodes = Lists.of(
                text("a.b*c"),
                new CharsNode("a-z]^", false),
                kind(CharKind.LETTER),
                new AnchorNode(AnchorKind.WORD_BOUNDARY),
                digits,
                between,
                new GroupNode(digits, "x"),
                new LookNode(text("storno"), true, true),
                choice(text("a"), text("b")),
                new SequenceNode(text("a"), digits),
                new RawNode("\\d{2,4}"));

        for (QueryNode node : nodes) {
            SearchOptions options = new SearchOptions();
            options.setQuery(node.pattern());
            options.setUseRegex(true);
            assertNull(ExpressionMatcher.validate(options), node.pattern());
            assertFalse(node.describe().isEmpty());
        }
    }

    @Test
    @DisplayName("A quantifier knows what counts as one token")
    void aQuantifierKnowsWhatCountsAsOneToken() {
        assertTrue(QueryNode.isOneToken("a"));
        assertTrue(QueryNode.isOneToken("\\d"));
        assertTrue(QueryNode.isOneToken("[a-z]"));
        assertTrue(QueryNode.isOneToken("\\p{L}"));
        assertTrue(QueryNode.isOneToken("(?:ab)"));
        assertFalse(QueryNode.isOneToken("ab"));
        assertFalse(QueryNode.isOneToken("[a][b]"));
        assertFalse(QueryNode.isOneToken("(a)(b)"));
    }
}
