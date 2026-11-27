package cz.nyoncode.stopar.log.ui;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.ui.log.LogReader;

import java.awt.Window;
import java.nio.file.Path;
import java.util.List;

/** The log reader offered to the search window through {@link java.util.ServiceLoader}. */
public final class SwingLogReader implements LogReader {

    @Override
    public boolean suits(FileResult file) {
        return LogWindow.suits(file);
    }

    @Override
    public void open(@Nullable Window owner, Path path, @Nullable String search, int line) {
        LogWindow.open(owner, path, search, line);
    }

    @Override
    public void choose(@Nullable Window owner) {
        LogWindow.choose(owner);
    }

    @Override
    public void openStandalone(List<Path> paths) {
        LogWindow.openStandalone(paths);
    }
}
