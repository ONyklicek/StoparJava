package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.testing.Searches;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from SourceFileTests. A project folder is mostly source and configuration files, and
 * skipping them used to be silent.
 */
class SourceFileTest {

    @TempDir
    Path root;

    @BeforeEach
    void files() throws IOException {
        write("index.php", "<?php\n$zakazka = 4471;   // číslo zákazky\necho $zakazka;\n");
        write("app.js", "const zakazka = 4471;\nconsole.log('zakazka', zakazka);\n");
        write("style.css", ".zakazka { color: red; }\n");
        write("nastaveni.yml", "zakazka: 4471\nsklad: Brno\n");
        write("Program.cs", "var zakazka = 4471; // poznámka\n");
        write("stranka.aspx", "<html><body><h1>Zakazka 4471</h1><script>var x=1;</script></body></html>");
        write("vykres.dwg", "binary-ish content mentioning zakazka");
    }

    private void write(String name, String content) throws IOException {
        Searches.write(root.resolve(name), content);
    }

    private Searches.Outcome search(String query, String extensions) {
        SearchOptions options = Searches.options(root, query);
        options.setExtensions(extensions);
        return Searches.run(options);
    }

    @ParameterizedTest
    @ValueSource(strings = {"index.php", "app.js", "style.css", "nastaveni.yml", "Program.cs"})
    @DisplayName("Source and configuration files are searched by default")
    void sourceAndConfigurationFilesAreSearchedByDefault(String name) {
        assertTrue(search("zakazka", "").found(name));
    }

    @Test
    @DisplayName("Filtering by a source extension works")
    void filteringBySourceExtensionWorks() {
        List<FileResult> results = search("zakazka", "php;js").results;

        assertEquals(2, results.size());
        for (FileResult result : results) {
            assertTrue(Arrays.asList("php", "js").contains(result.type()), result.type());
        }
    }

    @Test
    @DisplayName("Source files report the line")
    void sourceFilesReportTheLine() {
        assertEquals("Řádek 2", search("zakazky", "").single("index.php").location());
    }

    /** Markup goes through the tag stripper, so the tags stay out of the preview. */
    @Test
    @DisplayName("Markup files are read without their tags")
    void markupFilesAreReadWithoutTheirTags() {
        String text = search("Zakazka", "").single("stranka.aspx").occurrences().get(0).text();

        assertFalse(text.contains("<h1>"));
        assertTrue(text.contains("Zakazka 4471"));
    }

    @Test
    @DisplayName("A format that cannot be read is reported rather than ignored")
    void aFormatThatCannotBeReadIsReported() {
        Extractors extractors = Extractors.standard();
        assertTrue(extractors.unreadable(Arrays.asList(".php", ".js", ".txt")).isEmpty());

        List<String> unreadable = extractors.unreadable(Arrays.asList(".dwg", ".jpg", ".php", ".DWG"));

        assertEquals(Arrays.asList(".dwg", ".jpg"), unreadable);
        assertTrue(extractors.unreadable(null).isEmpty());
    }

    @Test
    @DisplayName("A drawing is still findable by its name")
    void aDrawingIsStillFindableByItsName() {
        SearchOptions options = Searches.options(root, "vykres");
        options.setMode(SearchMode.FILE_NAMES);

        assertTrue(Searches.run(options).found("vykres.dwg"));
    }
}
