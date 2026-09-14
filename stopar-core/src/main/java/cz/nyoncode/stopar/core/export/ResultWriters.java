package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.model.FileResult;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/** The export formats available on the class path, and writing one of them to a file. */
public final class ResultWriters {

    private ResultWriters() {
    }

    /** CSV first (built in), then whatever modules add. */
    public static List<ResultWriter> available() {
        List<ResultWriter> writers = new ArrayList<>();
        writers.add(new CsvResultWriter());
        for (ResultWriter writer : ServiceLoader.load(ResultWriter.class, ResultWriters.class.getClassLoader())) {
            if (!writer.id().equals("csv")) {
                writers.add(writer);
            }
        }
        return writers;
    }

    public static @Nullable ResultWriter byId(String id) {
        for (ResultWriter writer : available()) {
            if (writer.id().equalsIgnoreCase(id)) {
                return writer;
            }
        }
        return null;
    }

    /**
     * Writes the export next to the target first and moves it into place when complete, so a failure
     * never leaves half a file under the name somebody chose.
     */
    public static void write(ResultWriter writer, Path target, Iterable<FileResult> results, boolean allHits,
                             boolean withText) throws IOException {
        ExportTable table = ExportTable.of(results, allHits, withText);
        Path absolute = target.toAbsolutePath();
        Path folder = absolute.getParent();
        Path temporary = folder == null
                ? Files.createTempFile("stopar-", ".part")
                : Files.createTempFile(folder, ".stopar-", ".part");
        try {
            try (OutputStream out = Files.newOutputStream(temporary)) {
                writer.write(table, out);
            }
            Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
