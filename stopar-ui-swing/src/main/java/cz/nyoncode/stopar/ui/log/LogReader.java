package cz.nyoncode.stopar.ui.log;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;

import java.awt.Window;
import java.nio.file.Path;
import java.util.List;

/**
 * The log reader as the search window sees it. It lives in its own module (stopar-log), found through
 * {@link java.util.ServiceLoader} ({@code META-INF/services/cz.nyoncode.stopar.ui.log.LogReader}), so the
 * window builds without it and simply offers no reader when it is missing.
 */
public interface LogReader {

    /** Whether a found file is worth offering the reader for: a text file read as lines. */
    boolean suits(FileResult file);

    /**
     * Opens a reader on a file.
     *
     * @param search what to mark and jump to first, as the search typed it; null for nothing
     * @param line   the line to show first, 0 for the end of the file
     */
    void open(@Nullable Window owner, Path path, @Nullable String search, int line);

    /** Asks for a file and opens a reader on it. */
    void choose(@Nullable Window owner);

    /** Opens readers on their own, without the search window: closing the last one ends the program. */
    void openStandalone(List<Path> paths);
}
