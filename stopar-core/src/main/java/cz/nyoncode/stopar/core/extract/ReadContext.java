package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SkipReason;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;

/** What a reader may need to know about the run it is reading for. */
@Immutable
public final class ReadContext {

    /** Where a reader reports something it deliberately left unread. */
    @FunctionalInterface
    public interface Notice {
        void skipped(String reason, SkipReason kind);
    }

    private static final Notice SILENT = (reason, kind) -> {
    };

    private final SearchMode mode;
    private final boolean searchZip;
    private final int maxFileSizeMb;
    private final Notice notice;
    private final Extractors extractors;
    private final CancellationToken token;

    private ReadContext(SearchMode mode, boolean searchZip, int maxFileSizeMb, Notice notice,
                        Extractors extractors, CancellationToken token) {
        this.mode = mode;
        this.searchZip = searchZip;
        this.maxFileSizeMb = maxFileSizeMb;
        this.notice = notice;
        this.extractors = extractors;
        this.token = token;
    }

    public static ReadContext of(SearchOptions options, Extractors extractors) {
        return new ReadContext(options.getMode(), options.isSearchZip(), options.getMaxFileSizeMb(), SILENT,
                extractors, CancellationToken.none());
    }

    public ReadContext withNotice(Notice notice) {
        return new ReadContext(mode, searchZip, maxFileSizeMb, notice, extractors, token);
    }

    public ReadContext withToken(CancellationToken token) {
        return new ReadContext(mode, searchZip, maxFileSizeMb, notice, extractors, token);
    }

    public SearchMode mode() {
        return mode;
    }

    public boolean searchZip() {
        return searchZip;
    }

    public int maxFileSizeMb() {
        return maxFileSizeMb;
    }

    /** The size limit in bytes; 0 or less in megabytes means no limit. */
    public long maxFileSizeBytes() {
        return maxFileSizeMb <= 0 ? Long.MAX_VALUE : maxFileSizeMb * 1024L * 1024L;
    }

    public Notice notice() {
        return notice;
    }

    /** The registry, for containers that read their entries through the other readers. */
    public Extractors extractors() {
        return extractors;
    }

    public CancellationToken token() {
        return token;
    }
}
