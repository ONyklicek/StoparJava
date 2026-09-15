package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.io.FileInput;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.Lists;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Packs the files a search found into one ZIP archive, so they can be handed on or taken along.
 *
 * <p>Inside the archive every file keeps its place relative to the folder it was found under — with
 * several folders searched, each gets its own top-level folder named after it — so two
 * {@code smlouva.docx} from two different clients stay two files. A file that has gone missing or
 * cannot be read since the search is listed, not silently left out, and the archive is written
 * under a temporary name first, so an interrupted run never leaves half an archive behind.
 */
public final class ResultArchive {

    /** The list of findings written into the archive beside the files. */
    public static final String LIST_NAME = "nalezy.csv";

    /** Where files from outside every searched folder go. */
    static final String OUTSIDE = "ostatní";

    private ResultArchive() {
    }

    /** Progress of packing: how many files are done out of how many, and which one is next. */
    @FunctionalInterface
    public interface Progress {
        void file(int done, int total, String path);
    }

    /** What went into the archive and what did not. */
    @Immutable
    public static final class Report {
        private final int files;
        private final long bytes;
        private final List<ScanError> skipped;

        Report(int files, long bytes, List<ScanError> skipped) {
            this.files = files;
            this.bytes = bytes;
            this.skipped = Lists.copyOf(skipped);
        }

        /** Files packed. */
        public int files() {
            return files;
        }

        /** Their total size before compression. */
        public long bytes() {
            return bytes;
        }

        /** Files that could not be packed, with the reason. */
        public List<ScanError> skipped() {
            return skipped;
        }
    }

