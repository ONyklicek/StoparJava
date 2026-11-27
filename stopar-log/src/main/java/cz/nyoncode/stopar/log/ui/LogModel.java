package cz.nyoncode.stopar.log.ui;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.search.TextMatcher;
import cz.nyoncode.stopar.core.text.Highlighter;
import cz.nyoncode.stopar.core.text.LogLevel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * The lines of a log as the reader holds them: the text with tabs laid out, the level each line belongs
 * to — its own, or that of the entry it continues, so a stack trace goes with its error — and which of
 * them the filters let through. An entry that runs over several lines — an error with its stack trace —
 * can be folded down to its first line.
 */
@NotThreadSafe
final class LogModel {

    /** Lines held at most; older ones go first, as in any terminal. */
    static final int MAX_LINES = 1_000_000;

    private static final LogLevel[] LEVELS = LogLevel.values();
    private static final int TAB = 4;

    private final List<String> lines = new ArrayList<>();
    /** Per line: 0 for no level, otherwise ordinal + 1; bit 0x40 when the line starts its own entry. */
    private byte[] levels = new byte[1024];
    /** Per line: the line its entry starts at, the line itself for a head, or -1 when it belongs to none. */
    private int[] heads = new int[1024];
    /** Per head: how many lines carry its entry on below it. */
    private int[] tails = new int[1024];
    /** Heads whose entry is folded down to its first line. */
    private final BitSet folded = new BitSet();
    /** Whether entries are folded as they arrive. */
    private boolean foldNew;
    /** The head of the entry the last line belongs to, or -1. */
    private int lastHead = -1;
    private final int[] counts = new int[LEVELS.length];
    private @Nullable LogLevel entryLevel;
    /** The number in the file of the first line held; 0 when not known (only the end of the file shown). */
    private long firstNumber = 1;
    private int longest;

    private Set<LogLevel> shownLevels = EnumSet.allOf(LogLevel.class);
    private @Nullable TextMatcher search;
    private boolean onlyMatching;
    private int[] visible = new int[1024];
    private int visibleCount;
    private int matchingCount;

    // ---------------------------------------------------------------- lines

    void clear(long firstLineNumber) {
        hasPartial = false;
        lines.clear();
        Arrays.fill(counts, 0);
        entryLevel = null;
        lastHead = -1;
        folded.clear();
        firstNumber = firstLineNumber;
        longest = 0;
        visibleCount = 0;
        matchingCount = 0;
    }

    /** Bit of a classification: the line names its own level (low bits: ordinal + 1). */
    private static final int OWN = 0x40;
    /** Bit of a classification: no level, but the line starts a new entry. */
    private static final int STARTS = 0x20;

    /**
     * What each line says about its level, worked out where it costs nothing to wait: on the thread that
     * read the lines, not on the one that paints.
     */
    static byte[] classify(List<String> lines) {
        byte[] classes = new byte[lines.size()];
        for (int i = 0; i < classes.length; i++) {
            String line = expandTabs(lines.get(i));
            LogLevel own = Highlighter.level(line);
            classes[i] = own != null ? (byte) (OWN | (own.ordinal() + 1))
                    : Highlighter.startsEntry(line) ? (byte) STARTS : 0;
        }
        return classes;
    }

    /**
     * Adds lines at the end; returns how many old lines were dropped to stay under the cap.
     */
    void append(List<String> added) {
        append(added, classify(added));
    }

    /**
     * Adds lines already classified by {@link #classify(List)}.
     */
    void append(List<String> added, byte[] classes) {
        int dropped;
        if (lines.size() + added.size() > MAX_LINES) {
            dropped = Math.min(lines.size(), lines.size() + added.size() - MAX_LINES + MAX_LINES / 10);
            dropOldest(dropped);
        }
        for (int k = 0; k < added.size(); k++) {
            int index = lines.size();
            String line = expandTabs(added.get(k));
            lines.add(line);
            longest = Math.max(longest, Math.min(line.length(), LogView.MAX_PAINTED));
            ensure(index + 1);
            int found = classes[k];
            LogLevel own = (found & OWN) != 0 ? LEVELS[(found & 0x0F) - 1] : null;
            if (own != null || (found & STARTS) != 0) {
                lastHead = index;
                tails[index] = 0;
                folded.set(index, foldNew);
            } else if (lastHead >= 0) {
                tails[lastHead]++;
            }
            heads[index] = lastHead;
            byte code;
            if (own != null) {
                entryLevel = own;
                counts[own.ordinal()]++;
                code = (byte) (OWN | (own.ordinal() + 1));
            } else {
                if ((found & STARTS) != 0) {
                    entryLevel = null;
                }
                LogLevel inherited = entryLevel;
                code = (byte) (inherited == null ? 0 : inherited.ordinal() + 1);
            }
            levels[index] = code;
            if (passes(index)) {
                addVisible(index);
            }
        }
    }

