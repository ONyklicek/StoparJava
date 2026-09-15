package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.FileInput;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.io.WindowsErrors;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Locations;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.ScanPhase;
import cz.nyoncode.stopar.core.model.ScanProgress;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SearchSummary;
import cz.nyoncode.stopar.core.model.SkipReason;
import cz.nyoncode.stopar.core.query.Query;
import cz.nyoncode.stopar.core.query.QueryMatcher;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.core.util.FileNames;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * Walks the tree, then searches. Collecting the file list first costs one extra pass but buys a
 * determinate progress bar, which is worth far more on a slow network share than the pass costs.
 */
@ThreadSafe
public final class SearchEngine {

    /** Blocks are kept whole with every match position; this caps what one occurrence carries. */
    static final int MAX_BLOCK_CHARS = 4000;

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    /** What a file another program has open or locked is explained as. */
    private static final String HELD = "Soubor je právě otevřený v jiném programu.";

    /** The longest single file or folder name NTFS takes, in UTF-16 units. */
    private static final int MAX_NAME = 255;

    private final Extractors extractors;

    public SearchEngine() {
        this(Extractors.standard());
    }

    public SearchEngine(Extractors extractors) {
        this.extractors = extractors;
    }

    /**
     * Where a worker sends everything that is not a hit. The counts are kept apart so the status line
     * can tell "three files could not be read" from "three files were too big to look inside".
     */
    private static final class Problems {
        private final SearchListener listener;
        private final AtomicInteger errors = new AtomicInteger();
        private final AtomicInteger tooBig = new AtomicInteger();
        private final AtomicInteger tooSlow = new AtomicInteger();

        Problems(SearchListener listener) {
            this.listener = listener;
        }

        void error(String path, String reason) {
            errors.incrementAndGet();
            listener.errorFound(new ScanError(path, reason));
        }

        void tooBigToRead(String path, String reason) {
            tooBig.incrementAndGet();
            listener.errorFound(new ScanError(path, reason));
        }

        void tooSlowToFinish(String path, String reason) {
            tooSlow.incrementAndGet();
            listener.errorFound(new ScanError(path, reason));
        }
    }

