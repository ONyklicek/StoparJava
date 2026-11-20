package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.util.Lists;

import java.util.List;

/**
 * Lines of a text file around a match, as they are written in it: indentation, markup and all, each
 * with its number and the matches on it. What the preview shows for configuration, data, code and logs,
 * where the file's own layout is half of what there is to see.
 */
@Immutable
public final class SourceSlice {

    /** One line of the file. */
    @Immutable
    public static final class Line {
        private final int number;
        private final String text;
        private final List<MatchSpan> matches;

        public Line(int number, String text, List<MatchSpan> matches) {
            this.number = number;
            this.text = text;
            this.matches = Lists.copyOf(matches);
        }

        /** The line number in the file, or 0 for a line made by laying out a long line. */
        public int number() {
            return number;
        }

        public String text() {
            return text;
        }

        public List<MatchSpan> matches() {
            return matches;
        }
    }

    private final Syntax syntax;
    private final List<Line> lines;
    private final int target;
    private final boolean truncated;
    private final boolean reformatted;
    private final int reformattedLine;

    public SourceSlice(Syntax syntax, List<Line> lines, int target, boolean truncated, boolean reformatted,
                       int reformattedLine) {
        this.syntax = syntax;
        this.lines = Lists.copyOf(lines);
        this.target = target;
        this.truncated = truncated;
        this.reformatted = reformatted;
        this.reformattedLine = reformattedLine;
    }

    public Syntax syntax() {
        return syntax;
    }

    public List<Line> lines() {
        return lines;
    }

    /** Index into {@link #lines()} of the line with the match being looked at. */
    public int target() {
        return target;
    }

    /** Whether the file goes on past what is here. */
    public boolean truncated() {
        return truncated;
    }

    /**
     * Whether the lines are a laid-out window of one long line — a one-line XML or JSON export —
     * rather than the file's own lines; {@link #reformattedLine()} says which line that was.
     */
    public boolean reformatted() {
        return reformatted;
    }

    public int reformattedLine() {
        return reformattedLine;
    }
}
