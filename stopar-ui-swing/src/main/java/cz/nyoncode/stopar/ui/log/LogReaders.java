package cz.nyoncode.stopar.ui.log;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.Iterator;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/** Finds the log reader on the class path, once. */
public final class LogReaders {

    private static volatile boolean looked;
    private static volatile @Nullable LogReader found;

    private LogReaders() {
    }

    /** The log reader, or null when the stopar-log module is not there. */
    public static @Nullable LogReader get() {
        if (!looked) {
            synchronized (LogReaders.class) {
                if (!looked) {
                    found = load();
                    looked = true;
                }
            }
        }
        return found;
    }

    private static @Nullable LogReader load() {
        try {
            Iterator<LogReader> readers = ServiceLoader.load(LogReader.class, LogReaders.class.getClassLoader()).iterator();
            return readers.hasNext() ? readers.next() : null;
        } catch (ServiceConfigurationError | LinkageError e) {
            return null;
        }
    }
}