    /** Runs a search on the calling thread, using worker threads for the files. */
    public SearchSummary run(SearchOptions options, CancellationToken token, SearchListener listener) {
        Problems problems = new Problems(listener);

        List<Path> files;
        try {
            files = enumerate(options, token, problems, listener);
        } catch (CancelledException e) {
            listener.progressChanged(new ScanProgress(ScanPhase.CANCELLED, 0, 0, ""));
            return new SearchSummary(0, 0, problems.errors.get(), true, problems.tooBig.get(), problems.tooSlow.get());
        }

        // What only the file-name mode has is a whole to describe: there the mask is the name from first
        // character to last, so faktura*2026*.pdf has to end in .pdf.
        boolean nameMask = options.getMode() == SearchMode.FILE_NAMES;

        List<String> terms = options.termList();
        Query composed = options.getComposed();
        TextMatcher matcher;
        if (composed != null && !composed.isEmpty()) {
            matcher = new QueryMatcher(composed, options);
        } else if (terms.size() > 1) {
            matcher = new TermMatcher(options, nameMask);
        } else {
            matcher = new ExpressionMatcher(options.forTerm(terms.size() == 1 ? terms.get(0) : options.getQuery()), nameMask);
        }

        List<String> roots = options.rootList();
        AtomicInteger processed = new AtomicInteger();
        AtomicInteger matched = new AtomicInteger();
        AtomicInteger next = new AtomicInteger();
        int total = files.size();

        listener.progressChanged(new ScanProgress(ScanPhase.SEARCHING, 0, total, ""));

        Runnable worker = () -> {
            while (!token.isCancelled()) {
                int index = next.getAndIncrement();
                if (index >= total) {
                    return;
                }
                Path path = files.get(index);
                try {
                    FileResult result = inspect(path, options, roots, matcher, token, problems);
                    if (result != null) {
                        matched.incrementAndGet();
                        listener.resultFound(result);
                    }
                } catch (CancelledException e) {
                    return;
                } catch (RuntimeException e) {
                    problems.error(path.toString(), describe(e));
                } finally {
                    int done = processed.incrementAndGet();
                    listener.progressChanged(new ScanProgress(ScanPhase.SEARCHING, done, total, path.toString()));
                }
            }
        };

        int threads = Math.max(1, Math.min(options.getMaxDegreeOfParallelism(), Math.max(1, total)));
        List<Thread> workers = new ArrayList<>(threads);
        for (int i = 0; i < threads; i++) {
            Thread thread = new Thread(worker, "stopar-search-" + (i + 1));
            thread.setDaemon(true);
            workers.add(thread);
            thread.start();
        }
        boolean interrupted = false;
        for (Thread thread : workers) {
            boolean joined = false;
            while (!joined) {
                try {
                    thread.join();
                    joined = true;
                } catch (InterruptedException e) {
                    // Stop the workers and wait for them all the same; the flag is restored at the end.
                    token.cancel();
                    interrupted = true;
                }
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }

        boolean cancelled = token.isCancelled();
        listener.progressChanged(new ScanProgress(cancelled ? ScanPhase.CANCELLED : ScanPhase.FINISHED, processed.get(), total, ""));
        return new SearchSummary(processed.get(), matched.get(), problems.errors.get(), cancelled,
                problems.tooBig.get(), problems.tooSlow.get());
    }

    // ---------------------------------------------------------------- walking the tree

    /** Iterative on purpose: one unreadable folder must not take the whole walk down. */
    private List<Path> enumerate(SearchOptions options, CancellationToken token, Problems problems, SearchListener listener) {
        List<Path> files = new ArrayList<>();
        Set<String> excluded = options.excludedFolderSet();
        List<Pattern> excludedFiles = options.excludedFileMasks();
        Set<String> wanted = options.extensionSet();

        // An archive nobody is going to open should not sit in the progress bar either.
        boolean skipArchives = options.getMode() == SearchMode.CONTENT && !options.isSearchZip();

        Deque<Path> stack = new ArrayDeque<>();

        // Every folder that was asked for, and every one that could not be opened is said so: with two
        // shares listed, one of them being down is exactly the case where half a result set would
        // otherwise pass for the whole of it.
        for (String folder : options.rootList()) {
            try {
                Path root = Paths.get(folder);
                if (!Files.isDirectory(root)) {
                    problems.error(folder, "Složka neexistuje nebo není dostupná.");
                    continue;
                }
                stack.push(root.toAbsolutePath());
            } catch (RuntimeException e) {
                problems.error(folder, "Složka neexistuje nebo není dostupná.");
            }
        }

        while (!stack.isEmpty()) {
            token.throwIfCancelled();
            Path directory = stack.pop();

            List<Path> children = new ArrayList<>();
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
                for (Path entry : entries) {
                    BasicFileAttributes attributes;
                    try {
                        attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    } catch (IOException | RuntimeException e) {
                        continue;
                    }
                    String name = entry.getFileName().toString();
                    if (attributes.isDirectory()) {
                        children.add(entry);
                        continue;
                    }
                    if (attributes.isSymbolicLink() && Files.isDirectory(entry)) {
                        // Junctions and symbolic links can loop a network share back onto itself.
                        continue;
                    }
                    if (!attributes.isRegularFile() && !attributes.isSymbolicLink()) {
                        continue;
                    }
                    // Office scratch files mirror the document next to them; they are noise.
                    if (name.startsWith("~$")) {
                        continue;
                    }
                    if (!options.isIncludeHidden() && isHidden(entry, name)) {
                        continue;
                    }
                    String extension = FileNames.lowerExtension(name);
                    if (wanted != null && !wanted.contains(extension)) {
                        continue;
                    }
                    if (skipArchives && extension.equals(".zip")) {
                        continue;
                    }
                    if (excludedFiles != null && matchesAny(excludedFiles, name)) {
                        continue;
                    }
                    files.add(entry);
                }
            } catch (IOException | RuntimeException e) {
                problems.error(directory.toString(), describe(e));
                continue;
            }

            listener.progressChanged(new ScanProgress(ScanPhase.ENUMERATING, files.size(), 0, directory.toString()));

            if (!options.isIncludeSubfolders()) {
                continue;
            }
            for (Path child : children) {
                String name = child.getFileName().toString();
                if (isReparsePoint(child)) {
                    continue;
                }
                if (!options.isIncludeHidden() && isHidden(child, name)) {
                    continue;
                }
                if (excluded.contains(name)) {
                    continue;
                }
                stack.push(child);
            }
        }
        return files;
    }

