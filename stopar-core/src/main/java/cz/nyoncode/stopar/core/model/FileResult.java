package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One row of the results: a file with at least one hit. Filled by one worker thread, then handed
 * over to the UI and never changed again.
 */
@NotThreadSafe
public final class FileResult {

    /** The time a file system could not tell. */
    public static final long UNKNOWN_TIME = Long.MIN_VALUE;

    private final String fullPath;
    private final String fileName;
    private final String folder;
    private final String type;
    private final long modified;
    private final long created;
    private final long sizeBytes;

    private int hitCount;
    private final List<Occurrence> occurrences = new ArrayList<>();
    private boolean nameOnly;
    private @Nullable String unreadableReason;
    private @Nullable Hit firstHit;

    public FileResult(String fullPath, String fileName, String folder, String type,
                      long modified, long created, long sizeBytes) {
        this.fullPath = fullPath;
        this.fileName = fileName;
        this.folder = folder;
        this.type = type;
        this.modified = modified;
        this.created = created;
        this.sizeBytes = sizeBytes;
    }

    public String fullPath() {
        return fullPath;
    }

    public String fileName() {
        return fileName;
    }

    public String folder() {
        return folder;
    }

    /** Lower-case extension without the dot, used for the coloured type chip. */
    public String type() {
        return type;
    }

    /** Epoch milliseconds, or {@link #UNKNOWN_TIME}. */
    public long modified() {
        return modified;
    }

    /** Epoch milliseconds, or {@link #UNKNOWN_TIME}. */
    public long created() {
        return created;
    }

    public long sizeBytes() {
        return sizeBytes;
    }

    /** Total number of matches, including those past the per-file cap. */
    public int hitCount() {
        return hitCount;
    }

    public void addHits(int count) {
        hitCount += count;
    }

    /** Blocks that contain a match, in document order. */
    public List<Occurrence> occurrences() {
        return occurrences;
    }

    /** True when the file matched by name only — nothing was read from inside. */
    public boolean nameOnly() {
        return nameOnly;
    }

    public void setNameOnly(boolean nameOnly) {
        this.nameOnly = nameOnly;
    }

    /** Why the content could not be read, when that is the reason there is no text. */
    public @Nullable String unreadableReason() {
        return unreadableReason;
    }

    public void setUnreadableReason(@Nullable String reason) {
        this.unreadableReason = reason;
    }

    public @Nullable Occurrence firstOccurrence() {
        return occurrences.isEmpty() ? null : occurrences.get(0);
    }

    /** What the grid shows instead of a snippet when nothing was read from inside. */
    public String nameOnlyNote() {
        return unreadableReason != null ? "— " + unreadableReason : "— shoda pouze v názvu souboru";
    }

    /** Every match as its own snippet, in order. Used by the grid column and the export. */
    public List<Hit> hits() {
        List<Hit> hits = new ArrayList<>();
        for (Occurrence occurrence : occurrences) {
            for (MatchSpan span : occurrence.matches()) {
                hits.add(Hit.build(occurrence.location(), occurrence.text(), span));
            }
        }
        return hits;
    }

    public @Nullable Hit firstHit() {
        if (firstHit == null) {
            Occurrence first = firstOccurrence();
            if (first != null && !first.matches().isEmpty()) {
                firstHit = Hit.build(first.location(), first.text(), first.matches().get(0));
            }
        }
        return firstHit;
    }

    public String location() {
        Hit hit = firstHit();
        return hit == null ? "" : hit.location();
    }

    public String preview() {
        Hit hit = firstHit();
        return hit == null ? "" : hit.preview();
    }

    /** How many occurrences were kept; less than the hits when the per-file cap was reached. */
    public int keptMatches() {
        int kept = 0;
        for (Occurrence occurrence : occurrences) {
            kept += occurrence.count();
        }
        return kept;
    }

    public String sizeText() {
        return formatSize(sizeBytes);
    }

    /** "512 B", "1,5 kB", "12,3 MB", "1,25 GB". */
    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double v = bytes / 1024.0;
        if (v < 1024) {
            return number("0.#", v) + " kB";
        }
        v /= 1024.0;
        if (v < 1024) {
            return number("0.#", v) + " MB";
        }
        return number("0.##", v / 1024.0) + " GB";
    }

    private static String number(String pattern, double value) {
        return new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(new Locale("cs", "CZ"))).format(value);
    }
}
