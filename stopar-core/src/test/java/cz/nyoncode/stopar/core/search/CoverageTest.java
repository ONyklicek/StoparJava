package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.FileInput;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Locations;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.FileNames;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from CoverageTests: what the search looks at, and what it says when it deliberately looks
 * at less. "Nothing found" is indistinguishable from the truth and therefore the worst thing a search
 * tool can say about what it did not read. The cases about what sits inside a ZIP need the archive
 * reader and belong to its module.
 */
class CoverageTest {

    @TempDir
    Path root;

    private Path folder;

    @BeforeEach
    void files() throws IOException {
        folder = root.resolve("Zakazka 2026");

        // Nothing can be read out of a drawing, but its name is still a name.
        Searches.write(folder.resolve("faktura-2026.dwg"), new byte[] {1, 2, 3, 4});

        // An extension nobody put on a list, holding perfectly ordinary text.
        Searches.write(folder.resolve("popis.prj"), "projekt faktura 2026\n");

        Searches.write(folder.resolve("poznamka.txt"), "tady je faktura 2026\n");

        // An empty but valid archive, to count how many files the walk picked up.
        Searches.write(folder.resolve("archiv.zip"),
                new byte[] {0x50, 0x4B, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
    }

    /**
     * A drawing: binary, but with its layer and text entities sitting in it as plain bytes, which is
     * exactly the shape a crude scan could still dig noise out of.
     */
    private static byte[] drawing() {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write("AC1032".getBytes(StandardCharsets.US_ASCII), 0, 6);
        bytes.write(new byte[] {0, 0, 0, 0, 0, 1, 0, 0, 0}, 0, 9);
        for (int i = 0; i < 900; i++) {
            bytes.write(i % 251);
        }
        byte[] layer = "HLADINA_KOTY".getBytes(StandardCharsets.US_ASCII);
        bytes.write(layer, 0, layer.length);
        bytes.write(new byte[] {0, 0, 3, 0}, 0, 4);
        byte[] text = "Zakazka 2026/14".getBytes(StandardCharsets.US_ASCII);
        bytes.write(text, 0, text.length);
        bytes.write(new byte[] {0, 0, 0, 0}, 0, 4);
        return bytes.toByteArray();
    }

    private static List<TextBlock> blocks(Path path, SearchOptions options) throws IOException {
        Extractors extractors = Extractors.standard();
        try (FileInput input = new FileInput(path)) {
            return extractors.extractAll(FileNames.lowerExtension(path.getFileName().toString()), input,
                    ReadContext.of(options, extractors));
        }
    }

    private SearchOptions options(String query, SearchMode mode) {
        SearchOptions options = Searches.options(root, query);
        options.setMode(mode);
        return options;
    }

    @Test
    @DisplayName("A binary file is read but yields nothing")
    void aBinaryFileIsReadButYieldsNothing() throws IOException {
        // "Opens it" means a file stream, not the program that made it. What it costs is one 8 kB
        // read to decide there is no text in it. (The original also counted running processes;
        // the core never starts one, so there is nothing of the kind to count here.)
        Path drawing = Searches.write(folder.resolve("vykres.dwg"), drawing());

        assertTrue(blocks(drawing, new SearchOptions()).isEmpty());
    }

    @Test
    @DisplayName("A drawing is never scanned for text that is not readable in it")
    void aDrawingIsNeverScannedForText() throws IOException {
        // Naming the extension in the filter used to switch a byte scan on for it, and the scan then
        // answered ordinary queries with noise. Invented hits are worse than no hits.
        Path drawing = Searches.write(folder.resolve("vykres.dwg"), drawing());
        SearchOptions filtered = new SearchOptions();
        filtered.setExtensions("dwg");

        assertTrue(blocks(drawing, new SearchOptions()).isEmpty());
        assertTrue(blocks(drawing, filtered).isEmpty());
    }

    @Test
    @DisplayName("Both modes find a file by name even when nothing can be read out of it")
    void bothModesFindAFileByName() {
        assertTrue(Searches.run(options("faktura", SearchMode.BOTH)).found("faktura-2026.dwg"));
        assertTrue(Searches.run(options("faktura", SearchMode.FILE_NAMES)).found("faktura-2026.dwg"));
    }

    @Test
    @DisplayName("An extension nobody listed is searched when it holds text")
    void anExtensionNobodyListedIsSearchedWhenItHoldsText() {
        // The point of deciding by content: a list of extensions can only ever be a list of the
        // formats somebody thought of.
        FileResult found = Searches.run(options("faktura", SearchMode.CONTENT)).single("popis.prj");
        assertEquals("Řádek 1", found.location());
    }

    @Test
    @DisplayName("A binary file yields nothing however it is named")
    void aBinaryFileYieldsNothingHoweverItIsNamed() {
        Searches.Outcome outcome = Searches.run(options("faktura", SearchMode.CONTENT));

        // It is opened now — it just has no text in it, which is a different thing from never
        // having been looked at.
        assertFalse(outcome.found("faktura-2026.dwg"));
        assertTrue(outcome.found("poznamka.txt"));
    }

    @Test
    @DisplayName("The folder name answers in every mode that looks at names")
    void theFolderNameAnswersInEveryModeThatLooksAtNames() {
        assertTrue(Searches.run(options("Zakazka", SearchMode.BOTH)).results.stream()
                .anyMatch(r -> r.location().equals(Locations.FOLDER_NAME)));
        assertTrue(Searches.run(options("Zakazka", SearchMode.FILE_NAMES)).results.stream()
                .anyMatch(r -> r.location().equals(Locations.FOLDER_NAME)));
        assertFalse(Searches.run(options("Zakazka", SearchMode.CONTENT)).results.stream()
                .anyMatch(r -> r.location().equals(Locations.FOLDER_NAME)));
    }

    @Test
    @DisplayName("The folder name stays quiet when the file itself matched")
    void theFolderNameStaysQuietWhenTheFileItselfMatched() {
        FileResult note = Searches.run(options("faktura", SearchMode.BOTH)).single("poznamka.txt");

        assertTrue(note.occurrences().stream().noneMatch(o -> o.location().equals(Locations.FOLDER_NAME)));
    }

    @Test
    @DisplayName("The folder that was searched is not a name to match on")
    void theSearchedFolderItselfIsNotMatched() {
        // Searching inside "Zakazka 2026" for "Zakazka" must not list every file in it.
        SearchOptions options = Searches.options(folder, "Zakazka");
        options.setMode(SearchMode.FILE_NAMES);

        assertTrue(Searches.run(options).results.isEmpty());
    }

    @Test
    @DisplayName("A file over the size limit is reported rather than dropped")
    void aFileOverTheSizeLimitIsReported() throws IOException {
        Path big = Searches.write(folder.resolve("velky.txt"), Searches.repeat('x', 2_000_000) + "\nfaktura 2026\n");

        SearchOptions options = options("faktura", SearchMode.CONTENT);
        options.setMaxFileSizeMb(1);

        Searches.Outcome outcome = Searches.run(options);

        assertEquals(1, outcome.summary.filesTooBig());
        assertEquals(0, outcome.summary.errors());
        assertFalse(outcome.found("velky.txt"));
        assertTrue(outcome.errors.stream().anyMatch(e -> e.path().equals(big.toString()) && e.reason().contains("větší")),
                outcome.errors.toString());
    }

    @Test
    @DisplayName("A file over the limit whose name matches still says why it was not read")
    void aFileOverTheLimitWhoseNameMatchesSaysWhy() throws IOException {
        Searches.write(folder.resolve("faktura-velka.txt"), Searches.repeat('x', 2_000_000) + "\nfaktura 2026\n");

        SearchOptions options = options("faktura", SearchMode.BOTH);
        options.setMaxFileSizeMb(1);

        FileResult file = Searches.run(options).single("faktura-velka.txt");
        assertTrue(file.nameOnly());
        assertTrue(file.nameOnlyNote().contains("větší než 1 MB"), file.nameOnlyNote());
    }

    @Test
    @DisplayName("A size limit of zero means there is none")
    void aSizeLimitOfZeroMeansThereIsNone() throws IOException {
        Searches.write(folder.resolve("velky.txt"), Searches.repeat('x', 2_000_000) + "\nfaktura 2026\n");

        SearchOptions options = options("faktura", SearchMode.CONTENT);
        options.setMaxFileSizeMb(0);

        Searches.Outcome outcome = Searches.run(options);

        assertEquals(0, outcome.summary.filesTooBig());
        assertTrue(outcome.found("velky.txt"));
    }

    @Test
    @DisplayName("An archive is not even opened when the search skips archives")
    void anArchiveIsNotEvenOpenedWhenTheSearchSkipsArchives() {
        SearchOptions without = options("faktura", SearchMode.CONTENT);
        without.setSearchZip(false);
        SearchOptions with = options("faktura", SearchMode.CONTENT);
        with.setSearchZip(true);

        // The archive is counted into the progress bar only when it is going to be read.
        assertEquals(Searches.run(without).summary.filesScanned() + 1, Searches.run(with).summary.filesScanned());
    }

    @Test
    @DisplayName("An expression that runs away is listed rather than swallowed")
    void anExpressionThatRunsAwayIsListed() throws IOException {
        Path trap = Searches.write(folder.resolve("past.txt"), Searches.repeat('a', 44) + "!\n");

        // (a+)+$ in the original; Java 9+ memoises that one, and a backreference switches the memo off.
        SearchOptions options = options("(a+)+\\1?$", SearchMode.CONTENT);
        options.setUseRegex(true);

        Searches.Outcome outcome = Searches.run(options);

        assertEquals(1, outcome.summary.filesTooSlow());
        assertEquals(0, outcome.summary.errors());
        assertTrue(outcome.errors.stream().anyMatch(e -> e.path().equals(trap.toString()) && e.reason().contains("složitý")),
                outcome.errors.toString());
    }

    @Test
    @DisplayName("A file with no line breaks arrives in pieces")
    void aFileWithNoLineBreaksArrivesInPieces() throws IOException {
        // One 300 kB line used to become one block, and the search then built an index map over it.
        Path single = Searches.write(folder.resolve("jeden-radek.json"), Searches.repeat('x', 300_000) + "faktura");

        List<TextBlock> blocks = blocks(single, new SearchOptions());

        assertTrue(blocks.size() > 1);
        for (TextBlock block : blocks) {
            assertTrue(block.text().length() <= 64 * 1024);
        }
        assertTrue(blocks.get(blocks.size() - 1).text().endsWith("faktura"));
    }

    @Test
    @DisplayName("Markup arrives without the script it carries")
    void markupArrivesWithoutTheScriptItCarries() throws IOException {
        Path page = Searches.write(folder.resolve("stranka.html"),
                "<html><head><style>b{color:red}</style></head><body><!-- pozn > uvnitr -->"
                        + "<div>zakazka 4471</div><script>var tajne = '<div>ne</div>';</script></body></html>");

        List<TextBlock> blocks = blocks(page, new SearchOptions());

        assertTrue(blocks.stream().anyMatch(b -> b.text().contains("zakazka 4471")));
        assertTrue(blocks.stream().noneMatch(b -> b.text().contains("tajne")));
        assertTrue(blocks.stream().noneMatch(b -> b.text().contains("color:red")));
        assertTrue(blocks.stream().noneMatch(b -> b.text().contains("pozn")));
    }
}
