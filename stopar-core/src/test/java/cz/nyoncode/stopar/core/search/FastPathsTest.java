package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.util.Chars;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The shortcuts the search takes — folding ASCII and Latin letters from a table, finding plain text
 * without the expression engine — have to give exactly what the long way gives. Each is checked here
 * against the long way itself.
 */
class FastPathsTest {

    // ---------------------------------------------------------------- folding

    private static final Map<Character, String> IRREDUCIBLE = new HashMap<>();

    static {
        IRREDUCIBLE.put((char) 0x00A0, " ");
        IRREDUCIBLE.put((char) 0x202F, " ");
        IRREDUCIBLE.put((char) 0x2007, " ");
        IRREDUCIBLE.put((char) 0x2009, " ");
        String pairs = "łlŁLđdĐDøoØOðdÐD";
        for (int i = 0; i < pairs.length(); i += 2) {
            IRREDUCIBLE.put(pairs.charAt(i), String.valueOf(pairs.charAt(i + 1)));
        }
        IRREDUCIBLE.put('þ', "th");
        IRREDUCIBLE.put('Þ', "Th");
        IRREDUCIBLE.put('ß', "ss");
        IRREDUCIBLE.put('æ', "ae");
        IRREDUCIBLE.put('Æ', "Ae");
        IRREDUCIBLE.put('œ', "oe");
        IRREDUCIBLE.put('Œ', "Oe");
        IRREDUCIBLE.put('ŧ', "t");
        IRREDUCIBLE.put('Ŧ', "T");
        IRREDUCIBLE.put('ħ', "h");
        IRREDUCIBLE.put('Ħ', "H");
    }

