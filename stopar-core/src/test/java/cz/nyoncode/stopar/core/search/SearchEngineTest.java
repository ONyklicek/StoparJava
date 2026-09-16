package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Locations;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.ScanPhase;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SearchSummary;
import cz.nyoncode.stopar.core.testing.SampleTree;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.CancellationToken;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from SearchEngineTests over a tree of formats the core reads itself. The Office cases of
 * the original (a cell of .xlsx/.xls, a paragraph of .docx, a slide of .pptx, a document inside a
 * ZIP) belong to the module that reads those formats.
 */
class SearchEngineTest {

    @TempDir
    static Path temp;

    private static SampleTree tree;

    @BeforeAll
    static void createTree() throws IOException {
        tree = SampleTree.create(temp);
    }

    private static String location(List<FileResult> results, String name) {
        for (FileResult result : results) {
            if (result.fileName().equals(name)) {
                return result.location();
            }
        }
        return "(nenalezeno)";
    }

    @ParameterizedTest
    @CsvSource({"poznamka.txt, Řádek 2", "utf8.txt, Řádek 2", "dopis.rtf, Řádek 2", "stranka.html, Řádek 3",
            "zprava.eml, Řádek 5"})
    @DisplayName("Reports the exact place inside the document")
    void reportsTheExactPlaceInsideTheDocument(String file, String expected) {
        List<FileResult> results = tree.search(file.equals("utf8.txt") ? "splatna" : "Zakazka");
        assertEquals(expected, location(results, file));
    }

    @Test
    @DisplayName("Leaves archives alone when not asked")
    void leavesArchivesAloneWhenNotAsked() {
        SearchOptions with = tree.options("Zakazka");
        SearchOptions without = tree.options("Zakazka");
        without.setSearchZip(false);

        Searches.Outcome skipped = Searches.run(without);

        assertFalse(skipped.found("archiv.zip"));
        // Not even counted: an archive nobody is going to open stays out of the progress bar.
        assertEquals(Searches.run(with).summary.filesScanned() - 1, skipped.summary.filesScanned());
    }

    /**
     * The point of grouping: several matches inside one block become one occurrence, so a page with
     * fourteen hits is one passage to read rather than fourteen near-identical rows.
     */
    @Test
    @DisplayName("Matches in one block become a single occurrence")
    void matchesInOneBlockBecomeASingleOccurrence() {
        FileResult file = Searches.run(tree.options("zakazka")).single("opakovani.txt");

        assertEquals(4, file.hitCount());
        assertEquals(2, file.occurrences().size());
        assertEquals(3, file.occurrences().get(0).count());
        assertEquals(1, file.occurrences().get(1).count());
    }

    @Test
    @DisplayName("An occurrence keeps the whole block and the positions point into it")
    void occurrenceKeepsTheWholeBlock() {
        Occurrence occurrence = Searches.run(tree.options("zakazka")).single("opakovani.txt").occurrences().get(0);

        assertTrue(occurrence.text().contains("na jednom radku"));
        for (MatchSpan span : occurrence.matches()) {
            assertEquals("zakazka", occurrence.text().substring(span.start(), span.end()));
        }
        assertEquals(0, occurrence.blockIndex());
    }

    @Test
    @DisplayName("The occurrence caption carries the count")
    void occurrenceCaptionCarriesTheCount() {
        FileResult file = Searches.run(tree.options("zakazka")).single("opakovani.txt");

        assertEquals("Řádek 1 · 3×", file.occurrences().get(0).caption());
        assertEquals("Řádek 2", file.occurrences().get(1).caption());
    }

    @Test
    @DisplayName("File name mode never opens the file")
    void fileNameModeNeverOpensTheFile() {
        List<FileResult> results = tree.search("Zakazka", SearchMode.FILE_NAMES);

        assertFalse(results.isEmpty());
        for (FileResult result : results) {
            assertTrue(result.location().equals(Locations.FILE_NAME) || result.location().equals(Locations.FOLDER_NAME),
                    result.fileName() + " hlásí " + result.location());
        }
    }

    @Test
    @DisplayName("File name mode accepts a mask")
    void fileNameModeAcceptsAMask() {
        List<FileResult> results = tree.search("faktura*2026*.pdf", SearchMode.FILE_NAMES);

        assertEquals(1, results.size());
        assertEquals("faktura-2026-0042.pdf", results.get(0).fileName());
        assertEquals(Locations.FILE_NAME, results.get(0).location());
    }

