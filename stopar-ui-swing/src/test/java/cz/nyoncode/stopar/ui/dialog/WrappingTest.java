package cz.nyoncode.stopar.ui.dialog;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WrappingTest {

    /** Every character ten pixels wide. */
    private static final Wrapping.Measure MONO = (text, style) -> text.length() * 10;

    private static List<String> lines(String markup, int width) {
        List<String> lines = new ArrayList<>();
        for (List<Wrapping.Piece> line : Wrapping.lines(Wrapping.parse(markup), width, MONO)) {
            StringBuilder sb = new StringBuilder();
            for (Wrapping.Piece piece : line) {
                sb.append(piece.text);
            }
            lines.add(sb.toString());
        }
        return lines;
    }

    @Test
    void markupMarksMonoAndBoldAndLeavesLoneAsterisksAlone() {
        List<Wrapping.Span> spans = Wrapping.parse("**1.** najde `*AM018116*` i 21 % a*b");
        assertEquals("[BOLD:1., PLAIN: najde , MONO:*AM018116*, PLAIN: i 21 % a*b]", spans.toString());
    }

    @Test
    void anUnclosedMarkIsText() {
        assertEquals("[PLAIN:a `b **c]", Wrapping.parse("a `b **c").toString());
    }

    @Test
    void wordsWrapAtTheWidthWithoutLeadingSpaces() {
        assertEquals(java.util.Arrays.asList("jedna dva", "tři čtyři", "pět"), lines("jedna dva tři čtyři pět", 100));
    }

    @Test
    void aLineBreakAlwaysBreaksAndAnEmptyLineStays() {
        assertEquals(java.util.Arrays.asList("a", "", "b"), lines("a\n\nb", 1000));
    }

    @Test
    void aWordLongerThanTheWidthGetsItsOwnLine() {
        assertEquals(java.util.Arrays.asList("ab", "abcdefghij", "cd"), lines("ab abcdefghij cd", 50));
    }

    @Test
    void piecesKnowWhereTheyStart() {
        List<List<Wrapping.Piece>> lines = Wrapping.lines(Wrapping.parse("ab **cd** ef"), 1000, MONO);
        assertEquals(1, lines.size());
        List<Wrapping.Piece> line = lines.get(0);
        assertEquals(0, line.get(0).x);
        Wrapping.Piece bold = null;
        for (Wrapping.Piece piece : line) {
            if (piece.style == Wrapping.Style.BOLD) {
                bold = piece;
            }
        }
        assertEquals("cd", bold == null ? null : bold.text);
        assertEquals(30, bold == null ? -1 : bold.x);
    }
}