    /** Folding as it was: every character through the table or the normaliser, into a map sized twice over. */
    private static Object[] referenceFold(String source) {
        StringBuilder sb = new StringBuilder();
        List<Integer> map = new ArrayList<>();
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if (Character.isHighSurrogate(c) && i + 1 < source.length() && Character.isLowSurrogate(source.charAt(i + 1))) {
                sb.append(c).append(source.charAt(i + 1));
                map.add(i);
                map.add(i + 1);
                i++;
                continue;
            }
            if (c < 128 || Character.isSurrogate(c) || Chars.isNoncharacter(c)) {
                sb.append(c);
                map.add(i);
                continue;
            }
            String replacement = IRREDUCIBLE.get(c);
            if (replacement == null) {
                replacement = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
            }
            for (int k = 0; k < replacement.length(); k++) {
                char d = replacement.charAt(k);
                if (Character.getType(d) == Character.NON_SPACING_MARK) {
                    continue;
                }
                sb.append(d);
                map.add(i);
            }
        }
        map.add(source.length());
        return new Object[] {sb.toString(), map.stream().mapToInt(Integer::intValue).toArray()};
    }

    private static void assertFoldsLikeTheReference(String source) {
        Object[] expected = referenceFold(source);
        Folding folding = Folding.fold(source);
        assertEquals(expected[0], folding.text(), () -> "text of " + describe(source));
        assertEquals(expected[0], Folding.foldedText(source), () -> "text alone of " + describe(source));
        assertArrayEquals((int[]) expected[1], folding.map(), () -> "map of " + describe(source));
    }

    private static String describe(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            sb.append(String.format("U+%04X ", (int) c));
        }
        return sb.toString();
    }

    @Test
    @DisplayName("Every character of the Basic Multilingual Plane folds as it did, alone and between ASCII")
    void everyCharacterFoldsAsBefore() {
        for (int c = 0; c <= 0xFFFF; c++) {
            assertFoldsLikeTheReference(String.valueOf((char) c));
            if (c % 7 == 0) {
                assertFoldsLikeTheReference("ab" + (char) c + "cd");
            }
        }
    }

    @Test
    @DisplayName("Mixed text, surrogate pairs and lone surrogates fold as they did, with the same map")
    void mixedTextFoldsAsBefore() {
        assertFoldsLikeTheReference("");
        assertFoldsLikeTheReference("jen ASCII, nic k skládání? ne: jen ascii");
        assertFoldsLikeTheReference("Příliš žluťoučký kůň úpěl ďábelské ódy, straße Łódź þorn");
        assertFoldsLikeTheReference("emoji 😀 a osamělá \uD83D na konci \uDE00");
        Random random = new Random(4471);
        char[] alphabet = "aZ09 .žŽčřůßæ ́😀﷐ǅȘẞK".toCharArray();
        for (int round = 0; round < 3000; round++) {
            char[] text = new char[random.nextInt(40)];
            for (int i = 0; i < text.length; i++) {
                text[i] = random.nextInt(4) == 0 ? (char) random.nextInt(0x10000) : alphabet[random.nextInt(alphabet.length)];
            }
            assertFoldsLikeTheReference(new String(text));
        }
    }

    // ---------------------------------------------------------------- plain text without the expression engine

    /** The spans the expression engine finds for the same plain query, compiled exactly as the matcher compiles it. */
    private static List<MatchSpan> viaExpression(String query, String text, boolean caseSensitive) {
        int flags = Regexes.BASE_FLAGS | (caseSensitive ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        Matcher m = Pattern.compile(Regexes.escape(query), flags).matcher(text);
        List<MatchSpan> spans = new ArrayList<>();
        int position = 0;
        while (position <= text.length() && m.find(position)) {
            spans.add(new MatchSpan(m.start(), m.end() - m.start()));
            position = m.end();
        }
        return spans;
    }

    private static List<MatchSpan> viaLiteral(String query, String text, boolean caseSensitive) {
        SearchOptions options = new SearchOptions();
        options.setQuery(query);
        options.setIgnoreDiacritics(false);
        options.setCaseSensitive(caseSensitive);
        return new ExpressionMatcher(options).matches(text);
    }

    private static String spans(List<MatchSpan> spans) {
        StringBuilder sb = new StringBuilder();
        for (MatchSpan span : spans) {
            sb.append(span.start()).append('+').append(span.length()).append(' ');
        }
        return sb.toString();
    }

    @Test
    @DisplayName("Plain text is found at exactly the places the expression engine finds it, with and without case")
    void literalAgreesWithTheExpressionEngine() {
        String[] queries = {"a", "K", "k", "s", "i", "İ", "ß", "SS", "zakazka", "ZAKÁZKA", "Σ", "σ", "ς", "ǅ", "aa",
                "a.b", "  ", "\t", "4471", "µ", "Ω"};
        String[] texts = {"", "a", "AaA", "kKKK", "ſsS", "iIİı", "ßSSss", "Zakázka ZAKAZKA zakazka",
                "ΣσςΣ", "ǄǅǆDž", "aaaa", "a.b a-b A.B", "    ", "\t\t", "44714471", "x* x", "µΜμ", "ΩωΩΩ"};
        for (String query : queries) {
            for (String text : texts) {
                for (boolean caseSensitive : new boolean[] {false, true}) {
                    assertEquals(spans(viaExpression(query, text, caseSensitive)), spans(viaLiteral(query, text, caseSensitive)),
                            () -> "query " + describe(query) + " in " + describe(text) + (caseSensitive ? " case" : ""));
                }
            }
        }
    }

    @Test
    @DisplayName("A query character matches a text character exactly when the expression engine says so, over the Latin and Greek ranges and a random sample")
    void caselessComparisonAgreesCharacterByCharacter() {
        List<char[]> pairs = new ArrayList<>();
        for (char q = 0; q < 0x400; q++) {
            for (char c = 0; c < 0x400; c += 3) {
                pairs.add(new char[] {q, c});
            }
        }
        Random random = new Random(4471);
        for (int i = 0; i < 200_000; i++) {
            pairs.add(new char[] {(char) random.nextInt(0xD800), (char) random.nextInt(0xD800)});
        }
        int checked = 0;
        for (char[] pair : pairs) {
            String query = String.valueOf(pair[0]);
            if (ExpressionMatcher.hasWildcard(query)) {
                continue;
            }
            String text = String.valueOf(pair[1]);
            boolean expected = !viaExpression(query, text, false).isEmpty();
            boolean actual = !viaLiteral(query, text, false).isEmpty();
            if (expected != actual) {
                assertEquals(expected, actual, "query " + describe(query) + " text " + describe(text));
            }
            checked++;
        }
        assertEquals(true, checked > 400_000, "pairs checked: " + checked);
    }

    @Test
    @DisplayName("With diacritics folded, plain text finds the same spans of the original as before")
    void foldedLiteralSpansPointIntoTheOriginal() {
        SearchOptions options = new SearchOptions();
        options.setQuery("zakazka");
        options.setIgnoreDiacritics(true);
        String text = "Zakázka, ZAKÁZKA a zákazka.";
        List<String> found = new ArrayList<>();
        for (MatchSpan span : new ExpressionMatcher(options).matches(text)) {
            found.add(text.substring(span.start(), span.start() + span.length()));
        }
        assertEquals(Arrays.asList("Zakázka", "ZAKÁZKA", "zákazka"), found);
    }
}
