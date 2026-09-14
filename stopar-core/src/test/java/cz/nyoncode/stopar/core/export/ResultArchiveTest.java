package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ZIP of the found files: where each file goes, what is left out and said so, and what is left behind. */
class ResultArchiveTest {

    @TempDir
    Path temp;

    private static final ResultArchive.Progress SILENT = (done, total, path) -> { };

    private static FileResult result(Path file) {
        Path parent = file.getParent();
        FileResult result = new FileResult(file.toString(), file.getFileName().toString(),
                parent == null ? "" : parent.toString(), "txt", FileResult.UNKNOWN_TIME, FileResult.UNKNOWN_TIME, 0);
        result.addHits(1);
        result.occurrences().add(new Occurrence("Řádek 1", "zakazka 4471", Lists.of(new MatchSpan(0, 7)), 0));
        return result;
    }

    private static List<FileResult> results(Path... files) {
        List<FileResult> list = new ArrayList<>();
        for (Path file : files) {
            list.add(result(file));
        }
        return list;
    }

    private static List<String> roots(Path... roots) {
        return Arrays.stream(roots).map(Path::toString).collect(Collectors.toList());
    }

    /** Entry name → content. */
    private static Map<String, String> entries(Path zip) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipFile file = new ZipFile(zip.toFile())) {
            Enumeration<? extends ZipEntry> all = file.entries();
            while (all.hasMoreElements()) {
                ZipEntry entry = all.nextElement();
                try (InputStream in = file.getInputStream(entry)) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int n;
                    while ((n = in.read(buffer)) > 0) {
                        bytes.write(buffer, 0, n);
                    }
                    entries.put(entry.getName(), new String(bytes.toByteArray(), StandardCharsets.UTF_8));
                }
            }
        }
        return entries;
    }

    private static List<String> listing(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.map(p -> p.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    @Test
    @DisplayName("One folder searched: the archive opens straight onto what was found")
    void oneRootHasNoTopFolder() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "prvni");
        Path b = Searches.write(root.resolve("2026").resolve("Novak").resolve("smlouva.txt"), "druhy");
        Path target = temp.resolve("vystup").resolve("nalezy.zip");
        Files.createDirectories(target.getParent());

        ResultArchive.Report report = ResultArchive.write(target, results(a, b), roots(root), false, false, true,
                CancellationToken.none(), SILENT);

        Map<String, String> entries = entries(target);
        assertEquals(Arrays.asList("a.txt", "2026/Novak/smlouva.txt"), new ArrayList<>(entries.keySet()));
        assertEquals("druhy", entries.get("2026/Novak/smlouva.txt"));
        assertEquals(2, report.files());
        assertEquals(10, report.bytes());
        assertTrue(report.skipped().isEmpty());
        // Nothing but the archive is left in the target folder.
        assertEquals(Collections.singletonList("nalezy.zip"), listing(target.getParent()));
    }

    /** Two smlouva.txt from two clients stay two files. */
    @Test
    @DisplayName("Several folders: each gets a top folder named after it, numbered when two share a name")
    void severalRootsGetTopFolders() throws IOException {
        Path first = temp.resolve("Sklad A").resolve("Zakazky");
        Path second = temp.resolve("Sklad B").resolve("Zakazky");
        Path third = temp.resolve("Archiv");
        Path a = Searches.write(first.resolve("smlouva.txt"), "A");
        Path b = Searches.write(second.resolve("smlouva.txt"), "B");
        Path c = Searches.write(third.resolve("2019").resolve("smlouva.txt"), "C");
        Path target = temp.resolve("nalezy.zip");

        ResultArchive.write(target, results(a, b, c), roots(first, second, third), false, false, true,
                CancellationToken.none(), SILENT);

        Map<String, String> entries = entries(target);
        assertEquals(Arrays.asList("Zakazky/smlouva.txt", "Zakazky (2)/smlouva.txt", "Archiv/2019/smlouva.txt"),
                new ArrayList<>(entries.keySet()));
        assertEquals("B", entries.get("Zakazky (2)/smlouva.txt"));
    }

    @Test
    @DisplayName("A file from outside every searched folder goes under ostatní")
    void aFileOutsideTheRootsGoesUnderOstatni() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path inside = Searches.write(root.resolve("a.txt"), "uvnitr");
        Path outside = Searches.write(temp.resolve("jinde").resolve("b.txt"), "venku");
        Path target = temp.resolve("nalezy.zip");

        ResultArchive.write(target, results(inside, outside), roots(root), false, false, true,
                CancellationToken.none(), SILENT);

        assertEquals(Arrays.asList("a.txt", "ostatní/b.txt"), new ArrayList<>(entries(target).keySet()));
    }

    @Test
    @DisplayName("A file that is gone since the search is listed, not silently left out")
    void aMissingFileIsListedInSkipped() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path present = Searches.write(root.resolve("a.txt"), "je tu");
        Path gone = root.resolve("smazany.txt");
        Path target = temp.resolve("nalezy.zip");

        ResultArchive.Report report = ResultArchive.write(target, results(present, gone), roots(root), false, false, true,
                CancellationToken.none(), SILENT);

        assertEquals(1, report.files());
        assertEquals(1, report.skipped().size());
        ScanError skipped = report.skipped().get(0);
        assertEquals(gone.toString(), skipped.path());
        assertEquals("Soubor už neexistuje.", skipped.reason());
        assertEquals(Collections.singletonList("a.txt"), new ArrayList<>(entries(target).keySet()));
    }

    @Test
    @DisplayName("The list of findings is included only when asked for")
    void theListIsIncludedOnlyWhenAsked() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "zakazka 4471");

        Path without = temp.resolve("bez.zip");
        ResultArchive.write(without, results(a), roots(root), false, false, true, CancellationToken.none(), SILENT);
        assertFalse(entries(without).containsKey(ResultArchive.LIST_NAME));

        Path with = temp.resolve("se-seznamem.zip");
        ResultArchive.write(with, results(a), roots(root), true, false, true, CancellationToken.none(), SILENT);
        Map<String, String> entries = entries(with);
        assertEquals(Arrays.asList("a.txt", "nalezy.csv"), new ArrayList<>(entries.keySet()));
        String csv = entries.get(ResultArchive.LIST_NAME);
        assertTrue(csv.startsWith("\uFEFFSoubor;"), csv);
        assertTrue(csv.contains("«zakazka» 4471"), csv);
    }

    @Test
    @DisplayName("A found file called like the list does not overwrite it")
    void aFoundFileCalledLikeTheListDoesNotOverwriteIt() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path clash = Searches.write(root.resolve("nalezy.csv"), "muj vlastni soubor");

        Path target = temp.resolve("nalezy.zip");
        ResultArchive.write(target, results(clash), roots(root), true, false, true, CancellationToken.none(), SILENT);

        Map<String, String> entries = entries(target);
        assertEquals(Arrays.asList("nalezy.csv", "nalezy (2).csv"), new ArrayList<>(entries.keySet()));
        assertEquals("muj vlastni soubor", entries.get("nalezy.csv"));
    }

    @Test
    @DisplayName("Cancelling leaves nothing behind: no archive and no temporary file")
    void cancellationLeavesNothingBehind() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "prvni");
        Path b = Searches.write(root.resolve("b.txt"), "druhy");
        Path out = Files.createDirectories(temp.resolve("vystup"));
        Path target = out.resolve("nalezy.zip");
        CancellationToken token = new CancellationToken();

        // Stop is pressed while the second file is next in line.
        ResultArchive.Progress stopping = (done, total, path) -> {
            if (done == 1) {
                token.cancel();
            }
        };

        assertThrows(CancelledException.class,
                () -> ResultArchive.write(target, results(a, b), roots(root), true, false, true, token, stopping));

        assertEquals(Collections.<String>emptyList(), listing(out));
    }

    @Test
    @DisplayName("Cancelling before the start leaves an existing archive alone")
    void cancellingBeforeTheStartLeavesAnExistingArchiveAlone() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "prvni");
        Path out = Files.createDirectories(temp.resolve("vystup"));
        Path target = Searches.write(out.resolve("nalezy.zip"), "stary archiv");
        CancellationToken token = new CancellationToken();
        token.cancel();

        assertThrows(CancelledException.class,
                () -> ResultArchive.write(target, results(a), roots(root), false, false, true, token, SILENT));

        assertEquals(Collections.singletonList("nalezy.zip"), listing(out));
        assertEquals("stary archiv", new String(Files.readAllBytes(target), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("An existing archive is replaced once the new one is complete")
    void anExistingArchiveIsReplaced() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "prvni");
        Path target = Searches.write(temp.resolve("nalezy.zip"), "stary archiv");

        ResultArchive.write(target, results(a), roots(root), false, false, true, CancellationToken.none(), SILENT);

        assertEquals(Collections.singletonList("a.txt"), new ArrayList<>(entries(target).keySet()));
    }

    @Test
    @DisplayName("Every entry keeps the time the file was last changed")
    void entryTimesArePreserved() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "prvni");
        // Even seconds: the ZIP directory stores time in two-second steps.
        long changed = LocalDateTime.of(2019, 5, 17, 10, 20, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        Files.setLastModifiedTime(a, FileTime.fromMillis(changed));
        Path target = temp.resolve("nalezy.zip");

        ResultArchive.write(target, results(a), roots(root), false, false, true, CancellationToken.none(), SILENT);

        try (ZipFile zip = new ZipFile(target.toFile())) {
            ZipEntry entry = zip.getEntry("a.txt");
            assertTrue(Math.abs(entry.getTime() - changed) < 2000, entry.getTime() + " vs " + changed);
        }
    }

    @Test
    @DisplayName("Progress counts every file and ends at the total")
    void progressCountsEveryFile() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "prvni");
        Path b = Searches.write(root.resolve("b.txt"), "druhy");
        List<String> seen = new ArrayList<>();

        ResultArchive.write(temp.resolve("nalezy.zip"), results(a, b), roots(root), false, false, true,
                CancellationToken.none(), (done, total, path) -> seen.add(done + "/" + total));

        assertEquals(Arrays.asList("0/2", "1/2", "2/2"), seen);
    }

    // ---------------------------------------------------------------- naming rules

    @Test
    @DisplayName("Top folders of drive roots and odd names are still usable folder names")
    void topFoldersOfOddRoots() {
        Map<String, String> tops = ResultArchive.topFolders(Arrays.asList("S:\\", "T:\\Zak?zky*", "/mnt/zakazky/", "/srv/ZAKAZKY"));

        assertEquals("S", tops.get("S:\\"));
        assertEquals("Zak_zky_", tops.get("T:\\Zak?zky*"));
        assertEquals("zakazky", tops.get("/mnt/zakazky/"));
        // Compared without regard to case, as Windows unpacks them.
        assertEquals("ZAKAZKY (2)", tops.get("/srv/ZAKAZKY"));
        assertEquals("", ResultArchive.topFolders(Collections.singletonList("/mnt/zakazky")).get("/mnt/zakazky"));
    }

    @Test
    @DisplayName("A name used twice gets a number before its extension")
    void aNameUsedTwiceGetsANumber() {
        Set<String> used = new HashSet<>();

        assertEquals("a/smlouva.txt", ResultArchive.unique("a/smlouva.txt", used));
        assertEquals("a/SMLOUVA (2).txt", ResultArchive.unique("a/SMLOUVA.txt", used));
        assertEquals("a/smlouva (3).txt", ResultArchive.unique("a/smlouva.txt", used));
        assertEquals("a.b/Makefile", ResultArchive.unique("a.b/Makefile", used));
        assertEquals("a.b/Makefile (2)", ResultArchive.unique("a.b/Makefile", used));
    }

    @Test
    @DisplayName("A path never climbs out of the archive")
    void aPathNeverClimbsOutOfTheArchive() {
        Map<String, String> tops = ResultArchive.topFolders(Collections.singletonList("/mnt/z"));

        assertEquals("b/c.txt", ResultArchive.entryName("/mnt/z/../b/./c.txt", Collections.singletonList("/mnt/z"), tops));
    }
}
