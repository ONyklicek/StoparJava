package cz.nyoncode.stopar.formats.support;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.util.CancelledException;

import java.io.IOException;
import java.nio.file.FileSystemException;

/**
 * Turns whatever a damaged document throws into an {@link ExtractionFailedException} with a message
 * for the user — without swallowing what is not the document's fault. The sink's own exceptions
 * (the engine stopping a run, a query taking too long) and cancellation pass through untouched,
 * and so does a file system error, which the engine explains better than "damaged" could.
 */
public final class Guard {

    /** A read that hands its blocks to the given sink. */
    @FunctionalInterface
    public interface Read {
        void run(BlockSink sink) throws IOException;
    }

    private Guard() {
    }

    /**
     * Runs a read.
     *
     * @param damaged the message when the document turns out to be damaged
     */
    public static void run(String damaged, BlockSink sink, Read read) throws IOException {
        WatchedSink watched = new WatchedSink(sink);
        try {
            read.run(watched);
        } catch (ExtractionFailedException | FileSystemException e) {
            throw e;
        } catch (IOException e) {
            throw new ExtractionFailedException(damaged, e);
        } catch (RuntimeException e) {
            if (e instanceof CancelledException || e == watched.thrown) {
                throw e;
            }
            throw new ExtractionFailedException(damaged, e);
        } catch (StackOverflowError e) {
            // Nesting deep enough to exhaust the stack is a hostile or broken file, not a program fault.
            throw new ExtractionFailedException(damaged, e);
        }
    }

    /** Remembers what the real sink threw, so it can be told apart from the document's own failures. */
    private static final class WatchedSink implements BlockSink {
        private final BlockSink sink;
        private @Nullable RuntimeException thrown;

        WatchedSink(BlockSink sink) {
            this.sink = sink;
        }

        @Override
        public void accept(String location, String text) {
            try {
                sink.accept(location, text);
            } catch (RuntimeException e) {
                thrown = e;
                throw e;
            }
        }
    }
}
