package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.FileInput;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.core.util.FileNames;

import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/** Reads a few rows around a match straight out of a workbook. */
public final class Sheets {

    /** Rows either side of the one that matched. */
    public static final int DEFAULT_RADIUS = 2;

    /** No ceiling on how much of the sheet comes back — what the panel asks for. */
    public static final int NO_BUDGET = Integer.MAX_VALUE;

    private Sheets() {
    }

    /** "List1", "C" and 14 out of a location such as {@code List1!C14}. */
    @Immutable
    public static final class Reference {
        private final String sheet;
        private final String column;
        private final int row;

        public Reference(String sheet, String column, int row) {
            this.sheet = sheet;
            this.column = column;
            this.row = row;
        }

        public String sheet() {
            return sheet;
        }

        public String column() {
            return column;
        }

        public int row() {
            return row;
        }
    }

    public static @Nullable SheetSlice read(String path, int blockIndex, SearchOptions options) {
        return read(Extractors.standard(), path, blockIndex, options, DEFAULT_RADIUS, NO_BUDGET);
    }

    public static @Nullable SheetSlice read(String path, int blockIndex, SearchOptions options, int radius, int maxCells) {
        return read(Extractors.standard(), path, blockIndex, options, radius, maxCells);
    }

    /** The panel's read, which the next row can stop. */
    public static @Nullable SheetSlice read(String path, int blockIndex, SearchOptions options, CancellationToken token) {
        return read(Extractors.standard(), path, blockIndex, options, DEFAULT_RADIUS, NO_BUDGET, token);
    }

    public static @Nullable SheetSlice read(String path, int blockIndex, SearchOptions options, int radius, int maxCells,
                                            CancellationToken token) {
        return read(Extractors.standard(), path, blockIndex, options, radius, maxCells, token);
    }

    public static @Nullable SheetSlice read(Extractors extractors, String path, int blockIndex, SearchOptions options,
                                            int radius, int maxCells) {
        return read(extractors, path, blockIndex, options, radius, maxCells, CancellationToken.none());
    }

    /**
     * Reads rows around the match. Null when the block is not a cell — a comment, a name match, a file
     * that moved — and the caller falls back to showing the passage on its own. {@code maxCells}
     * bounds a wide window the way the character budget bounds a wide passage. A cancelled
     * {@code token} stops the read at the next cell and returns null, never the rows read so far.
     */
    public static @Nullable SheetSlice read(Extractors extractors, String path, int blockIndex, SearchOptions options,
                                            int radius, int maxCells, CancellationToken token) {
        if (blockIndex < 0 || token.isCancelled()) {
            return null;
        }
        String extension = FileNames.lowerExtension(FileNames.name(path));
        if (!Context.isSpreadsheet(extension)) {
            return null;
        }
        try (RandomInput input = new FileInput(Paths.get(path))) {
            Slicer slicer = new Slicer(blockIndex, radius, maxCells);
            try {
                extractors.extract(extension, input, ReadContext.of(options, extractors).withToken(token), (location, text) -> {
                    token.throwIfCancelled();
                    slicer.accept(location, text);
                });
            } catch (CancelledException e) {
                // everything needed was read, or stopped
            }
            return token.isCancelled() ? null : slicer.finish();
        } catch (Exception | StackOverflowError e) {
            return null;
        }
    }

    /** The same slicing over blocks already in memory. */
    public static @Nullable SheetSlice slice(List<TextBlock> blocks, int blockIndex, int radius, int maxCells) {
        Slicer slicer = new Slicer(blockIndex, radius, maxCells);
        try {
            for (TextBlock block : blocks) {
                slicer.accept(block.location(), block.text());
            }
        } catch (CancelledException e) {
            // everything needed was read
        }
        return slicer.finish();
    }

    /** Pulls sheet, column and row out of a cell location, ignoring any note appended. Null for anything else. */
    public static @Nullable Reference reference(String location) {
        int bang = location.lastIndexOf('!');
        if (bang <= 0 || bang == location.length() - 1) {
            return null;
        }
        String ref = location.substring(bang + 1);
        int letters = 0;
        while (letters < ref.length() && Context.isAsciiLetter(ref.charAt(letters))) {
            letters++;
        }
        if (letters == 0) {
            return null;
        }
        int digits = letters;
        while (digits < ref.length() && ref.charAt(digits) >= '0' && ref.charAt(digits) <= '9') {
            digits++;
        }
        if (digits == letters || digits - letters > 9) {
            return null;
        }
        int row = Integer.parseInt(ref.substring(letters, digits));
        return new Reference(location.substring(0, bang), ref.substring(0, letters).toUpperCase(Locale.ROOT), row);
    }

