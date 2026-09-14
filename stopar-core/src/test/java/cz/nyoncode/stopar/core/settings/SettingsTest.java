package cz.nyoncode.stopar.core.settings;

import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.query.Shape;
import cz.nyoncode.stopar.core.query.Shapes;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from SettingsTests: what happens to settings somebody already has. A default that changes
 * only reaches people who never ran the application before, unless the saved copy is upgraded — and
 * a list somebody edited themselves is theirs to keep. The file is {@code settings-java.json}, not
 * the original's {@code settings.json}.
 */
class SettingsTest {

    private static final String OLD_FOLDERS =
            "$RECYCLE.BIN;System Volume Information;.git;.svn;.hg;.vs;.idea;.vscode;"
                    + "node_modules;bower_components;vendor;packages;__pycache__;.venv;venv;"
                    + "obj;bin;dist;build;out;target;.next;.nuxt;.gradle;.cache;coverage;"
                    + "TestResults;artefakty";

    private static final String OLDER_FOLDERS = "$RECYCLE.BIN;System Volume Information;.git;.svn;node_modules;obj;bin";

    private static final String OLD_FILES =
            "*.min.js;*.min.css;*.map;package-lock.json;yarn.lock;pnpm-lock.yaml;"
                    + "composer.lock;Cargo.lock;poetry.lock;*.designer.cs;*.g.cs;*.g.i.cs";

    @TempDir
    Path root;

    private Path saved(String json) throws IOException {
        return Searches.write(root.resolve("settings.json"), json);
    }

    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    @ParameterizedTest
    @ValueSource(strings = {OLD_FOLDERS, OLDER_FOLDERS})
    @DisplayName("A folder list that only ever was a default is cleared")
    void aFolderListThatOnlyEverWasADefaultIsCleared(String folders) throws IOException {
        AppSettings loaded = AppSettings.load(saved("{\"ExcludedFolders\": " + quote(folders) + "}"));
        assertEquals("", loaded.getExcludedFolders());
    }

    @Test
    @DisplayName("A file mask list that only ever was a default is cleared")
    void aFileMaskListThatOnlyEverWasADefaultIsCleared() throws IOException {
        assertEquals("", AppSettings.load(saved("{\"ExcludedFiles\": " + quote(OLD_FILES) + "}")).getExcludedFiles());
    }

    @Test
    @DisplayName("A list somebody edited is left exactly as it is")
    void aListSomebodyEditedIsLeftExactlyAsItIs() throws IOException {
        String mine = "node_modules;moje-slozka";
        AppSettings loaded = AppSettings.load(saved("{\"ExcludedFolders\": " + quote(mine) + ", \"ExcludedFiles\": \"*.tmp\"}"));

        assertEquals(mine, loaded.getExcludedFolders());
        assertEquals("*.tmp", loaded.getExcludedFiles());
    }

    @Test
    @DisplayName("Hidden and system entries are left out unless asked for")
    void hiddenAndSystemEntriesAreLeftOutUnlessAskedFor() {
        assertFalse(new AppSettings().isIncludeHidden());
        assertFalse(new SearchOptions().isIncludeHidden());
    }

    @Test
    @DisplayName("The forms are the shipped ones until somebody makes their own")
    void theFormsAreTheShippedOnesUntilSomebodyMakesTheirOwn() {
        AppSettings fresh = new AppSettings();

        assertTrue(fresh.getShapes().isEmpty());
        assertSame(Shapes.BUILT_IN, fresh.knownShapes());
    }

