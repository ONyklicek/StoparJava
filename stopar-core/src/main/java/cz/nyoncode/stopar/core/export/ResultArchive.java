package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.io.FileInput;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Locations;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.Lists;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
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

    /** What was searched for, when and where, and where each packed file came from. */
    public static final String RECORD_NAME = "zaznam-hledani.txt";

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

    /** Writes the archive without a record of the search; see the full overload. */
    public static Report write(Path target, List<FileResult> results, List<String> roots, boolean withList,
                               boolean allHits, boolean withText, CancellationToken token, Progress progress)
            throws IOException {
        return write(target, results, roots, withList, allHits, withText, null, token, progress);
    }

    /**
     * Writes the archive.
     *
     * <p>A ZIP that was found only for what is inside it is not packed whole: the files in it that
     * matched are taken out and packed on their own, under a folder named after the archive. Packing
     * a 2 GB backup because one file in it has the word in it is not what anybody asked for.
     *
     * @param roots    the folders the search walked; entry paths are relative to them
     * @param withList whether the archive also carries the list of findings as CSV
     * @param search   what was searched for; when given, the archive carries a record of the search
     *                 with the place each packed file came from
     * @throws IOException                                     when the archive itself cannot be written
     * @throws cz.nyoncode.stopar.core.util.CancelledException when cancelled; nothing is left behind
     */
    public static Report write(Path target, List<FileResult> results, List<String> roots, boolean withList,
                               boolean allHits, boolean withText, @Nullable SearchOptions search,
                               CancellationToken token, Progress progress) throws IOException {
        Path absolute = target.toAbsolutePath();
        Path folder = absolute.getParent();
        Path temporary = folder == null
                ? Files.createTempFile("stopar-", ".part")
                : Files.createTempFile(folder, ".stopar-", ".part");

        List<ScanError> skipped = new ArrayList<>();
        List<String[]> packedFrom = new ArrayList<>();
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

                    List<String> entries = entriesOnly(result);
                    if (!entries.isEmpty()) {
                        Packed taken = packEntries(zip, result, entries, roots, tops, used, buffer, token, skipped, packedFrom,
                                search == null ? Long.MAX_VALUE : search.getMaxFileSizeBytes());
                        packed += taken.files;
                        bytes += taken.bytes;
                        continue;
                    }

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
                    long time = modifiedTime(source);
                    if (time != FileResult.UNKNOWN_TIME) {
                        entry.setTime(time);
                    }

                    try (InputStream input = in) {
                        zip.putNextEntry(entry);
                        long written = copy(input, zip, buffer, token);
                        if (written >= 0) {
                            packed++;
                            packedFrom.add(new String[] {name, result.fullPath()});
                        } else {
                            // An entry cannot be taken back out of a ZIP stream once started; what was
                            // read stays, and the list says the file is not whole.
                            written = -written - 1;
                            skipped.add(new ScanError(result.fullPath(),
                                    "Soubor se nepodařilo přečíst celý, v archivu je jen jeho část."));
                        }
                        bytes += written;
                        zip.closeEntry();
                    }
                }

                // Named after the files: a found file called nalezy.csv keeps its name, the list is renumbered.
                String listName = withList ? unique(LIST_NAME, used) : null;
                String recordName = search == null ? null : unique(RECORD_NAME, used);
                if (listName != null) {
                    zip.putNextEntry(new ZipEntry(listName));
                    new CsvResultWriter().write(ExportTable.of(results, allHits, withText), new NonClosing(zip));
                    zip.closeEntry();
                }
                if (recordName != null) {
                    zip.putNextEntry(new ZipEntry(recordName));
                    zip.write(SearchRecord.text(search, results.size(), packedFrom, skipped, listName)
                            .getBytes(StandardCharsets.UTF_8));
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

    /** How much one archive gave. */
    private static final class Packed {
        int files;
        long bytes;
    }

    /**
     * The files inside an archive that matched, when nothing about the archive itself did — not its
     * name and not the name of its folder. Empty otherwise: then the archive is what was found.
     */
    static List<String> entriesOnly(FileResult result) {
        Set<String> entries = new LinkedHashSet<>();
        for (Occurrence occurrence : result.occurrences()) {
            String entry = Locations.archiveEntry(occurrence.location());
            if (entry == null) {
                return Collections.emptyList();
            }
            entries.add(entry);
        }
        return new ArrayList<>(entries);
    }

    /** Takes the matched files out of the archive into {@code <archive name> (zip)/<path inside>}. */
    private static Packed packEntries(ZipOutputStream zip, FileResult result, List<String> entries, List<String> roots,
                                      Map<String, String> tops, Set<String> used, byte[] buffer, CancellationToken token,
                                      List<ScanError> skipped, List<String[]> packedFrom,
                                      long maxEntryBytes) throws IOException {
        Packed packed = new Packed();
        Path source = Paths.get(result.fullPath());
        String folder = archiveFolder(entryName(result.fullPath(), roots, tops));
        long time = modifiedTime(source);

        RandomInput input;
        try {
            input = new FileInput(source);
        } catch (NoSuchFileException e) {
            skipped.add(new ScanError(result.fullPath(), "Soubor už neexistuje."));
            return packed;
        } catch (IOException | SecurityException e) {
            skipped.add(new ScanError(result.fullPath(), SearchEngine.describe(e)));
            return packed;
        }
        try (RandomInput file = input) {
            ZipArchive archive;
            try {
                archive = ZipArchive.open(file);
            } catch (IOException | RuntimeException e) {
                skipped.add(new ScanError(result.fullPath(), "Archiv se nepodařilo otevřít."));
                return packed;
            }
            for (String path : entries) {
                token.throwIfCancelled();
                String origin = result.fullPath() + " → " + path;
                ZipArchive.Entry inside = archive.entry(path);
                if (inside == null) {
                    skipped.add(new ScanError(origin, "Soubor v archivu už není."));
                    continue;
                }
                // A name can match on an entry the search never read because of its size; unpacking it
                // could be a 50 GB run of zeros packed into a few megabytes.
                if (inside.size() > maxEntryBytes) {
                    skipped.add(new ScanError(origin, "Soubor v archivu je větší než " + (maxEntryBytes >> 20)
                            + " MB (limit hledání), nezabalil se."));
                    continue;
                }
                InputStream in;
                try {
                    in = archive.open(inside);
                } catch (IOException | RuntimeException e) {
                    skipped.add(new ScanError(origin, inside.isEncrypted()
                            ? "Soubor v archivu je chráněný heslem." : "Soubor v archivu se nepodařilo rozbalit."));
                    continue;
                }
                String name = unique(join(folder, path), used);
                ZipEntry entry = new ZipEntry(name);
                if (time != FileResult.UNKNOWN_TIME) {
                    entry.setTime(time);
                }
                // No more than the archive says the file holds: one that unpacks into far more than it
                // declares is damaged or built to fill the disk, and stops at the declared size.
                try (InputStream stream = new Declared(in, inside.size())) {
                    zip.putNextEntry(entry);
                    long written = copy(stream, zip, buffer, token);
                    if (written >= 0) {
                        packed.files++;
                        packedFrom.add(new String[] {name, origin});
                    } else {
                        written = -written - 1;
                        skipped.add(new ScanError(origin, written >= inside.size() && inside.size() >= 0
                                ? "Soubor v archivu je po rozbalení větší, než archiv uvádí – je poškozený, "
                                + "zabalena je jen jeho uvedená velikost."
                                : "Soubor se nepodařilo rozbalit celý, v archivu je jen jeho část."));
                    }
                    packed.bytes += written;
                    zip.closeEntry();
                }
            }
        }
        return packed;
    }

    /** {@code projekty/zalohy.zip} becomes the folder {@code projekty/zalohy (zip)}. */
    static String archiveFolder(String archiveEntryName) {
        String name = archiveEntryName;
        if (Texts.endsWithIgnoreCase(name, ".zip")) {
            name = name.substring(0, name.length() - 4);
        }
        return name + " (zip)";
    }

    /** A path from inside an archive under a folder of this archive, with nothing that climbs out of it. */
    static String join(String folder, String inside) {
        StringBuilder name = new StringBuilder(folder);
        for (String segment : inside.split("[\\\\/]+")) {
            if (isDotSegment(segment)) {
                continue;
            }
            name.append('/').append(safeSegment(segment));
        }
        return name.toString();
    }

    /**
     * Copies everything; the count of bytes, or {@code -(count + 1)} when reading failed part-way.
     *
     * @throws IOException when the archive being written fails
     */
    private static long copy(InputStream input, ZipOutputStream zip, byte[] buffer, CancellationToken token)
            throws IOException {
        long written = 0;
        while (true) {
            int n;
            try {
                n = input.read(buffer);
            } catch (IOException e) {
                return -written - 1;
            }
            if (n < 0) {
                return written;
            }
            token.throwIfCancelled();
            zip.write(buffer, 0, n);
            written += n;
        }
    }

    private static long modifiedTime(Path source) {
        try {
            FileTime modified = Files.getLastModifiedTime(source);
            return modified.toMillis();
        } catch (IOException | RuntimeException e) {
            // the entry keeps the time of packing
            return FileResult.UNKNOWN_TIME;
        }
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
            if (isDotSegment(segment)) {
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
        // Windows drops trailing dots and spaces, so "..." or ".. ." would be read as a step up: never
        // let a segment of nothing but dots through, whatever else a name inside an archive tries.
        if (result.isEmpty() || isOnlyDots(result)) {
            return "_";
        }
        // "a." and "a" are one name to Windows; the trailing dot would make two entries collide on unpacking.
        int end = result.length();
        while (end > 0 && (result.charAt(end - 1) == '.' || result.charAt(end - 1) == ' ')) {
            end--;
        }
        result = result.substring(0, end);
        // CON, NUL, COM1 … are devices, not files, even as CON.txt.
        int dot = result.indexOf('.');
        String stem = (dot < 0 ? result : result.substring(0, dot)).toUpperCase(java.util.Locale.ROOT);
        if (RESERVED.contains(stem)) {
            result = "_" + result;
        }
        // Longer than a file system takes: cut in the middle, the extension kept.
        if (result.length() > MAX_SEGMENT) {
            int ext = result.lastIndexOf('.');
            String extension = ext > 0 && result.length() - ext <= 16 ? result.substring(ext) : "";
            result = result.substring(0, MAX_SEGMENT - extension.length()) + extension;
        }
        return result;
    }

    /** Names Windows keeps for devices. */
    private static final Set<String> RESERVED = new HashSet<>(java.util.Arrays.asList(
            "CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9", "CONIN$", "CONOUT$"));

    /** Below the 255 a segment may have, with room for a " (2)" when two names meet. */
    private static final int MAX_SEGMENT = 200;

    /**
     * A segment that means "this folder" or "the folder above" — also once trimmed, as {@code " .."}
     * is after {@link #safeSegment}. Left out of a path rather than written into it.
     */
    static boolean isDotSegment(String segment) {
        String trimmed = Texts.trim(segment);
        return trimmed.isEmpty() || trimmed.equals(".") || trimmed.equals("..");
    }

    private static boolean isOnlyDots(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) != '.') {
                return false;
            }
        }
        return true;
    }

    /** A stream that fails once it gives more than {@code limit} bytes. */
    private static final class Declared extends java.io.FilterInputStream {
        private final long limit;
        private long read;

        Declared(InputStream in, long limit) {
            super(in);
            this.limit = Math.max(0, limit);
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            int n = read(one, 0, 1);
            return n <= 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (read >= limit) {
                // Exactly the declared size is fine; one byte more is not.
                if (super.read() < 0) {
                    return -1;
                }
                throw new IOException("Entry larger than declared");
            }
            int n = super.read(b, off, (int) Math.min(len, limit - read));
            if (n > 0) {
                read += n;
            }
            return n;
        }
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