    /**
     * Writes the archive.
     *
     * @param roots    the folders the search walked; entry paths are relative to them
     * @param withList whether the archive also carries the list of findings as CSV
     * @throws IOException                                     when the archive itself cannot be written
     * @throws cz.nyoncode.stopar.core.util.CancelledException when cancelled; nothing is left behind
     */
    public static Report write(Path target, List<FileResult> results, List<String> roots, boolean withList,
                               boolean allHits, boolean withText, CancellationToken token, Progress progress)
            throws IOException {
        Path absolute = target.toAbsolutePath();
        Path folder = absolute.getParent();
        Path temporary = folder == null
                ? Files.createTempFile("stopar-", ".part")
                : Files.createTempFile(folder, ".stopar-", ".part");

        List<ScanError> skipped = new ArrayList<>();
        int packed = 0;
        long bytes = 0;

        try {
            Map<String, String> tops = topFolders(roots);
            Set<String> used = new HashSet<>();
            byte[] buffer = new byte[65536];

            try (OutputStream file = Files.newOutputStream(temporary);
                 ZipOutputStream zip = new ZipOutputStream(file)) {

                int done = 0;
                for (FileResult result : results) {
                    token.throwIfCancelled();
                    progress.file(done, results.size(), result.fullPath());
                    done++;

                    Path source = Paths.get(result.fullPath());
                    InputStream in;
                    try {
                        // Read the way the search reads: a big file is not held open while it is compressed.
                        in = new FileInput(source).stream();
                    } catch (NoSuchFileException e) {
                        skipped.add(new ScanError(result.fullPath(), "Soubor už neexistuje."));
                        continue;
                    } catch (IOException | SecurityException e) {
                        skipped.add(new ScanError(result.fullPath(), SearchEngine.describe(e)));
                        continue;
                    }

                    String name = unique(entryName(result.fullPath(), roots, tops), used);
                    ZipEntry entry = new ZipEntry(name);
                    try {
                        FileTime modified = Files.getLastModifiedTime(source);
                        entry.setTime(modified.toMillis());
                    } catch (IOException e) {
                        // the entry keeps the time of packing
                    }

                    try (InputStream input = in) {
                        zip.putNextEntry(entry);
                        long written = 0;
                        try {
                            int n;
                            while ((n = input.read(buffer)) > 0) {
                                token.throwIfCancelled();
                                zip.write(buffer, 0, n);
                                written += n;
                            }
                            packed++;
                        } catch (IOException e) {
                            // An entry cannot be taken back out of a ZIP stream once started; what was
                            // read stays, and the list says the file is not whole.
                            skipped.add(new ScanError(result.fullPath(),
                                    "Soubor se nepodařilo přečíst celý, v archivu je jen jeho část."));
                        }
                        bytes += written;
                        zip.closeEntry();
                    }
                }

                if (withList) {
                    zip.putNextEntry(new ZipEntry(unique(LIST_NAME, used)));
                    new CsvResultWriter().write(ExportTable.of(results, allHits, withText), new NonClosing(zip));
                    zip.closeEntry();
                }
                progress.file(results.size(), results.size(), "");
            }
            Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return new Report(packed, bytes, skipped);
    }

    /**
     * The top-level folder for each root. With one folder searched there is none — the archive opens
     * straight onto what was found; with several, each is named after its last segment, numbered when
     * two share a name.
     */
    static Map<String, String> topFolders(List<String> roots) {
        Map<String, String> tops = new HashMap<>();
        if (roots.size() <= 1) {
            for (String root : roots) {
                tops.put(root, "");
            }
            return tops;
        }
        Set<String> taken = new HashSet<>();
        for (String root : roots) {
            String base = safeSegment(lastSegment(root));
            String candidate = base;
            int number = 2;
            while (!taken.add(candidate.toLowerCase(Locale.ROOT))) {
                candidate = base + " (" + number++ + ")";
            }
            tops.put(root, candidate);
        }
        return tops;
    }

    /** Where a file goes inside the archive. */
    static String entryName(String path, List<String> roots, Map<String, String> tops) {
        String root = SearchOptions.rootFor(roots, path);
        String relative;
        String top;
        if (root.isEmpty()) {
            top = OUTSIDE;
            relative = lastSegment(path);
        } else {
            top = tops.containsKey(root) ? tops.get(root) : "";
            relative = path.substring(root.length());
        }
        StringBuilder name = new StringBuilder();
        if (!top.isEmpty()) {
            name.append(top).append('/');
        }
        for (String segment : relative.split("[\\\\/]+")) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                continue;
            }
            if (name.length() > 0 && name.charAt(name.length() - 1) != '/') {
                name.append('/');
            }
            name.append(safeSegment(segment));
        }
        return name.length() == 0 ? safeSegment(lastSegment(path)) : name.toString();
    }

    /** The same path twice — possible with odd roots — gets a number before its extension. */
    static String unique(String name, Set<String> used) {
        if (used.add(name.toLowerCase(Locale.ROOT))) {
            return name;
        }
        int slash = name.lastIndexOf('/');
        int dot = name.lastIndexOf('.');
        String stem = dot > slash + 1 ? name.substring(0, dot) : name;
        String extension = dot > slash + 1 ? name.substring(dot) : "";
        for (int n = 2; ; n++) {
            String candidate = stem + " (" + n + ")" + extension;
            if (used.add(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
        }
    }

    private static String lastSegment(String path) {
        String trimmed = path;
        while (trimmed.length() > 1 && (trimmed.endsWith("\\") || trimmed.endsWith("/"))) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        int slash = Math.max(trimmed.lastIndexOf('\\'), trimmed.lastIndexOf('/'));
        String segment = trimmed.substring(slash + 1);
        // A drive root such as "S:" names the drive.
        return segment.endsWith(":") ? segment.substring(0, segment.length() - 1) : segment;
    }

    /** No characters a file system would refuse when the archive is unpacked. */
    private static String safeSegment(String segment) {
        StringBuilder sb = new StringBuilder(segment.length());
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            sb.append(c < 0x20 || "<>:\"|?*".indexOf(c) >= 0 ? '_' : c);
        }
        String result = Texts.trim(sb.toString());
        return result.isEmpty() ? "_" : result;
    }

    /** Lets a writer flush into the archive without closing it. */
    private static final class NonClosing extends OutputStream {
        private final OutputStream out;

        NonClosing(OutputStream out) {
            this.out = out;
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            out.flush();
        }

        @Override
        public void close() throws IOException {
            out.flush();
        }
    }
}