    /**
     * One pass over the cells. Rows before the match are held in a small ring, because the row that
     * matched is only known once it goes past.
     */
    @NotThreadSafe
    private static final class Slicer implements BlockSink {

        private static final class Row {
            final String sheet;
            final int row;
            final List<SheetSlice.Cell> cells = new ArrayList<>();

            Row(String sheet, int row) {
                this.sheet = sheet;
                this.row = row;
            }

            boolean has(String column) {
                for (SheetSlice.Cell cell : cells) {
                    if (cell.column().equals(column)) {
                        return true;
                    }
                }
                return false;
            }
        }

        private final int blockIndex;
        private final int radius;
        private final int maxCells;

        private final Deque<Row> recent = new ArrayDeque<>();
        private final List<Row> collected = new ArrayList<>();
        private @Nullable Row header;
        private @Nullable Row line;
        private @Nullable String matchSheet;
        private int matchRow;
        private String matchColumn = "";
        private @Nullable String droppedFrom;
        private boolean stopped;
        private boolean collectedRecent;
        private int cells;
        private int index = -1;

        Slicer(int blockIndex, int radius, int maxCells) {
            this.blockIndex = blockIndex;
            this.radius = radius;
            this.maxCells = maxCells;
        }

        @Override
        public void accept(String location, String text) {
            index++;
            Reference reference = reference(location);
            if (reference == null) {
                return;
            }
            Row current = line;
            if (current == null || !current.sheet.equals(reference.sheet()) || current.row != reference.row()) {
                if (current != null) {
                    close(current);
                }
                current = new Row(reference.sheet(), reference.row());
                line = current;
            }
            // A cell yields its value and then, if it has one, its formula. The value is what the
            // sheet shows, so the second block for a column is dropped.
            if (!current.has(reference.column())) {
                current.cells.add(new SheetSlice.Cell(reference.column(), text, index == blockIndex));
            }
            if (index == blockIndex) {
                matchSheet = reference.sheet();
                matchRow = reference.row();
                matchColumn = reference.column();
            }
        }

        private void close(Row finished) {
            String match = matchSheet;
            if (match != null && !finished.sheet.equals(match)) {
                // The matched sheet is over; the rest of the workbook changes nothing.
                throw new CancelledException();
            }
            // The first row of a sheet is the header often enough to be worth keeping.
            Row head = header;
            if (head == null || !head.sheet.equals(finished.sheet)) {
                header = finished;
            }
            if (match == null) {
                recent.addLast(finished);
                if (recent.size() > radius) {
                    droppedFrom = recent.removeFirst().sheet;
                }
                return;
            }
            if (!collectedRecent) {
                collectedRecent = true;
                for (Row kept : recent) {
                    collected.add(kept);
                    cells += kept.cells.size();
                }
            }
            if (finished.row > matchRow + radius || cells + finished.cells.size() > maxCells) {
                stopped = true;
                throw new CancelledException();
            }
            collected.add(finished);
            cells += finished.cells.size();
        }

        @Nullable SheetSlice finish() {
            Row open = line;
            if (open != null && !stopped) {
                line = null;
                try {
                    close(open);
                } catch (CancelledException e) {
                    // the last row decided to stop; nothing further to read
                }
            }
            String match = matchSheet;
            if (match == null) {
                return null;
            }
            if (!collectedRecent) {
                collectedRecent = true;
                collected.addAll(recent);
            }
            Row head = header;
            SheetSlice.Line heading = head != null && head.sheet.equals(match) && head.row != matchRow
                    ? new SheetSlice.Line(head.row, head.cells)
                    : null;

            // The header is drawn above the slice in any case: left in both places it says the same twice.
            List<SheetSlice.Line> lines = new ArrayList<>();
            for (Row row : collected) {
                if (row.sheet.equals(match) && (heading == null || row.row != heading.row())) {
                    lines.add(new SheetSlice.Line(row.row, row.cells));
                }
            }
            return new SheetSlice(match, heading, lines, matchRow, matchColumn,
                    match.equals(droppedFrom) || stopped);
        }
    }
}