    @Test
    @DisplayName("A list somebody made is theirs, including what they took out")
    void aListSomebodyMadeIsTheirs() throws IOException {
        // A list that grows the shipped ones back is not one anybody can edit.
        AppSettings loaded = AppSettings.load(saved(
                "{\"Shapes\": [{\"Name\": \"číslo objednávky\", \"Pattern\": \"OBJ-\\\\d{6}\", \"Example\": \"OBJ-000142\"}]}"));

        assertEquals(1, loaded.knownShapes().size());
        assertEquals("číslo objednávky", loaded.knownShapes().get(0).name());
        assertEquals("OBJ-\\d{6}", loaded.knownShapes().get(0).pattern());
        assertEquals("OBJ-000142", loaded.knownShapes().get(0).example());
        assertTrue(loaded.knownShapes().get(0).bounded());
    }

    @Test
    @DisplayName("A form survives being written out and read back")
    void aFormSurvivesBeingWrittenOutAndReadBack() {
        Path path = root.resolve("tvary.json");
        AppSettings settings = new AppSettings();
        settings.setShapes(Lists.of(new Shape("SPZ", "\\d[A-Z]\\d\\s?\\d{4}", "1B2 3456", false)));
        settings.save(path);

        Shape shape = AppSettings.load(path).knownShapes().get(0);

        assertFalse(shape.bounded());
        assertEquals("\\d[A-Z]\\d\\s?\\d{4}", shape.pattern());
        assertEquals(new Shape("SPZ", "\\d[A-Z]\\d\\s?\\d{4}", "1B2 3456", false), shape);
    }

