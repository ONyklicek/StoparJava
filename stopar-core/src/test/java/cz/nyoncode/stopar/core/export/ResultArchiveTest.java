package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Locations;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.search.SearchOptions;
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
import java.util.zip.ZipOutputStream;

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

    /** A ZIP found for what is inside it: one occurrence per entry path. */
    private static FileResult archiveResult(Path zip, String... entries) {
        Path parent = zip.getParent();
        FileResult result = new FileResult(zip.toString(), zip.getFileName().toString(),
                parent == null ? "" : parent.toString(), "zip", FileResult.UNKNOWN_TIME, FileResult.UNKNOWN_TIME, 0);
        for (String entry : entries) {
            result.addHits(1);
            result.occurrences().add(new Occurrence(Locations.inArchive(entry) + "Řádek 1", "zakazka 4471",
                    Lists.of(new MatchSpan(0, 7)), 0));
        }
        return result;
    }

    private static void zip(Path target, String... namesAndTexts) throws IOException {
        Files.createDirectories(target.getParent());
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(target))) {
            for (int i = 0; i < namesAndTexts.length; i += 2) {
                out.putNextEntry(new ZipEntry(namesAndTexts[i]));
                out.write(namesAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
    }

    @Test
    @DisplayName("From an archive found for its contents only the matching files are packed")
    void onlyTheMatchingFilesOfAnArchiveArePacked() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path backup = root.resolve("zalohy/zaloha.zip");
        zip(backup, "2026/zakazka.txt", "zakazka 4471", "2026/velky.bin", "nepatri sem", "../ven.txt", "zakazka utek");

        Path target = temp.resolve("nalezy.zip");
        ResultArchive.Report report = ResultArchive.write(target,
                Collections.singletonList(archiveResult(backup, "2026/zakazka.txt", "../ven.txt", "2026/zakazka.txt")),
                roots(root), false, false, true, CancellationToken.none(), SILENT);

        Map<String, String> entries = entries(target);
        assertEquals(Arrays.asList("zalohy/zaloha (zip)/2026/zakazka.txt", "zalohy/zaloha (zip)/ven.txt"),
                new ArrayList<>(entries.keySet()));
        assertEquals("zakazka 4471", entries.get("zalohy/zaloha (zip)/2026/zakazka.txt"));
        assertEquals(2, report.files());
        assertTrue(report.skipped().isEmpty(), report.skipped().toString());
    }

    @Test
    @DisplayName("An archive that matched by its own name is packed whole")
    void anArchiveFoundByItsNameIsPackedWhole() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path backup = root.resolve("zakazka.zip");
        zip(backup, "a.txt", "a", "b.txt", "b");
        FileResult result = archiveResult(backup, "a.txt");
        result.occurrences().add(0, new Occurrence("Název souboru", "zakazka.zip", Lists.of(new MatchSpan(0, 7)), -1));

        Path target = temp.resolve("nalezy.zip");
        ResultArchive.write(target, Collections.singletonList(result), roots(root), false, false, true,
                CancellationToken.none(), SILENT);

        assertEquals(Collections.singletonList("zakazka.zip"), new ArrayList<>(entries(target).keySet()));
    }

    @Test
    @DisplayName("An entry gone from the archive since the search is listed, not packed")
    void anEntryGoneFromTheArchiveIsListed() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path backup = root.resolve("zaloha.zip");
        zip(backup, "a.txt", "a");

        ResultArchive.Report report = ResultArchive.write(temp.resolve("nalezy.zip"),
                Collections.singletonList(archiveResult(backup, "zmizel.txt")), roots(root), false, false, true,
                CancellationToken.none(), SILENT);

        assertEquals(0, report.files());
        assertEquals(1, report.skipped().size());
        assertTrue(report.skipped().get(0).path().endsWith("zaloha.zip → zmizel.txt"), report.skipped().toString());
    }

    @Test
    @DisplayName("The record of the search says what was looked for and where each file came from")
    void theRecordDescribesTheSearch() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path a = Searches.write(root.resolve("a.txt"), "zakazka 4471");
        Path backup = root.resolve("zaloha.zip");
        zip(backup, "v/b.txt", "zakazka");

        SearchOptions search = new SearchOptions();
        search.setRoots(roots(root));
        search.setQuery("zakazka");
        search.setTerms(Collections.singletonList("4471"));
        search.setTermJoin(Join.ANY);
        search.setSearchZip(true);

        List<FileResult> found = new ArrayList<>(results(a));
        found.add(archiveResult(backup, "v/b.txt"));
        Path target = temp.resolve("nalezy.zip");
        ResultArchive.write(target, found, roots(root), true, false, true, search, CancellationToken.none(), SILENT);

        Map<String, String> entries = entries(target);
        assertEquals(Arrays.asList("a.txt", "zaloha (zip)/v/b.txt", "nalezy.csv", ResultArchive.RECORD_NAME),
                new ArrayList<>(entries.keySet()));
        String record = entries.get(ResultArchive.RECORD_NAME);
        assertTrue(record.contains("kterýkoli z nich"), record);
        assertTrue(record.contains("  zakazka\r\n  4471\r\n"), record);
        assertTrue(record.contains("  " + root), record);
        assertTrue(record.contains("zaloha (zip)/v/b.txt\r\n      ← " + backup + " → v/b.txt"), record);
        assertTrue(record.contains("Nalezeno: 2 soubory, zabaleno: 2 soubory."), record);
    }

    @Test
    @DisplayName("A name inside an archive never climbs out of the export, however it hides the dots")
    void archiveNamesNeverClimbOut() {
        assertEquals("f/a/b", ResultArchive.join("f", "a/ ../b"));
        assertEquals("f/a/b", ResultArchive.join("f", "a/.. /b"));
        assertEquals("f/a/_/b", ResultArchive.join("f", "a/.../b"));
        assertEquals("f/a/b", ResultArchive.join("f", "..\\ ..\\a/./b"));
        Map<String, String> tops = ResultArchive.topFolders(Collections.singletonList("/mnt/z"));
        assertEquals("b/c.txt", ResultArchive.entryName("/mnt/z/ ../b/c.txt", Collections.singletonList("/mnt/z"), tops));
    }

    @Test
    @DisplayName("A file that unpacks into more than its archive declares stops at the declared size")
    void aDecompressionBombStopsAtTheDeclaredSize() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path bomb = root.resolve("bomba.zip");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 100_000; i++) {
            big.append('x');
        }
        zip(bomb, "velky.txt", big.toString());
        // Make the table of contents claim 10 bytes, as a crafted archive would.
        byte[] bytes = Files.readAllBytes(bomb);
        for (int i = 0; i + 4 <= bytes.length; i++) {
            if (bytes[i] == 0x50 && bytes[i + 1] == 0x4b && bytes[i + 2] == 0x01 && bytes[i + 3] == 0x02) {
                bytes[i + 24] = 10;
                bytes[i + 25] = 0;
                bytes[i + 26] = 0;
                bytes[i + 27] = 0;
            }
        }
        Files.write(bomb, bytes);

        Path target = temp.resolve("nalezy.zip");
        ResultArchive.Report report = ResultArchive.write(target,
                Collections.singletonList(archiveResult(bomb, "velky.txt")), roots(root), false, false, true,
                CancellationToken.none(), SILENT);

        assertEquals(0, report.files());
        assertTrue(report.bytes() <= 10, "only the declared size: " + report.bytes());
        assertEquals(1, report.skipped().size());
        assertTrue(report.skipped().get(0).reason().contains("poškozený"), report.skipped().get(0).reason());
    }

    @Test
    @DisplayName("Windows device names, trailing dots and overlong names are made safe to unpack")
    void namesSafeOnWindows() {
        assertEquals("f/_CON", ResultArchive.join("f", "CON"));
        assertEquals("f/_nul.txt", ResultArchive.join("f", "nul.txt"));
        assertEquals("f/_COM1.log", ResultArchive.join("f", "COM1.log"));
        assertEquals("f/console.txt", ResultArchive.join("f", "console.txt"));
        assertEquals("f/a", ResultArchive.join("f", "a. . "));
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            longName.append('x');
        }
        String joined = ResultArchive.join("f", longName + ".docx");
        assertTrue(joined.endsWith(".docx") && joined.length() <= "f/".length() + 200, joined);
    }

    @Test
    @DisplayName("A file in an archive over the search's size limit is not unpacked into the export")
    void entriesOverTheLimitAreLeftOut() throws IOException {
        Path root = temp.resolve("Zakazky");
        Path backup = root.resolve("zaloha.zip");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 2 * 1024 * 1024; i++) {
            big.append('0');
        }
        zip(backup, "velky.bin", big.toString(), "maly.txt", "zakazka");
        SearchOptions search = new SearchOptions();
        search.setRoots(roots(root));
        search.setQuery("zakazka");
        search.setMaxFileSizeMb(1);

        ResultArchive.Report report = ResultArchive.write(temp.resolve("nalezy.zip"),
                Collections.singletonList(archiveResult(backup, "velky.bin", "maly.txt")), roots(root), false, false,
                true, search, CancellationToken.none(), SILENT);

        assertEquals(1, report.files());
        assertEquals(1, report.skipped().size());
        assertTrue(report.skipped().get(0).reason().contains("limit hledání"), report.skipped().get(0).reason());
    }
}
