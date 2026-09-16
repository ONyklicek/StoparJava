package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.core.util.FileNames;

import java.io.IOException;
import java.nio.file.FileVisitOption;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributes;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Walks the folders and hands the files over as they turn up, so the search starts on the first
 * folder instead of waiting for the last one.
 *
 * <p>Three things make it fit for a network share holding millions of files:
 * <ul>
 *   <li><b>Attributes come with the listing.</b> A folder listing on Windows already carries every
 *   file's size, dates and hidden and system flags, and {@link Files#walkFileTree} hands them over
 *   as they came. Asking for them again file by file is a network round trip each, and used to be
 *   three per file.</li>
 *   <li><b>Several folders are listed at once.</b> Listing is almost all waiting on the network.</li>
 *   <li><b>Files are handed over a folder at a time, and only about {@link #WAITING} wait.</b> The walk
 *   pauses when the search falls behind, so memory stays flat however big the tree. The queue takes
 *   no lock, so sixteen search threads taking files one by one and the walkers adding whole folders
 *   do not line up behind each other.</li>
 * </ul>
 *
 * <p>A folder is listed whole and closed before anything below it is opened, so no folder is held
 * open while the walk goes deeper or waits for the search to catch up.
 */
@ThreadSafe
final class FolderWalk {

    /** Files found and not yet taken by the search, above which the walk waits; one folder's worth may go over. */
    static final int WAITING = 10_000;

    /** Folders listed at once, at most. */
    static final int MAX_WALKERS = 8;

    private static final long POLL_MILLIS = 20;

    /**
     * The longest a search thread or a walker waits before looking again, in case a wake-up is missed.
     * Both are woken as soon as there is something to do: sleeping in short pauses instead lasts at least
     * a timer tick on Windows, up to 15.6 ms, however short the pause asked for.
     */
    private static final long WAIT_MILLIS = 50;

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    /** A file the walk found, with the attributes its folder listing came with. */
    static final class Found {
        final Path path;
        final BasicFileAttributes attributes;

        Found(Path path, BasicFileAttributes attributes) {
            this.path = path;
            this.attributes = attributes;
        }
    }

    private final SearchOptions options;
    private final CancellationToken token;
    private final BiConsumer<String, String> error;
    private final Consumer<String> folderDone;

    private final Set<String> excludedFolders;
    private final @Nullable List<Pattern> excludedFiles;
    private final @Nullable Set<String> wanted;
    private final boolean skipArchives;
    private final int waitingLimit;

    /** Folders to list; taken from the front, so the walk goes deep before it goes wide. */
    private final LinkedBlockingDeque<Path> folders = new LinkedBlockingDeque<>();
    /** Folders queued or being listed; the walk is over when none are. */
    private final AtomicInteger unfinished = new AtomicInteger();
    private final ConcurrentLinkedQueue<Found> files = new ConcurrentLinkedQueue<>();
    /** The size of {@link #files}, which that queue cannot tell cheaply. */
    private final AtomicInteger waiting = new AtomicInteger();
    /** Search threads wait on it for files and walkers for room; whoever changes either wakes them. */
    private final Object handover = new Object();
    private final AtomicInteger discovered = new AtomicInteger();
    private final List<Thread> walkers = new ArrayList<>();
    /** Walkers still running; once none are, no more files will come, however the last one ended. */
    private final AtomicInteger alive = new AtomicInteger();
    /** Every folder listed and every file found handed over. */
    private volatile boolean over;
    /** The search is done with the walk, finished or not. */
    private volatile boolean stopped;

    /**
     * @param error      a folder that could not be listed, and why
     * @param folderDone a folder listed, for the progress line
     */
    FolderWalk(SearchOptions options, CancellationToken token, BiConsumer<String, String> error, Consumer<String> folderDone) {
        this(options, token, error, folderDone, WAITING);
    }

    FolderWalk(SearchOptions options, CancellationToken token, BiConsumer<String, String> error, Consumer<String> folderDone,
               int waitingLimit) {
        this.waitingLimit = waitingLimit;
        this.options = options;
        this.token = token;
        this.error = error;
        this.folderDone = folderDone;
        this.excludedFolders = options.excludedFolderSet();
        this.excludedFiles = options.excludedFileMasks();
        this.wanted = options.extensionSet();
        // An archive nobody is going to open should not sit in the progress bar either.
        this.skipArchives = options.getMode() == SearchMode.CONTENT && !options.isSearchZip();
    }

    /** Starts listing on {@code threads} threads; every folder asked for that cannot be opened is said so. */
    void start(int threads) {
        // With two shares listed, one of them being down is exactly the case where half a result set
        // would otherwise pass for the whole of it.
        for (String folder : options.rootList()) {
            try {
                Path root = Paths.get(folder);
                if (!Files.isDirectory(root)) {
                    error.accept(folder, "Složka neexistuje nebo není dostupná.");
                    continue;
                }
                unfinished.incrementAndGet();
                folders.offerLast(root.toAbsolutePath());
            } catch (RuntimeException e) {
                error.accept(folder, "Složka neexistuje nebo není dostupná.");
            }
        }
        if (unfinished.get() == 0) {
            over = true;
            return;
        }
        alive.set(Math.max(1, threads));
        for (int i = 0; i < Math.max(1, threads); i++) {
            Thread thread = new Thread(this::walk, "stopar-walk-" + (i + 1));
            thread.setDaemon(true);
            walkers.add(thread);
            thread.start();
        }
    }

    /** The next file, waiting for the walk if need be; null once the walk is over and every file taken, or on cancel. */
    @Nullable Found next() {
        while (true) {
            if (token.isCancelled()) {
                return null;
            }
            // Read before polling: a walk already over when the queue came up empty will add nothing more.
            boolean finished = over;
            Found found = files.poll();
            if (found != null) {
                // Dropping below the limit is the moment a walker waiting for room can go on.
                if (waiting.decrementAndGet() == waitingLimit - 1) {
                    wake();
                }
                return found;
            }
            if (finished) {
                return null;
            }
            synchronized (handover) {
                // Checked under the lock the walkers wake it with, so a folder handed over in between is not missed.
                if (files.isEmpty() && !over) {
                    waitForChange();
                }
            }
        }
    }

    /**
     * Stops the walk and waits for its threads. Called once the search has taken all it is going to:
     * should the search threads have died, the walk must not stay blocked on a queue nobody empties.
     */
    void close() throws InterruptedException {
        stopped = true;
        wake();
        for (Thread walker : walkers) {
            walker.join();
        }
    }

    boolean isOver() {
        return over;
    }

    /** Files found so far. */
    int discovered() {
        return discovered.get();
    }

    /** Files found and not yet taken. */
    int waiting() {
        return waiting.get();
    }

    // ---------------------------------------------------------------- listing

    private void walk() {
        try {
            while (!token.isCancelled() && !stopped) {
                Path folder = folders.pollFirst(POLL_MILLIS, TimeUnit.MILLISECONDS);
                if (folder == null) {
                    // None queued and none being listed: every folder's files have been handed over.
                    if (unfinished.get() == 0) {
                        over = true;
                        wake();
                        return;
                    }
                    continue;
                }
                try {
                    list(folder);
                } catch (RuntimeException | LinkageError | StackOverflowError e) {
                    if (e instanceof CancelledException) {
                        throw (CancelledException) e;
                    }
                    error.accept(folder.toString(), SearchEngine.describe(e));
                } finally {
                    unfinished.decrementAndGet();
                }
            }
        } catch (CancelledException e) {
            // stopped
        } catch (InterruptedException e) {
            token.cancel();
        } finally {
            // A walker that died must not leave the search waiting for files nobody is going to list.
            if (alive.decrementAndGet() == 0) {
                over = true;
            }
        }
    }

    private void list(Path folder) throws InterruptedException {
        List<Found> found = new ArrayList<>();
        List<Path> subfolders = new ArrayList<>();
        boolean[] failed = {false};
        try {
            // Depth 1: the folder's own entries, with the attributes the listing carried, and the folder
            // closed again when this returns.
            Files.walkFileTree(folder, EnumSet.noneOf(FileVisitOption.class), 1, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult visitFile(Path entry, BasicFileAttributes attributes) {
                    if (!entry.equals(folder)) {
                        sort(entry, attributes, found, subfolders);
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path entry, IOException e) {
                    // An entry that vanished mid-listing is not worth a word; the folder itself is.
                    if (entry.equals(folder)) {
                        error.accept(folder.toString(), SearchEngine.describe(e));
                        failed[0] = true;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path directory, @Nullable IOException e) {
                    if (e != null) {
                        error.accept(directory.toString(), SearchEngine.describe(e));
                        failed[0] = true;
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException | RuntimeException e) {
            if (e instanceof CancelledException) {
                throw (CancelledException) e;
            }
            error.accept(folder.toString(), SearchEngine.describe(e));
            failed[0] = true;
        }

        // Below first, so the other walkers have folders to list while this one waits for room for its files.
        // What was listed of a folder that failed part-way is searched; what is below it is not guessed at.
        if (!failed[0]) {
            for (Path subfolder : subfolders) {
                unfinished.incrementAndGet();
                folders.offerFirst(subfolder);
            }
        }
        if (!found.isEmpty()) {
            synchronized (handover) {
                while (waiting.get() >= waitingLimit) {
                    token.throwIfCancelled();
                    if (stopped) {
                        throw new CancelledException();
                    }
                    waitForChange();
                }
            }
            // Counted in first: a search thread that takes one must never see the count below zero.
            waiting.addAndGet(found.size());
            files.addAll(found);
            discovered.addAndGet(found.size());
            wake();
        }
        folderDone.accept(folder.toString());
    }

    /** Wakes every thread waiting for files or for room. */
    private void wake() {
        synchronized (handover) {
            handover.notifyAll();
        }
    }

    /** Waits on {@link #handover}, which the caller holds, until woken or {@link #WAIT_MILLIS} pass. */
    private void waitForChange() {
        try {
            handover.wait(WAIT_MILLIS);
        } catch (InterruptedException e) {
            token.cancel();
            Thread.currentThread().interrupt();
        }
    }

    private void sort(Path entry, BasicFileAttributes attributes, List<Found> found, List<Path> subfolders) {
        token.throwIfCancelled();
        Path fileName = entry.getFileName();
        String name = fileName == null ? "" : fileName.toString();

        if (attributes.isDirectory()) {
            // A Windows junction is a directory and "other" at once; like a link, it can loop a network
            // share back onto itself.
            if (!options.isIncludeSubfolders() || attributes.isOther()) {
                return;
            }
            if (!options.isIncludeHidden() && isHidden(entry, name, attributes)) {
                return;
            }
            if (excludedFolders.contains(name)) {
                return;
            }
            subfolders.add(entry);
            return;
        }
        if (attributes.isSymbolicLink() && Files.isDirectory(entry)) {
            return;
        }
        if (!attributes.isRegularFile() && !attributes.isSymbolicLink()) {
            return;
        }
        // Office scratch files mirror the document next to them; they are noise.
        if (name.startsWith("~$")) {
            return;
        }
        if (!options.isIncludeHidden() && isHidden(entry, name, attributes)) {
            return;
        }
        String extension = FileNames.lowerExtension(name);
        if (wanted != null && !wanted.contains(extension)) {
            return;
        }
        if (skipArchives && extension.equals(".zip")) {
            return;
        }
        if (excludedFiles != null && matchesAny(excludedFiles, name)) {
            return;
        }
        found.add(new Found(entry, attributes));
    }

    private static boolean matchesAny(List<Pattern> masks, String name) {
        for (Pattern mask : masks) {
            if (mask.matcher(name).matches()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Hidden or system on Windows, a leading dot elsewhere. On Windows the listing's attributes are DOS
     * attributes already; asking the file again is only the fallback.
     */
    private static boolean isHidden(Path entry, String name, BasicFileAttributes attributes) {
        if (!WINDOWS) {
            return name.startsWith(".");
        }
        try {
            DosFileAttributes dos = attributes instanceof DosFileAttributes
                    ? (DosFileAttributes) attributes
                    : Files.readAttributes(entry, DosFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            return dos.isHidden() || dos.isSystem();
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