    /** What the last line changed, so a line still being written can be taken back. */
    private @Nullable LogLevel entryBeforePartial;
    private int headBeforePartial = -1;
    private boolean hasPartial;

    /** Adds the line being written; {@link #dropPartial()} takes it back when the rest of it comes. */
    void appendPartial(String line) {
        dropPartial();
        entryBeforePartial = entryLevel;
        headBeforePartial = lastHead;
        List<String> one = new ArrayList<>(1);
        one.add(line);
        append(one);
        hasPartial = true;
    }

    void dropPartial() {
        if (!hasPartial || lines.isEmpty()) {
            hasPartial = false;
            return;
        }
        hasPartial = false;
        int index = lines.size() - 1;
        if ((levels[index] & 0x40) != 0) {
            counts[(levels[index] & 0x0F) - 1]--;
        }
        if (visibleCount > 0 && visible[visibleCount - 1] == index) {
            visibleCount--;
        }
        if (search != null && levelShown(index) && matches(index) && matchingCount > 0) {
            matchingCount--;
        }
        int head = heads[index];
        if (head == index) {
            folded.clear(index);
        } else if (head >= 0) {
            tails[head]--;
        }
        lines.remove(index);
        entryLevel = entryBeforePartial;
        lastHead = headBeforePartial;
    }

    private void dropOldest(int count) {
        lines.subList(0, count).clear();
        System.arraycopy(levels, count, levels, 0, levels.length - count);
        System.arraycopy(tails, count, tails, 0, tails.length - count);
        for (int i = 0; i < lines.size(); i++) {
            int head = heads[i + count] - count;
            // A trace whose error went with the old lines is left standing on its own.
            heads[i] = head < 0 ? -1 : head;
        }
        lastHead = lastHead - count < 0 ? -1 : lastHead - count;
        BitSet kept = folded.get(count, Math.max(count, folded.length()));
        folded.clear();
        folded.or(kept);
        if (firstNumber > 0) {
            firstNumber += count;
        }
        Arrays.fill(counts, 0);
        for (int i = 0; i < lines.size(); i++) {
            if ((levels[i] & 0x40) != 0) {
                counts[(levels[i] & 0x0F) - 1]++;
            }
        }
        refilter();
    }

    private void ensure(int size) {
        if (levels.length < size) {
            int grown = Math.max(size, levels.length * 2);
            levels = Arrays.copyOf(levels, grown);
            heads = Arrays.copyOf(heads, grown);
            tails = Arrays.copyOf(tails, grown);
        }
    }