    private static boolean matchesAny(List<Pattern> masks, String name) {
        for (Pattern mask : masks) {
            if (mask.matcher(name).matches()) {
                return true;
            }
        }
        return false;
    }

    /** A Windows junction reads as "other" rather than as a directory or a link. */
    private static boolean isReparsePoint(Path directory) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(directory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return attributes.isSymbolicLink() || attributes.isOther();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Hidden or system on Windows, a leading dot elsewhere. Reading the attributes of a file that
     * vanished mid-walk throws, and that is not worth aborting over.
     */
    private static boolean isHidden(Path entry, String name) {
        if (!WINDOWS) {
            return name.startsWith(".");
        }
        try {
            DosFileAttributes dos = Files.readAttributes(entry, DosFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return dos.isHidden() || dos.isSystem();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- one file

    private @Nullable FileResult inspect(Path path, SearchOptions options, List<String> roots, TextMatcher matcher,
                                         CancellationToken token, Problems problems) {
        token.throwIfCancelled();

        // What has been found in this file so far, when what was asked for has several parts.
        WholeFileMatcher whole = matcher instanceof WholeFileMatcher ? (WholeFileMatcher) matcher : null;
        boolean[] tally = whole == null ? null : whole.newTally();

        String name = path.getFileName().toString();
        String extension = FileNames.lowerExtension(name);
        Path parent = path.getParent();

        long modified = FileResult.UNKNOWN_TIME;
        long created = FileResult.UNKNOWN_TIME;
        long size = 0;
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            modified = attributes.lastModifiedTime().toMillis();
            created = attributes.creationTime().toMillis();
            size = attributes.size();
        } catch (IOException | RuntimeException e) {
            // The row is still worth showing; the dates stay blank.
        }

        FileResult result = new FileResult(path.toString(), name, parent == null ? "" : parent.toString(),
                extension.startsWith(".") ? extension.substring(1) : extension, modified, created, size);

        String location = path.toString();

        if (options.getMode() != SearchMode.CONTENT) {
            try {
                matchName(result, name, matcher, tally, options);
            } catch (QueryTooSlowException e) {
                problems.tooSlowToFinish(location, e.getMessage());
                return null;
            }
        }

        int nameHits = result.occurrences().size();

        if (options.getMode() != SearchMode.FILE_NAMES && extractors.canRead(extension, options)) {
            if (result.sizeBytes() <= options.getMaxFileSizeBytes()) {
                matchContent(result, path, extension, options, matcher, tally, token, problems);
            } else {
                // Skipping in silence is how the largest file in the folder — which is often the one
                // with the answer in it — goes missing without a word.
                String reason = "Soubor je větší než " + options.getMaxFileSizeMb() + " MB, dovnitř se nedívalo.";
                result.setUnreadableReason(reason);
                problems.tooBigToRead(location, reason);
            }
        }

        // Nothing was read from inside: either the file matched by name only, or the content could not
        // be read. The preview panel says which.
        result.setNameOnly(result.occurrences().size() == nameHits);

        // The folder name is the last resort, and only for a file nothing else matched: otherwise every
        // file under a folder called "2026" would answer a search for 2026.
        if (options.getMode() != SearchMode.CONTENT && result.hitCount() == 0) {
            try {
                matchFolder(result, path, roots, matcher, tally);
            } catch (QueryTooSlowException e) {
                problems.tooSlowToFinish(location, e.getMessage());
                return null;
            }
        }

        if (result.hitCount() == 0) {
            return null;
        }

        // Asked for several things at once, the file has to hold what was asked.
        return whole == null || tally == null || whole.holds(tally) ? result : null;
    }

    private static void matchName(FileResult result, String name, TextMatcher matcher, boolean @Nullable [] tally,
                                  SearchOptions options) {
        List<MatchSpan> spans = run(matcher, name, tally);
        if (spans.size() > options.getMaxHitsPerFile()) {
            spans = new ArrayList<>(spans.subList(0, options.getMaxHitsPerFile()));
        }
        if (spans.isEmpty()) {
            return;
        }
        result.addHits(spans.size());
        result.occurrences().add(new Occurrence(Locations.FILE_NAME, name, spans, -1));
    }

    private static void matchFolder(FileResult result, Path path, List<String> roots, TextMatcher matcher,
                                    boolean @Nullable [] tally) {
        String root = SearchOptions.rootFor(roots, path.toString());
        // No folder was asked for, so no folder name is the user's to match on.
        if (root.isEmpty()) {
            return;
        }
        Path directory = path.getParent();
        while (directory != null && directory.toString().length() > root.length()
                && Texts.startsWithIgnoreCase(directory.toString(), root)) {
            Path segmentPath = directory.getFileName();
            String segment = segmentPath == null ? "" : segmentPath.toString();
            List<MatchSpan> spans = run(matcher, segment, tally);
            if (!spans.isEmpty()) {
                result.addHits(spans.size());
                result.occurrences().add(new Occurrence(Locations.FOLDER_NAME, segment, spans, -1));
                return;
            }
            directory = directory.getParent();
        }
    }

    private void matchContent(FileResult result, Path path, String extension, SearchOptions options,
                              TextMatcher matcher, boolean @Nullable [] tally, CancellationToken token, Problems problems) {
        String location = path.toString();
        RandomInput input;
        try {
            input = new FileInput(path);
        } catch (IOException | RuntimeException e) {
            problems.error(location, describe(e));
            return;
        }

        try (RandomInput file = input) {
            // What an archive leaves unread reaches the same pane as everything else not read.
            ReadContext context = ReadContext.of(options, extractors).withToken(token).withNotice((reason, kind) -> {
                if (kind == SkipReason.TOO_BIG) {
                    problems.tooBigToRead(location, reason);
                } else {
                    problems.error(location, reason);
                }
            });

            Scanner scanner = new Scanner(result, options, matcher, tally, token, true);
            try {
                extractors.extract(extension, file, context, scanner);
            } catch (QueryTooSlowException e) {
                result.setUnreadableReason(e.getMessage());
                problems.tooSlowToFinish(location, e.getMessage());
            } catch (ExtractionFailedException e) {
                if (e.isLocked() || !extractors.hasBinaryFallback(extension)) {
                    result.setUnreadableReason(e.getMessage());
                    problems.error(location, e.getMessage());
                    return;
                }
                try {
                    // The crude scan makes up its own blocks; there is no going back to them.
                    Extractors.binaryScan(file, new Scanner(result, options, matcher, tally, token, false));
                } catch (QueryTooSlowException slow) {
                    result.setUnreadableReason(slow.getMessage());
                    problems.tooSlowToFinish(location, slow.getMessage());
                } catch (IOException | RuntimeException fallback) {
                    if (fallback instanceof CancelledException) {
                        throw (CancelledException) fallback;
                    }
                    result.setUnreadableReason(describe(fallback));
                    problems.error(location, describe(fallback));
                }
            } catch (CancelledException e) {
                throw e;
            } catch (IOException | RuntimeException e) {
                result.setUnreadableReason(describe(e));
                problems.error(location, describe(e));
            } catch (OutOfMemoryError e) {
                result.setUnreadableReason("Soubor je na čtení příliš velký.");
                problems.error(location, "Soubor je na čtení příliš velký.");
            }
        } catch (IOException e) {
            // closing a read-only file; nothing to report
        }
    }

    /** Counts every block, keeps the ones with matches. */
    private static final class Scanner implements cz.nyoncode.stopar.core.extract.BlockSink {
        private final FileResult result;
        private final SearchOptions options;
        private final TextMatcher matcher;
        private final boolean @Nullable [] tally;
        private final CancellationToken token;
        private final boolean readable;
        private int blockIndex = -1;

        Scanner(FileResult result, SearchOptions options, TextMatcher matcher, boolean @Nullable [] tally,
                CancellationToken token, boolean readable) {
            this.result = result;
            this.options = options;
            this.matcher = matcher;
            this.tally = tally;
            this.token = token;
            this.readable = readable;
        }

        @Override
        public void accept(String location, String text) {
            // Counted for every block, not only the ones that matched: the number has to mean the same
            // thing when the file is read again.
            blockIndex++;

            // Checked per block, not per file: Stop has to feel immediate even inside a thousand-page PDF.
            token.throwIfCancelled();

            List<MatchSpan> spans = null;
            for (MatchSpan span : run(matcher, text, tally)) {
                result.addHits(1);
                // The counter keeps running past the cap; only the kept text stops growing.
                if (result.hitCount() > options.getMaxHitsPerFile()) {
                    continue;
                }
                if (spans == null) {
                    spans = new ArrayList<>();
                }
                spans.add(span);
            }
            if (spans == null) {
                return;
            }

            String kept = text;
            if (kept.length() > MAX_BLOCK_CHARS) {
                // Keep the window around the matches rather than the head of the block.
                int from = Math.max(0, spans.get(0).start() - MAX_BLOCK_CHARS / 4);
                int length = Math.min(MAX_BLOCK_CHARS, kept.length() - from);
                kept = kept.substring(from, from + length);
                List<MatchSpan> shifted = new ArrayList<>();
                for (MatchSpan sp : spans) {
                    if (sp.start() >= from && sp.end() <= from + length) {
                        shifted.add(new MatchSpan(sp.start() - from, sp.length()));
                    }
                }
                spans = shifted;
                if (spans.isEmpty()) {
                    return;
                }
            }
            result.occurrences().add(new Occurrence(location, kept, spans, readable ? blockIndex : -1));
        }
    }

    // ---------------------------------------------------------------- helpers

    private static List<MatchSpan> run(TextMatcher matcher, String text, boolean @Nullable [] tally) {
        return tally != null && matcher instanceof WholeFileMatcher
                ? ((WholeFileMatcher) matcher).matches(text, tally)
                : matcher.matches(text);
    }

    /** A name no Windows file system takes, which Windows reports in its own words rather than as "too long". */
    private static boolean hasOverlongName(@Nullable String path) {
        if (path == null) {
            return false;
        }
        for (String segment : path.split("[\\\\/]")) {
            if (segment.length() > MAX_NAME) {
                return true;
            }
        }
        return false;
    }

    /**
     * The reason in words people understand. The JDK's own messages are English and read as a fault
     * report; the one that actually happens — somebody has the file open — is said plainly instead.
     */
    public static String describe(Throwable e) {
        // Asked first and down the causes: a reader that wraps the refusal must not hide who holds the file.
        if (WindowsErrors.system().isHeldByAnotherProgram(e)) {
            return HELD;
        }
        if (e instanceof ExtractionFailedException || e instanceof QueryTooSlowException) {
            return String.valueOf(e.getMessage());
        }
        if (e instanceof AccessDeniedException) {
            return "Přístup odepřen.";
        }
        if (e instanceof NoSuchFileException) {
            return "Soubor už neexistuje.";
        }
        if (e instanceof NotDirectoryException) {
            return "Složka nebyla nalezena.";
        }
        if (e instanceof FileSystemException) {
            FileSystemException failure = (FileSystemException) e;
            String reason = Texts.lower(String.valueOf(failure.getReason()));
            // The English texts stay for systems whose own could not be learnt.
            if (reason.contains("used by another process") || reason.contains("locked")) {
                return HELD;
            }
            if (reason.contains(FileInput.CHANGED)) {
                return "Soubor se během čtení změnil.";
            }
            if (reason.contains("too long") || hasOverlongName(failure.getFile())) {
                return "Cesta je příliš dlouhá.";
            }
            if (reason.contains("denied")) {
                return "Přístup odepřen.";
            }
            return "Soubor se nepodařilo přečíst.";
        }
        if (e instanceof IOException) {
            return "Soubor se nepodařilo přečíst.";
        }
        if (e instanceof SecurityException) {
            return "Přístup odepřen.";
        }
        return "Soubor se nepodařilo přečíst.";
    }
}