    @Test
    @DisplayName("Settings that are not there fall back to the defaults")
    void settingsThatAreNotThereFallBackToTheDefaults() {
        AppSettings loaded = AppSettings.load(root.resolve("neexistuje.json"));

        assertEquals("", loaded.getExcludedFolders());
        assertEquals("", loaded.getExcludedFiles());
        assertFalse(loaded.isIncludeHidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{ tohle není JSON", "[1, 2, 3]", "", "{\"Mode\": \"x\"} navic"})
    @DisplayName("Settings that cannot be read fall back to the defaults")
    void settingsThatCannotBeReadFallBackToTheDefaults(String content) throws IOException {
        AppSettings loaded = AppSettings.load(Searches.write(root.resolve("rozbite.json"), content));

        assertEquals("", loaded.getExcludedFolders());
        assertFalse(loaded.isIncludeHidden());
        assertEquals(SearchMode.BOTH, loaded.getMode());
    }

    @Test
    @DisplayName("Everything that is saved comes back")
    void everythingThatIsSavedComesBack() {
        Path path = root.resolve("slozka").resolve("nastaveni.json");
        AppSettings settings = new AppSettings();
        settings.setMode(SearchMode.FILE_NAMES);
        settings.setCaseSensitive(true);
        settings.setWholeWord(true);
        settings.setUseRegex(true);
        settings.setIgnoreDiacritics(false);
        settings.setIncludeSubfolders(false);
        settings.setIncludeHidden(true);
        settings.setSearchZip(true);
        settings.setExtensions("docx;pdf");
        settings.setExcludedFolders("node_modules");
        settings.setExcludedFiles("*.tmp");
        settings.setMaxFileSizeMb(12);
        settings.setMaxDegreeOfParallelism(3);
        settings.setFiltersExpanded(true);
        settings.setTheme("Dark");
        settings.setWindowWidth(1024.5);
        settings.setWindowHeight(700);
        settings.setWindowMaximized(true);
        settings.addRecentFolder("S:\\Zakázky \"2026\"");
        settings.getFolders().add("/mnt/archiv");
        settings.setTermJoin(Join.ANY);
        settings.setRememberFolders(true);
        settings.getHiddenColumns().add("folder");
        settings.getColumnWidths().put("name", 240.0);
        settings.setShowEmptyColumns(false);
        settings.setExportAllHits(true);
        settings.setExportWithoutText(true);
        settings.setArchiveWithList(false);
        settings.save(path);

        AppSettings loaded = AppSettings.load(path);

        assertEquals(SearchMode.FILE_NAMES, loaded.getMode());
        assertTrue(loaded.isCaseSensitive());
        assertTrue(loaded.isWholeWord());
        assertTrue(loaded.isUseRegex());
        assertFalse(loaded.isIgnoreDiacritics());
        assertFalse(loaded.isIncludeSubfolders());
        assertTrue(loaded.isIncludeHidden());
        assertTrue(loaded.isSearchZip());
        assertEquals("docx;pdf", loaded.getExtensions());
        assertEquals("node_modules", loaded.getExcludedFolders());
        assertEquals("*.tmp", loaded.getExcludedFiles());
        assertEquals(12, loaded.getMaxFileSizeMb());
        assertEquals(3, loaded.getMaxDegreeOfParallelism());
        assertTrue(loaded.isFiltersExpanded());
        assertEquals("Dark", loaded.getTheme());
        assertEquals(1024.5, loaded.getWindowWidth());
        assertEquals(700.0, loaded.getWindowHeight());
        assertTrue(loaded.isWindowMaximized());
        assertEquals(Collections.singletonList("S:\\Zakázky \"2026\""), loaded.getRecentFolders());
        assertEquals(Collections.singletonList("/mnt/archiv"), loaded.getFolders());
        assertEquals(Join.ANY, loaded.getTermJoin());
        assertEquals(Arrays.asList("created", "folder"), loaded.getHiddenColumns());
        assertEquals(Double.valueOf(240.0), loaded.getColumnWidths().get("name"));
        assertFalse(loaded.isShowEmptyColumns());
        assertTrue(loaded.isExportAllHits());
        assertTrue(loaded.isExportWithoutText());
        assertFalse(loaded.isArchiveWithList());

        // Written over a temporary file, which does not stay behind.
        assertFalse(Files.exists(path.resolveSibling(path.getFileName() + ".tmp")));
    }

    @Test
    @DisplayName("The file is the one the original wrote: PascalCase names and enums as numbers")
    void theFileIsTheOneTheOriginalWrote() throws IOException {
        Path path = root.resolve("tvar.json");
        AppSettings settings = new AppSettings();
        settings.setMode(SearchMode.CONTENT);
        settings.save(path);

        String json = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
        assertTrue(json.contains("\"Mode\": 1"), json);
        assertTrue(json.contains("\"IncludeHidden\": false"), json);
    }

    @Test
    @DisplayName("A file written by another tool is read whatever the case of its names")
    void aFileWrittenByAnotherToolIsReadWhateverTheCase() throws IOException {
        AppSettings loaded = AppSettings.load(saved(
                "\uFEFF{\"mode\": \"FileNames\", \"termjoin\": \"Any\", \"INCLUDEHIDDEN\": true, \"MaxFileSizeMb\": 5}"));

        assertEquals(SearchMode.FILE_NAMES, loaded.getMode());
        assertEquals(Join.ANY, loaded.getTermJoin());
        assertTrue(loaded.isIncludeHidden());
        assertEquals(5, loaded.getMaxFileSizeMb());
    }

    @Test
    @DisplayName("A number out of range for an enum falls back to the first value")
    void aNumberOutOfRangeForAnEnumFallsBack() throws IOException {
        assertEquals(SearchMode.FILE_NAMES, AppSettings.load(saved("{\"Mode\": 7}")).getMode());
    }

    @Test
    @DisplayName("The settings carry over into a search and back")
    void theSettingsCarryOverIntoASearchAndBack() {
        AppSettings settings = new AppSettings();
        settings.setMode(SearchMode.CONTENT);
        settings.setExtensions("txt");
        settings.setTermJoin(Join.ANY);
        settings.setMaxFileSizeMb(0);

        SearchOptions options = new SearchOptions();
        settings.applyTo(options);
        assertEquals(SearchMode.CONTENT, options.getMode());
        assertEquals("txt", options.getExtensions());
        assertEquals(Join.ANY, options.getTermJoin());
        assertEquals(Long.MAX_VALUE, options.getMaxFileSizeBytes());

        options.setWholeWord(true);
        AppSettings captured = new AppSettings();
        captured.captureFrom(options);
        assertTrue(captured.isWholeWord());
        assertEquals(Join.ANY, captured.getTermJoin());
    }

    @Test
    @DisplayName("Recent folders keep the newest first, once each, and no more than ten")
    void recentFoldersKeepTheNewestFirst() {
        AppSettings settings = new AppSettings();
        for (int i = 1; i <= 12; i++) {
            settings.addRecentFolder("S:\\Zakazky\\" + i);
        }
        settings.addRecentFolder("s:\\zakazky\\5");
        settings.addRecentFolder("   ");

        assertEquals(AppSettings.MAX_RECENT_FOLDERS, settings.getRecentFolders().size());
        assertEquals("s:\\zakazky\\5", settings.getRecentFolders().get(0));
        assertEquals("S:\\Zakazky\\12", settings.getRecentFolders().get(1));
        assertEquals(1, settings.getRecentFolders().stream().filter(f -> f.equalsIgnoreCase("S:\\Zakazky\\5")).count());
    }

    // ---------------------------------------------------------------- where the file lives

    @Test
    @DisplayName("An installed copy keeps its settings in the profile")
    void anInstalledCopyKeepsItsSettingsInTheProfile() throws IOException {
        Path beside = Files.createDirectories(root.resolve("program"));

        Path path = AppSettings.resolveFilePath(beside.toString(), root.toString());

        assertEquals(root.resolve("Stopar").resolve(AppSettings.FILE_NAME), path);
        assertEquals("settings-java.json", AppSettings.FILE_NAME);
        assertFalse(AppSettings.isPortableFolder(beside.toString()));
    }

    @Test
    @DisplayName("A portable copy keeps its settings beside itself")
    void aPortableCopyKeepsItsSettingsBesideItself() throws IOException {
        Path beside = Files.createDirectories(root.resolve("flashka"));
        Searches.write(beside.resolve(AppSettings.PORTABLE_MARKER), "");

        assertEquals(beside.resolve(AppSettings.FILE_NAME), AppSettings.resolveFilePath(beside.toString(), root.toString()));
        assertTrue(AppSettings.isPortableFolder(beside.toString()));
    }

    /** Deleting the marker is how somebody says "put my settings back in the profile". */
    @Test
    @DisplayName("Removing the marker moves the settings back to the profile")
    void removingTheMarkerMovesTheSettingsBackToTheProfile() throws IOException {
        Path beside = Files.createDirectories(root.resolve("byla-prenosna"));
        Path marker = Searches.write(beside.resolve(AppSettings.PORTABLE_MARKER), "");

        assertEquals(beside.resolve(AppSettings.FILE_NAME), AppSettings.resolveFilePath(beside.toString(), root.toString()));

        Files.delete(marker);

        assertEquals(root.resolve("Stopar").resolve(AppSettings.FILE_NAME),
                AppSettings.resolveFilePath(beside.toString(), root.toString()));
    }

    /** A copy started in a way that leaves no folder to look in: the profile is the answer. */
    @Test
    @DisplayName("No folder to look in means the profile")
    void noFolderToLookInMeansTheProfile() {
        assertFalse(AppSettings.isPortableFolder(""));
        assertFalse(AppSettings.isPortableFolder(null));
        assertEquals(Paths.get(root.toString(), "Stopar", AppSettings.FILE_NAME), AppSettings.resolveFilePath("", root.toString()));
    }

    /** The marker is a file; a folder of that name is not one and must not count. */
    @Test
    @DisplayName("A folder named like the marker is not a marker")
    void aFolderNamedLikeTheMarkerIsNotAMarker() throws IOException {
        Path beside = root.resolve("podivne");
        Files.createDirectories(beside.resolve(AppSettings.PORTABLE_MARKER));

        assertFalse(AppSettings.isPortableFolder(beside.toString()));
    }
}
