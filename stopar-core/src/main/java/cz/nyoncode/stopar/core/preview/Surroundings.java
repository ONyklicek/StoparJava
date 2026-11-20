package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.util.Lists;

import java.util.List;

/** What sits around a match in the file it came out of. */
@Immutable
public final class Surroundings {

    public static final Surroundings NONE = new Surroundings(Lists.of(), Lists.of(), false);

    private final List<TextBlock> before;
    private final List<TextBlock> after;
    private final boolean truncated;
    private final @Nullable SourceSlice source;

    public Surroundings(List<TextBlock> before, List<TextBlock> after, boolean truncated) {
        this.before = Lists.copyOf(before);
        this.after = Lists.copyOf(after);
        this.truncated = truncated;
        this.source = null;
    }

    /** The surroundings of a match in a text file: its own lines rather than blocks. */
    public Surroundings(SourceSlice source) {
        this.before = Lists.of();
        this.after = Lists.of();
        this.truncated = source.truncated();
        this.source = source;
    }

    /** The file's own lines around the match, when it is a text file read that way; otherwise null. */
    public @Nullable SourceSlice source() {
        return source;
    }

    public List<TextBlock> before() {
        return before;
    }

    public List<TextBlock> after() {
        return after;
    }

    /**
     * Whether the file carries on past what was read. The panel never says so — four blocks either
     * side are plainly a peephole — but the detached window reads as far as it can and would
     * otherwise look like the whole file.
     */
    public boolean truncated() {
        return truncated;
    }

    public boolean isEmpty() {
        return source == null && before.isEmpty() && after.isEmpty();
    }

    public int blocks() {
        SourceSlice lines = source;
        return lines != null ? Math.max(0, lines.lines().size() - 1) : before.size() + after.size();
    }

    /** The same neighbourhood cut back to {@code radius} blocks either side. */
    public Surroundings narrowed(int radius) {
        if (source != null) {
            return this;
        }
        if (before.size() <= radius && after.size() <= radius) {
            return this;
        }
        List<TextBlock> kept = before.subList(Math.max(0, before.size() - radius), before.size());
        return new Surroundings(kept, after.subList(0, Math.min(radius, after.size())), true);
    }
}
