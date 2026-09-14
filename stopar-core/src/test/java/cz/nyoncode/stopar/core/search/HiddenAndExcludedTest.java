package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.testing.Searches;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from HiddenAndExcludedTests: noise control. A real search over a user folder returned four
 * copies of desktop.ini before hidden entries were skipped.
 *
 * <p>Hidden means the hidden or system attribute on Windows and a leading dot elsewhere, so the
 * hidden entries here carry both: a dot in the name, and on Windows the attributes as well.
 */
class HiddenAndExcludedTest {

    @TempDir
    Path root;

    @BeforeEach
    void files() throws IOException {
        Searches.write(root.resolve("viditelny.txt"), "zakazka 4471");

        Path hiddenFile = Searches.write(root.resolve(".desktop.ini"), "zakazka 4471");
        Searches.hide(hiddenFile, true);

        Path hiddenFolder = Files.createDirectories(root.resolve(".skryta"));
        Searches.hide(hiddenFolder, false);
        Searches.write(hiddenFolder.resolve("uvnitr.txt"), "zakazka 4471");

        Searches.write(root.resolve("node_modules").resolve("zavislost.js"), "zakazka 4471");
        Searches.write(root.resolve("app.min.js"), "zakazka 4471");
        Searches.write(root.resolve("package-lock.json"), "{\"zakazka\": 4471}");

        // No extension at all — Dockerfile, Makefile, LICENSE.
        Searches.write(root.resolve("Dockerfile"), "FROM alpine\n# zakazka 4471\n");

        // No extension, binary content: must not be dumped as garbage.
        Searches.write(root.resolve("data"), new byte[] {0x7A, 0x00, 0x61, 0x6B, 0x00});

        // Office keeps a scratch copy beside an open document; it mirrors the document and is noise.
        Searches.write(root.resolve("~$smlouva.txt"), "zakazka 4471");
    }

    private List<String> search() {
        return search(options -> { });
    }

    private List<String> search(Consumer<SearchOptions> tweak) {
        SearchOptions options = Searches.options(root, "zakazka");
        tweak.accept(options);
        return Searches.run(options).names();
    }

    @Test
    @DisplayName("Hidden files are skipped by default")
    void hiddenFilesAreSkippedByDefault() {
        List<String> names = search();

        assertTrue(names.contains("viditelny.txt"));
        assertFalse(names.contains(".desktop.ini"));
    }

    @Test
    @DisplayName("Hidden folders are skipped by default")
    void hiddenFoldersAreSkippedByDefault() {
        assertFalse(search().contains("uvnitr.txt"));
    }

    @Test
    @DisplayName("Hidden entries come back when asked for")
    void hiddenEntriesComeBackWhenAskedFor() {
        List<String> names = search(options -> options.setIncludeHidden(true));

        assertTrue(names.contains(".desktop.ini"));
        assertTrue(names.contains("uvnitr.txt"));
    }

    @Test
    @DisplayName("Nothing is left out until somebody asks")
    void nothingIsLeftOutUntilSomebodyAsks() {
        // The lists that used to ship as defaults were a developer's.
        assertEquals("", SearchOptions.Defaults.EXCLUDED_FOLDERS);
        assertEquals("", SearchOptions.Defaults.EXCLUDED_FILES);

        assertTrue(search().contains("zavislost.js"));
    }

    @Test
    @DisplayName("A folder that was asked for is still left out")
    void aFolderThatWasAskedForIsStillLeftOut() {
        assertFalse(search(options -> options.setExcludedFolders("node_modules")).contains("zavislost.js"));
        // Folder names are compared without regard to case, as Windows compares them.
        assertFalse(search(options -> options.setExcludedFolders("Node_Modules")).contains("zavislost.js"));
    }

    @Test
    @DisplayName("Generated files are found like any others")
    void generatedFilesAreFoundLikeAnyOthers() {
        List<String> names = search();

        assertTrue(names.contains("app.min.js"));
        assertTrue(names.contains("package-lock.json"));
    }

    @Test
    @DisplayName("A mask that was asked for is still applied")
    void aMaskThatWasAskedForIsStillApplied() {
        List<String> names = search(options -> options.setExcludedFiles("*.min.js;package-lock.json"));

        assertFalse(names.contains("app.min.js"));
        assertFalse(names.contains("package-lock.json"));
        assertTrue(names.contains("viditelny.txt"));
    }

    /** The same three wildcards as the search box, or one field means what the other does not. */
    @Test
    @DisplayName("The percent sign is a wildcard here too")
    void thePercentSignIsAWildcardHereToo() {
        assertFalse(search(options -> options.setExcludedFiles("%.min.js")).contains("app.min.js"));
        assertFalse(search(options -> options.setExcludedFiles("app.m?n.js")).contains("app.min.js"));
    }

    @Test
    @DisplayName("A file without an extension is read as text")
    void aFileWithoutAnExtensionIsReadAsText() {
        assertTrue(search().contains("Dockerfile"));
    }

    /** A NUL byte in the opening kilobytes means this is not text, whatever it is. */
    @Test
    @DisplayName("A binary file without an extension is left alone")
    void aBinaryFileWithoutAnExtensionIsLeftAlone() {
        assertFalse(search().contains("data"));
    }

    @Test
    @DisplayName("Office scratch files are never listed")
    void officeScratchFilesAreNeverListed() {
        assertFalse(search(options -> options.setIncludeHidden(true)).contains("~$smlouva.txt"));
    }
}