    /** A mask that starts with a star is a piece of the name, and the mark is that piece. */
    @Test
    @DisplayName("A mask open at both ends marks only what was asked for")
    void aMaskOpenAtBothEndsMarksOnlyWhatWasAskedFor() {
        FileResult match = Searches.run(tree.options("*2026-0042*", SearchMode.FILE_NAMES)).single("faktura-2026-0042.pdf");

        Occurrence occurrence = match.occurrences().get(0);
        assertEquals(Locations.FILE_NAME, occurrence.location());
        assertEquals(1, occurrence.matches().size());
        MatchSpan span = occurrence.matches().get(0);
        assertEquals("2026-0042", occurrence.text().substring(span.start(), span.end()));
    }

    /** A star typed into the content search used to be looked for as the character itself. */
    @ParameterizedTest
    @ValueSource(strings = {"Zakazka*4471", "Zakazka%4471", "*Zakazka*"})
    @DisplayName("Content mode takes a wildcard")
    void contentModeTakesAWildcard(String query) {
        assertTrue(Searches.run(tree.options(query)).found("poznamka.txt"));
    }

    @Test
    @DisplayName("A name-only match says so")
    void aNameOnlyMatchSaysSo() {
        FileResult match = Searches.run(tree.options("faktura", SearchMode.BOTH)).single("faktura-2026-0099.txt");

        assertTrue(match.nameOnly());
        assertNull(match.unreadableReason());
        assertTrue(match.nameOnlyNote().contains("názvu souboru"), match.nameOnlyNote());
    }

    /**
     * Not found and could not be read are different answers, and the grid has to say which. The
     * original used a text file wearing a .pdf extension against the real PDF reader; here a reader
     * that refuses the file stands in for it, since the behaviour belongs to the engine.
     */
    @Test
    @DisplayName("An unreadable file explains itself instead")
    void anUnreadableFileExplainsItselfInstead() {
        DocumentReader refusing = new DocumentReader() {
            @Override
            public String id() {
                return "pdf-test";
            }

            @Override
            public Set<String> extensions() {
                return Collections.singleton(".pdf");
            }

            @Override
            public void read(String extension, cz.nyoncode.stopar.core.io.RandomInput input,
                             cz.nyoncode.stopar.core.extract.ReadContext context,
                             cz.nyoncode.stopar.core.extract.BlockSink sink) throws IOException {
                throw new ExtractionFailedException("Soubor není platné PDF.");
            }
        };
        SearchEngine engine = new SearchEngine(new Extractors(Collections.singletonList(refusing)));

        Searches.Outcome outcome = Searches.run(engine, tree.options("faktura", SearchMode.BOTH), CancellationToken.none());
        FileResult match = outcome.single("faktura-2026-0042.pdf");

        assertTrue(match.nameOnly());
        assertNotNull(match.unreadableReason());
        assertTrue(match.nameOnlyNote().contains("PDF"), match.nameOnlyNote());
        assertTrue(outcome.errors.stream().anyMatch(e -> e.path().equals(tree.pathTo("faktura-2026-0042.pdf").toString())));
        assertEquals(1, outcome.summary.errors());
    }

    @Test
    @DisplayName("A reader that cannot be loaded costs its file, not the search thread and the files after it")
    void aReaderThatCannotBeLoadedCostsOnlyItsFile() {
        DocumentReader unloadable = new DocumentReader() {
            @Override
            public String id() {
                return "pdf-test";
            }

            @Override
            public Set<String> extensions() {
                return Collections.singleton(".pdf");
            }

            @Override
            public void read(String extension, cz.nyoncode.stopar.core.io.RandomInput input,
                             cz.nyoncode.stopar.core.extract.ReadContext context,
                             cz.nyoncode.stopar.core.extract.BlockSink sink) {
                throw new NoClassDefFoundError("cz/nyoncode/stopar/reader/pdf/PdfFile");
            }
        };
        SearchOptions options = tree.options("faktura", SearchMode.BOTH);
        options.setMaxDegreeOfParallelism(1);
        SearchSummary expected = Searches.run(options).summary;

        Searches.Outcome outcome = Searches.run(new SearchEngine(new Extractors(Collections.singletonList(unloadable))),
                options, CancellationToken.none());

        assertEquals(expected.filesScanned(), outcome.summary.filesScanned());
        assertTrue(outcome.errors.stream().anyMatch(e -> e.path().equals(tree.pathTo("faktura-2026-0042.pdf").toString())
                && e.reason().contains("Spusťte Stopaře znovu")), outcome.errors.toString());
    }

