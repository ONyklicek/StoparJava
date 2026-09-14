package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.io.RandomInput;

import java.io.IOException;
import java.util.Set;

/**
 * Turns one kind of file into located blocks of text. Implementations are found with
 * {@link java.util.ServiceLoader} ({@code META-INF/services/cz.nyoncode.stopar.core.extract.DocumentReader}),
 * so a format is added or replaced by adding or replacing a module.
 *
 * <p>A reader works off the input and hands back bounded blocks rather than holding a file whole.
 * It must be stateless and safe to call from several threads at once.
 */
public interface DocumentReader {

    /** Short identifier for diagnostics: {@code "pdf"}, {@code "ooxml"}. */
    String id();

    /** Lower-case extensions with their dot that this reader handles. */
    Set<String> extensions();

    /** When two readers claim one extension, the higher priority wins. The built-in readers have 0. */
    default int priority() {
        return 0;
    }

    /**
     * Whether the engine should retry a file this reader failed on with the crude byte scan. Right
     * for binary formats whose text is mostly stored as plain characters (.doc, .xls); wrong for
     * compressed ones, where the scan finds nothing and only adds noise.
     */
    default boolean hasBinaryFallback(String extension) {
        return false;
    }

    /**
     * Reads the document and hands every block with text in it to the sink.
     *
     * @param extension lower-case extension with its dot, one of {@link #extensions()}
     * @throws ExtractionFailedException when the file is damaged, locked or holds no text, with a
     *                                   message fit for the user
     * @throws IOException               when the bytes cannot be read
     */
    void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException;
}