    static String expandTabs(String line) {
        if (line.indexOf('\t') < 0) {
            return line;
        }
        StringBuilder sb = new StringBuilder(line.length() + 16);
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '\t') {
                int spaces = TAB - sb.length() % TAB;
                for (int k = 0; k < spaces; k++) {
                    sb.append(' ');
                }
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    int size() {
        return lines.size();
    }

    String line(int index) {
        return lines.get(index);
    }

    /** The level the line belongs to, its own or its entry's. */
    @Nullable LogLevel level(int index) {
        int code = levels[index] & 0x0F;
        return code == 0 ? null : LEVELS[code - 1];
    }

    /** The line number in the file, or 0 when not known. */
    long number(int index) {
        return firstNumber <= 0 ? 0 : firstNumber + index;
    }

    long lastNumber() {
        return firstNumber <= 0 ? lines.size() : firstNumber + lines.size() - 1;
    }

    /** Entries of each level, counted where they start. */
    int count(LogLevel level) {
        return counts[level.ordinal()];
    }

    int longest() {
        return longest;
    }

    // ---------------------------------------------------------------- folding

    /** Whether the line starts an entry that has lines below it, and so can be folded. */
    boolean foldable(int index) {
        return heads[index] == index && tails[index] > 0;
    }

    /** Whether the entry the line starts is folded. */
    boolean isFolded(int index) {
        return foldable(index) && folded.get(index);
    }

    /** The lines folded away under a head. */
    int foldedLines(int index) {
        return tails[index];
    }

    /** The line the entry starts at, or -1 when the line belongs to none. */
    int headOf(int index) {
        return heads[index];
    }

    /** Folds or unfolds the entry the line belongs to; false when it has nothing to fold. */
    boolean setFolded(int index, boolean fold) {
        int head = heads[index];
        if (head < 0 || !foldable(head) || folded.get(head) == fold) {
            return false;
        }
        folded.set(head, fold);
        refilter();
        return true;
    }

    /** Folds or unfolds every entry, and those still to come. */
    void setAllFolded(boolean fold) {
        foldNew = fold;
        folded.clear();
        if (fold) {
            for (int i = 0; i < lines.size(); i++) {
                if (heads[i] == i) {
                    folded.set(i);
                }
            }
        }
        refilter();
    }

    boolean allFolded() {
        return foldNew;
    }

    /** The last line of the entry a line belongs to; the line itself when it belongs to none. */
    int entryEnd(int index) {
        int head = heads[index];
        return head < 0 ? index : head + tails[head];
    }

    /** Whether folded entries are hidden as folded; not while only matching lines are shown. */
    boolean foldingApplies() {
        return !onlyMatching;
    }

    /** Whether a line is hidden inside a folded entry. */
    private boolean foldedAway(int index) {
        int head = heads[index];
        return head >= 0 && head != index && folded.get(head);
    }

    // ---------------------------------------------------------------- filters

    void setShownLevels(Set<LogLevel> levels) {
        shownLevels = levels.isEmpty() ? EnumSet.noneOf(LogLevel.class) : EnumSet.copyOf(levels);
        refilter();
    }

    void setSearch(@Nullable TextMatcher matcher, boolean only) {
        search = matcher;
        onlyMatching = only && matcher != null;
        refilter();
    }

    @Nullable TextMatcher search() {
        return search;
    }

    boolean matches(int index) {
        TextMatcher matcher = search;
        if (matcher == null) {
            return false;
        }
        try {
            return !matcher.matches(lines.get(index)).isEmpty();
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean levelShown(int index) {
        if (shownLevels.size() < LEVELS.length) {
            LogLevel level = level(index);
            return level != null && shownLevels.contains(level);
        }
        return true;
    }

    /**
     * Whether a line is shown; counts it among the matches on the way. A folded entry still counts its
     * matches; with only matching lines shown, folding steps aside so none of them is hidden.
     */
    private boolean passes(int index) {
        if (!levelShown(index)) {
            return false;
        }
        if (search != null) {
            boolean match = matches(index);
            if (match) {
                matchingCount++;
            }
            if (onlyMatching) {
                return match;
            }
        }
        return !foldedAway(index);
    }

    /**
     * The next line, after or before {@code from}, that holds the search and that the level filter lets
     * through, folded away or not; goes round the end. -1 when there is none.
     */
    int nextMatch(int from, int direction) {
        int size = lines.size();
        if (search == null || size == 0) {
            return -1;
        }
        for (int k = 1; k <= size; k++) {
            int index = Math.floorMod(from + direction * k, size);
            if (levelShown(index) && matches(index)) {
                return index;
            }
        }
        return -1;
    }

    private void refilter() {
        visibleCount = 0;
        matchingCount = 0;
        for (int i = 0; i < lines.size(); i++) {
            if (passes(i)) {
                addVisible(i);
            }
        }
    }

    private void addVisible(int index) {
        if (visibleCount == visible.length) {
            visible = Arrays.copyOf(visible, visible.length * 2);
        }
        visible[visibleCount++] = index;
    }

    int visibleCount() {
        return visibleCount;
    }

    /** The line shown at a row of the view. */
    int lineAt(int row) {
        return visible[row];
    }

    /** The row a line is shown at, or -1 when it is not shown. */
    int exactRowOf(int line) {
        int row = rowOf(line);
        return row >= 0 && visible[row] == line ? row : -1;
    }

    /** The row a line is shown at, or the nearest row after it; -1 when there is none. */
    int rowOf(int line) {
        int low = 0;
        int high = visibleCount - 1;
        while (low <= high) {
            int mid = (low + high) >>> 1;
            if (visible[mid] < line) {
                low = mid + 1;
            } else {
                high = mid - 1;
            }
        }
        return low < visibleCount ? low : -1;
    }

    /** Lines among those let through by the level filter that hold the search. */
    int matchingCount() {
        return matchingCount;
    }
}