    @Test
    @DisplayName("Content mode ignores the file name")
    void contentModeIgnoresTheFileName() {
        assertFalse(Searches.run(tree.options("faktura-2026-0042", SearchMode.CONTENT)).found("faktura-2026-0042.pdf"));
    }

    @Test
    @DisplayName("The extension filter limits what is opened")
    void extensionFilterLimitsWhatIsOpened() {
        SearchOptions options = tree.options("Zakazka");
        options.setExtensions("rtf");

        List<FileResult> results = Searches.run(options).results;
        assertEquals(1, results.size());
        assertEquals("rtf", results.get(0).type());
    }

    @Test
    @DisplayName("Cancellation is reported")
    void cancellationIsReported() {
        CancellationToken token = new CancellationToken();
        token.cancel();

        Searches.Outcome outcome = Searches.run(new SearchEngine(), tree.options("Zakazka"), token);

        assertTrue(outcome.summary.cancelled());
        assertEquals(ScanPhase.CANCELLED, outcome.progress.get(outcome.progress.size() - 1).phase());
    }

    @Test
    @DisplayName("A finished run says it finished")
    void aFinishedRunSaysItFinished() {
        Searches.Outcome outcome = Searches.run(tree.options("Zakazka"));
        SearchSummary summary = outcome.summary;

        assertFalse(summary.cancelled());
        assertEquals(outcome.results.size(), summary.filesMatched());
        assertEquals(ScanPhase.FINISHED, outcome.progress.get(outcome.progress.size() - 1).phase());
        assertEquals(100.0, outcome.progress.get(outcome.progress.size() - 1).percent());
    }

    @Test
    @DisplayName("A missing folder is an error, not a crash")
    void aMissingFolderIsAnErrorNotACrash() {
        SearchOptions options = tree.options("cokoli");
        options.setRootPath(tree.root().resolve("tahle-slozka-neexistuje").toString());

        Searches.Outcome outcome = Searches.run(options);

        assertTrue(outcome.results.isEmpty());
        assertFalse(outcome.errors.isEmpty());
    }

    /** The pane is read by the people the application is for; the JDK's messages are English. */
    @Test
    @DisplayName("An unreadable file is explained in Czech")
    void anUnreadableFileIsExplainedInCzech() {
        FileSystemException locked = new FileSystemException("C:\\zakazka.docx", null,
                "The process cannot access the file because it is being used by another process");

        String described = SearchEngine.describe(locked);

        assertEquals("Soubor je právě otevřený v jiném programu.", described);
        assertFalse(described.toLowerCase(java.util.Locale.ROOT).contains("process"));
    }

    @Test
    @DisplayName("Any other read failure is explained in Czech too")
    void anyOtherReadFailureIsExplainedInCzechToo() {
        assertEquals("Soubor se nepodařilo přečíst.", SearchEngine.describe(new IOException("Insufficient system resources.")));
        assertEquals("Přístup odepřen.", SearchEngine.describe(new AccessDeniedException("x")));
        assertEquals("Soubor už neexistuje.", SearchEngine.describe(new NoSuchFileException("x")));
        assertEquals(QueryTooSlowException.MESSAGE, SearchEngine.describe(new QueryTooSlowException()));
    }

    @Test
    @DisplayName("The hit count keeps running past the kept previews")
    void hitCountKeepsRunningPastTheKeptPreviews() {
        SearchOptions options = tree.options("zakazka");
        options.setMaxHitsPerFile(2);

        FileResult file = Searches.run(options).single("opakovani.txt");

        assertEquals(4, file.hitCount());
        assertTrue(file.keptMatches() <= 2);
    }

    @Test
    @DisplayName("One worker finds what many workers find")
    void oneWorkerFindsWhatManyFind() {
        SearchOptions one = tree.options("zakazka");
        one.setMaxDegreeOfParallelism(1);
        SearchOptions many = tree.options("zakazka");
        many.setMaxDegreeOfParallelism(8);

        assertEquals(Searches.run(one).names(), Searches.run(many).names());
    }
}
