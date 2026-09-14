package cz.nyoncode.stopar.core.export;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Writes an export table in one file format. Implementations are found with
 * {@link java.util.ServiceLoader} ({@code META-INF/services/cz.nyoncode.stopar.core.export.ResultWriter})
 * and chosen by {@link #id()}.
 */
public interface ResultWriter {

    /** {@code "csv"}, {@code "xlsx"}. */
    String id();

    /** The extension with its dot, for the save dialog. */
    String extension();

    /** What the save dialog calls the format: "CSV pro Excel". */
    String description();

    /** Writes the table. The stream is left open; the caller closes it. */
    void write(ExportTable table, OutputStream out) throws IOException;
}
