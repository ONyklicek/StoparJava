package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.ScanPhase;
import cz.nyoncode.stopar.core.model.ScanProgress;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.CancellationToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The walk hands files over while it goes on, on several threads, with a bounded number waiting. What
 * has to hold regardless of timing: every file exactly once, never more waiting than the limit and a
 * folder, and nothing left hanging when the search stops taking files.
 */
class FolderWalkTest {

    @TempDir
    Path root;

    /** {@code folders} × {@code folders} folders two levels deep, {@code files} files in each. */
    private Set<String> tree(int folders, int files) throws IOException {
        Set<String> all = new TreeSet<>();
        byte[] text = "radek".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < folders; i++) {
            for (int j = 0; j < folders; j++) {
                Path folder = Files.createDirectories(root.resolve("a" + i).resolve("b" + j));
                for (int k = 0; k < files; k++) {
                    all.add(Files.write(folder.resolve("soubor" + k + ".txt"), text).toString());
                }
            }
        }
        return all;
    }

    private FolderWalk walk(CancellationToken token, List<ScanError> errors, int waitingLimit) {
        SearchOptions options = Searches.options(root, "x");
        options.setMode(SearchMode.FILE_NAMES);
        return new FolderWalk(options, token, (path, reason) -> errors.add(new ScanError(path, reason)), folder -> { },
                waitingLimit);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("Every file is handed over exactly once, however many walkers list at the same time")
    void everyFileExactlyOnce() throws Exception {
        Set<String> expected = tree(12, 20);
        List<ScanError> errors = Collections.synchronizedList(new ArrayList<>());
        FolderWalk walk = walk(CancellationToken.none(), errors, 50);

        walk.start(FolderWalk.MAX_WALKERS);
        List<String> taken = new ArrayList<>();
        FolderWalk.Found found;
        while ((found = walk.next()) != null) {
            taken.add(found.path.toString());
        }
        walk.close();

        assertEquals(expected.size(), taken.size(), "files handed over");
        assertEquals(expected, new HashSet<>(taken).stream().collect(Collectors.toCollection(TreeSet::new)));
        assertEquals(expected.size(), walk.discovered());
        assertTrue(walk.isOver());
        assertEquals(Collections.emptyList(), errors);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("The walk pauses when nobody takes files: no more wait than the limit and one folder per walker")
    void walkPausesAtTheLimit() throws Exception {
        tree(10, 30);
        FolderWalk walk = walk(CancellationToken.none(), new ArrayList<>(), 100);
        walk.start(4);

        // Let it run until it stops finding anything more.
        int seen = -1;
        while (walk.discovered() != seen) {
            seen = walk.discovered();
            Thread.sleep(300);
        }
        assertTrue(walk.waiting() <= 100 + 4 * 30, () -> "waiting " + walk.waiting());
        assertTrue(walk.discovered() < 300, () -> "discovered " + walk.discovered() + " of 3000 with nothing taken");

        int taken = 0;
        while (walk.next() != null) {
            taken++;
        }
        walk.close();
        assertEquals(3000, taken);
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("A walk waiting for the search holds no folder open: the folders it listed can be renamed")
    void pausedWalkHoldsNoFolder() throws Exception {
        tree(6, 40);
        FolderWalk walk = walk(CancellationToken.none(), new ArrayList<>(), 20);
        walk.start(4);
        int seen = -1;
        while (walk.discovered() != seen) {
            seen = walk.discovered();
            Thread.sleep(300);
        }

        // Windows refuses to rename a folder while anything inside it, or the folder itself, is open.
        for (int i = 0; i < 6; i++) {
            Path folder = root.resolve("a" + i);
            Path renamed = Files.move(folder, root.resolve("a" + i + "-prejmenovana"));
            Files.move(renamed, folder);
        }

        while (walk.next() != null) {
            // drain
        }
        walk.close();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("Closing a walk that waits for room returns, so dead search threads cannot hang a run")
    void closeReleasesAWaitingWalk() throws Exception {
        tree(5, 40);
        FolderWalk walk = walk(CancellationToken.none(), new ArrayList<>(), 10);
        walk.start(3);
        Thread.sleep(300);

        walk.close();

        assertTrue(walk.discovered() < 1000);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("A cancelled walk stops handing over files and its threads end")
    void cancelledWalkEnds() throws Exception {
        tree(5, 40);
        CancellationToken token = new CancellationToken();
        FolderWalk walk = walk(token, new ArrayList<>(), 10);
        walk.start(3);
        Thread.sleep(200);

        token.cancel();

        assertNull(walk.next());
        walk.close();
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("A folder that fails in an unexpected way is reported and the walk still ends")
    void unexpectedFailureStillEndsTheWalk() throws Exception {
        Set<String> expected = tree(4, 5);
        List<ScanError> errors = Collections.synchronizedList(new ArrayList<>());
        SearchOptions options = Searches.options(root, "x");
        options.setMode(SearchMode.FILE_NAMES);
        FolderWalk walk = new FolderWalk(options, CancellationToken.none(), (path, reason) -> errors.add(new ScanError(path, reason)),
                folder -> {
                    throw new NoClassDefFoundError("cz/nyoncode/stopar/core/search/Missing");
                });

        walk.start(2);
        Set<String> taken = new HashSet<>();
        FolderWalk.Found found;
        while ((found = walk.next()) != null) {
            taken.add(found.path.toString());
        }
        walk.close();

        assertTrue(expected.containsAll(taken));
        assertTrue(errors.stream().anyMatch(e -> e.path().equals(root.toString())), errors.toString());
    }

    @Test
    @DisplayName("Folders that do not exist are reported and the walk is over at once")
    void missingRootsAreReported() throws Exception {
        List<ScanError> errors = new ArrayList<>();
        SearchOptions options = Searches.options(root.resolve("neexistuje"), "x");
        FolderWalk walk = new FolderWalk(options, CancellationToken.none(), (p, r) -> errors.add(new ScanError(p, r)), f -> { });

        walk.start(4);

        assertNull(walk.next());
        walk.close();
        assertEquals(1, errors.size());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("Files are searched while the walk goes on, and the run ends having counted all of them")
    void searchRunsWhileTheWalkGoesOn() throws IOException {
        tree(15, 40);
        SearchOptions options = Searches.options(root, "soubor7");
        options.setMode(SearchMode.FILE_NAMES);

        Searches.Outcome outcome = Searches.run(options);

        assertEquals(225, outcome.results.size());
        assertTrue(outcome.progress.stream().anyMatch(p -> p.phase() == ScanPhase.ENUMERATING && p.processed() > 0),
                "files were searched before the walk was over");
        ScanProgress last = outcome.progress.get(outcome.progress.size() - 1);
        assertEquals(ScanPhase.FINISHED, last.phase());
        assertEquals(9000, last.total());
        assertEquals(9000, last.processed());
        try (Stream<Path> files = Files.walk(root)) {
            assertEquals(9000, files.filter(Files::isRegularFile).count());
        }
    }
}
