package cz.nyoncode.stopar.core.update;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

/** One release as the server describes it. */
@Immutable
public final class Release {

    private final String version;
    private final String url;
    private final long size;
    private final String sha256;
    private final @Nullable String notes;

    public Release(String version, String url, long size, String sha256, @Nullable String notes) {
        this.version = version;
        this.url = url;
        this.size = size;
        this.sha256 = sha256;
        this.notes = notes;
    }

    public String version() {
        return version;
    }

    public String url() {
        return url;
    }

    public long size() {
        return size;
    }

    public String sha256() {
        return sha256;
    }

    public @Nullable String notes() {
        return notes;
    }

    /** What the status bar offers to do, in one line. */
    public String caption() {
        return "Je k dispozici verze " + version;
    }
}
