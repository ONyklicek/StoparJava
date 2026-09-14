package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.util.Lists;
import cz.nyoncode.stopar.core.util.Texts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;

/**
 * A few rows of a spreadsheet around the one that matched, with the header row above them.
 *
 * <p>A cell on its own says almost nothing — "4471" is a number until you can see it sits under
 * "Zakázka". The header is what turns the slice into something readable.
 */
@Immutable
public final class SheetSlice {

    /** One cell of the slice, as it reads on screen. */
    @Immutable
    public static final class Cell {
        private final String column;
        private final String text;
        private final boolean match;

        public Cell(String column, String text, boolean match) {
            this.column = column;
            this.text = text;
            this.match = match;
        }

        public String column() {
            return column;
        }

        public String text() {
            return text;
        }

        public boolean isMatch() {
            return match;
        }
    }

    /** One row of the slice. The cells are sparse: empty cells are not there. */
    @Immutable
    public static final class Line {
        private final int row;
        private final List<Cell> cells;

        public Line(int row, List<Cell> cells) {
            this.row = row;
            this.cells = Lists.copyOf(cells);
        }

        public int row() {
            return row;
        }

        public List<Cell> cells() {
            return cells;
        }

        public @Nullable Cell cell(String column) {
            for (Cell cell : cells) {
                if (cell.column.equals(column)) {
                    return cell;
                }
            }
            return null;
        }
    }

    /** Columns sort the way a spreadsheet numbers them: A, B … Z, AA, AB — not as text. */
    public static final Comparator<String> COLUMN_ORDER = (x, y) -> x.length() != y.length()
            ? x.length() - y.length()
            : x.compareTo(y);

    private final String sheet;
    private final @Nullable Line header;
    private final List<Line> lines;
    private final int matchRow;
    private final String matchColumn;
    private final boolean truncated;

    public SheetSlice(String sheet, @Nullable Line header, List<Line> lines, int matchRow, String matchColumn,
                      boolean truncated) {
        this.sheet = sheet;
        this.header = header;
        this.lines = Lists.copyOf(lines);
        this.matchRow = matchRow;
        this.matchColumn = matchColumn;
        this.truncated = truncated;
    }

    public String sheet() {
        return sheet;
    }

    public @Nullable Line header() {
        return header;
    }

    public List<Line> lines() {
        return lines;
    }

    public int matchRow() {
        return matchRow;
    }

    public String matchColumn() {
        return matchColumn;
    }

    /** Whether the sheet carries on above or below the rows that came back. */
    public boolean truncated() {
        return truncated;
    }

    public List<String> columns() {
        return columns(7, true);
    }

    /**
     * The columns worth showing, in sheet order, narrowed to a window around the match. With
     * {@code empties} kept the slice reads as the sheet does and column D stays column D; dropped, a
     * wide sheet closes up to the columns somebody actually filled in.
     */
    public List<String> columns(int span, boolean empties) {
        TreeSet<String> used = new TreeSet<>(COLUMN_ORDER);
        TreeSet<String> filled = new TreeSet<>(COLUMN_ORDER);

        if (header != null) {
            for (Cell cell : header.cells) {
                used.add(cell.column);
            }
        }
        // A column the header names and no row fills is an empty one.
        for (Line line : lines) {
            for (Cell cell : line.cells) {
                used.add(cell.column);
                if (Texts.hasText(cell.text)) {
                    filled.add(cell.column);
                }
            }
        }

        List<String> all = new ArrayList<>(empties ? used : filled);
        if (all.isEmpty()) {
            return all;
        }
        List<String> window = all.size() <= span ? all : window(all, span);
        return empties ? filledIn(window, span) : window;
    }

    /** As many columns as fit, with the matched one in the middle of them. */
    private List<String> window(List<String> all, int span) {
        int centre = all.indexOf(matchColumn);
        if (centre < 0) {
            return new ArrayList<>(all.subList(0, Math.min(span, all.size())));
        }
        int from = Math.max(0, Math.min(centre - span / 2, Math.max(0, all.size() - span)));
        return new ArrayList<>(all.subList(from, Math.min(all.size(), from + span)));
    }

    /**
     * The columns between the first and the last, whether anything is written in them or not. Given up
     * when the gap is wider than the view itself.
     */
    private static List<String> filledIn(List<String> window, int span) {
        if (window.isEmpty()) {
            return window;
        }
        int first = indexOf(window.get(0));
        int last = indexOf(window.get(window.size() - 1));
        if (last - first + 1 > Math.max(span, 1) * 3) {
            return window;
        }
        List<String> all = new ArrayList<>(last - first + 1);
        for (int i = first; i <= last; i++) {
            all.add(lettersOf(i));
        }
        return all;
    }

    /** "A" is 1, "Z" is 26, "AA" is 27 — the way a spreadsheet counts columns. */
    public static int indexOf(String column) {
        int index = 0;
        for (int i = 0; i < column.length(); i++) {
            index = index * 26 + (Character.toUpperCase(column.charAt(i)) - 'A' + 1);
        }
        return index;
    }

    public static String lettersOf(int index) {
        StringBuilder letters = new StringBuilder();
        while (index > 0) {
            int rest = (index - 1) % 26;
            letters.insert(0, (char) ('A' + rest));
            index = (index - 1) / 26;
        }
        return letters.toString();
    }
}
