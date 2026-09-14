package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.MatchSpan;

import java.util.List;

/**
 * A matcher made of parts that the <em>file</em> has to satisfy, not one block of it.
 *
 * <p>Somebody who types three words means the document holds all three; "faktura", "2026" and a
 * surname are hardly ever in the same paragraph. So the parts are ticked off in a tally as the file
 * is read, and whether the file counts is asked once, at the end.
 */
public interface WholeFileMatcher extends TextMatcher {

    /** A fresh note of what has been seen. One per file, never shared. */
    boolean[] newTally();

    /** The matches in this block, marking in the tally which parts found them. */
    List<MatchSpan> matches(String text, boolean[] tally);

    /** Whether a file that produced this tally is a hit at all. */
    boolean holds(boolean[] tally);
}
