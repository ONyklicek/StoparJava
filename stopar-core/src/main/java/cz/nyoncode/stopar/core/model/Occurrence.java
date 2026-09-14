package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.util.Lists;

import java.util.List;

/**
 * One block of a document that contains at least one match — a page, a paragraph, a cell, a line —
 * together with every match position inside it.
 *
 * <p>Grouping by block rather than by match is what makes the preview usable: a PDF page returns
 * one block, so fourteen matches on page one would otherwise be fourteen rows all reading "Strana 1".
 */
@Immutable
public final class Occurrence {

    private final String location;
    private final String text;
    private final List<MatchSpan> matches;
    private final int blockIndex;

    /**
     * @param blockIndex which block of the document this was, counted as the reader produced them; -1
     *                   when there is nothing to go back to (a name match, or text from the crude scan)
     */
    public Occurrence(String location, String text, List<MatchSpan> matches, int blockIndex) {
        this.location = location;
        this.text = text;
        this.matches = Lists.copyOf(matches);
        this.blockIndex = blockIndex;
    }

    public String location() {
        return location;
    }

    /** The block text, capped; positions in {@link #matches()} index into it. */
    public String text() {
        return text;
    }

    public List<MatchSpan> matches() {
        return matches;
    }

    public int blockIndex() {
        return blockIndex;
    }

    public int count() {
        return matches.size();
    }

    /** "Strana 1 · 3×" for the jump chips under the preview. */
    public String caption() {
        return count() > 1 ? location + " · " + count() + "×" : location;
    }
}
