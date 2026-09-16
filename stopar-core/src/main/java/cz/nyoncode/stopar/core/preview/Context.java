package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.annotation.Nullable;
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
import java.util.Objects;

/**
 * Reads the neighbourhood of a match back out of the file rather than carrying it around.
 *
 * <p>The engine keeps a few thousand characters of the block that matched. Everything around it
 * would multiply that by the size of the window, for every hit in every file, and almost none of it
 * would ever be looked at. So only the number of the block is kept and the rest is fetched when
 * somebody actually looks.
 */
public final class Context {

    /** Blocks either side for an ordinary document: enough to see where you are. */
    public static final int DEFAULT_RADIUS = 4;

    /** No ceiling on how much text comes back — what the panel asks for. */
    public static final int NO_BUDGET = Integer.MAX_VALUE;

    /** A spreadsheet block is one cell; the window is opened wide and then cut back to the row. */
    private static final int SHEET_RADIUS = 96;

    private Context() {
    }

    public static Surroundings read(String path, int blockIndex, SearchOptions options) {
        return read(Extractors.standard(), path, blockIndex, options, DEFAULT_RADIUS, NO_BUDGET);
    }

    public static Surroundings read(String path, int blockIndex, SearchOptions options, int radius, int maxChars) {
        return read(Extractors.standard(), path, blockIndex, options, radius, maxChars);
    }

    /** The panel's read, which the next row can stop. */
    public static Surroundings read(String path, int blockIndex, SearchOptions options, CancellationToken token) {
        return read(Extractors.standard(), path, blockIndex, options, DEFAULT_RADIUS, NO_BUDGET, token);
    }

    public static Surroundings read(String path, int blockIndex, SearchOptions options, int radius, int maxChars,
                                    CancellationToken token) {
        return read(Extractors.standard(), path, blockIndex, options, radius, maxChars, token);
    }

    public static Surroundings read(Extractors extractors, String path, int blockIndex, SearchOptions options,
                                    int radius, int maxChars) {
        return read(extractors, path, blockIndex, options, radius, maxChars, CancellationToken.none());
    }

    /**
     * The blocks around {@code blockIndex}. Returns nothing rather than throwing: a file that moved,
     * changed or cannot be reopened simply has no surroundings. {@code maxChars} keeps a wide window
     * honest about memory; what did not fit is reported through {@link Surroundings#truncated()}.
     *
     * <p>A cancelled {@code token} stops the read at the next block and returns nothing, never the
     * part read so far: half a neighbourhood must not be remembered as the whole of it.
     */
    public static Surroundings read(Extractors extractors, String path, int blockIndex, SearchOptions options,
                                    int radius, int maxChars, CancellationToken token) {
        if (blockIndex < 0 || token.isCancelled()) {
            return Surroundings.NONE;
        }
        String extension = FileNames.lowerExtension(FileNames.name(path));
        boolean sheet = isSpreadsheet(extension);

        int reach = sheet ? SHEET_RADIUS : Math.max(1, radius);
        long budget = sheet ? NO_BUDGET : Math.max(1, maxChars);
        long half = budget == NO_BUDGET ? Long.MAX_VALUE : budget / 2;

        Deque<TextBlock> before = new ArrayDeque<>();
        List<TextBlock> after = new ArrayList<>();
        TextBlock[] target = new TextBlock[1];
        int[] index = {0};
        long[] charsBefore = {0};
        long[] charsAfter = {0};
        // Two ways of not reaching the end of the file, and both have to be admitted.
        boolean[] dropped = {false};
        boolean[] stopped = {false};

        try (RandomInput input = new FileInput(Paths.get(path))) {
            try {
                extractors.extract(extension, input, ReadContext.of(options, extractors).withToken(token), (location, text) -> {
                    token.throwIfCancelled();
                    TextBlock block = new TextBlock(location, text);
                    if (index[0] < blockIndex) {
                        before.addLast(block);
                        charsBefore[0] += text.length();
                        // One block is always kept, even an oversized one.
                        while (before.size() > 1 && (before.size() > reach || charsBefore[0] > half)) {
                            charsBefore[0] -= before.removeFirst().text().length();
                            dropped[0] = true;
                        }
                    } else if (index[0] == blockIndex) {
                        target[0] = block;
                    } else {
                        long room = budget == NO_BUDGET ? Long.MAX_VALUE : budget - charsBefore[0];
                        if (after.size() >= reach || (!after.isEmpty() && charsAfter[0] + text.length() > room)) {
                            stopped[0] = true;
                            throw new CancelledException();
                        }
                        after.add(block);
                        charsAfter[0] += text.length();
                    }
                    index[0]++;
                });
            } catch (CancelledException e) {
                // read as far as wanted, or stopped
            }
        } catch (Exception | StackOverflowError e) {
            return Surroundings.NONE;
        }
        if (token.isCancelled()) {
            return Surroundings.NONE;
        }

        TextBlock found = target[0];
        if (found == null) {
            return Surroundings.NONE;
        }

        List<TextBlock> above = new ArrayList<>(before);
        List<TextBlock> below = after;

        if (sheet) {
            // Cells of the same row and nothing else, so the preview reads as the row it is.
            String row = cell(found.location());
            List<TextBlock> sameAbove = new ArrayList<>();
            boolean started = false;
            for (TextBlock b : above) {
                boolean same = Objects.equals(cell(b.location()), row);
                if (same) {
                    started = true;
                }
                if (started && same) {
                    sameAbove.add(b);
                }
            }
            List<TextBlock> sameBelow = new ArrayList<>();
            for (TextBlock b : below) {
                if (!Objects.equals(cell(b.location()), row)) {
                    break;
                }
                sameBelow.add(b);
            }
            above = sameAbove;
            below = sameBelow;
        }

        // Said of the file, not of what survived the row filter.
        return new Surroundings(above, below, dropped[0] || stopped[0]);
    }

    /** Whether this format numbers its blocks by cell, which changes what a row means. */
    public static boolean isSpreadsheet(String extension) {
        switch (extension.toLowerCase(java.util.Locale.ROOT)) {
            case ".xlsx":
            case ".xlsm":
            case ".xltx":
            case ".xltm":
            case ".xls":
            case ".xlt":
                return true;
            default:
                return false;
        }
    }

    /**
     * The sheet and row a cell location names, as in {@code List1!C14} → {@code List1!14}. Null for
     * anything that is not a cell, such as a comment, so those never group with each other by accident.
     */
    public static @Nullable String cell(String location) {
        int bang = location.lastIndexOf('!');
        if (bang <= 0 || bang == location.length() - 1) {
            return null;
        }
        String reference = location.substring(bang + 1);
        int letters = 0;
        while (letters < reference.length() && isAsciiLetter(reference.charAt(letters))) {
            letters++;
        }
        if (letters == 0) {
            return null;
        }
        int digits = letters;
        while (digits < reference.length() && reference.charAt(digits) >= '0' && reference.charAt(digits) <= '9') {
            digits++;
        }
        if (digits == letters) {
            return null;
        }
        return location.substring(0, bang) + "!" + reference.substring(letters, digits);
    }

    static boolean isAsciiLetter(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }
}
