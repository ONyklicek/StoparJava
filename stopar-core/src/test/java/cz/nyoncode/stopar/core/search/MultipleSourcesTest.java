package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.query.Join;
import cz.nyoncode.stopar.core.testing.Searches;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from MultipleSourcesTests: two shares and three words. What somebody is looking for is one
 * search to them, and running it twice and reading two tables is not the same thing at all.
 *
 * <p>The folder lists are written with this platform's separator; the original used drive letters.
 */
class MultipleSourcesTest {

    private static final String SEP = File.separator;

    /** A drive on Windows, a mount point elsewhere. */
    private static final String DRIVE = Searches.WINDOWS ? "S:" : SEP + "mnt" + SEP + "s";

    @TempDir
    Path stem;

    private Path first;
    private Path second;

    private static String path(String... segments) {
        return DRIVE + SEP + String.join(SEP, segments);
    }

    @BeforeEach
    void files() throws IOException {
        first = stem.resolve("Sklad A").resolve("Zakazky 2025");
        second = stem.resolve("Sklad B").resolve("Zakazky 2026");

        Searches.write(first.resolve("loni.txt"), "faktura za dodavku\nzaplaceno v breznu\n");
        Searches.write(second.resolve("letos.txt"), "objednavka na material\nfaktura 2026 splatna v cervnu\n");

        // The words are in the file but never in the same paragraph, which is the whole point of
        // asking the file rather than the block.
        Searches.write(second.resolve("zprava.txt"),
                "Uvodni odstavec o pocasi.\n\nDruhy odstavec zminuje Novaka.\n\nTreti odstavec mluvi o smlouve.\n");
        Searches.write(second.resolve("jenom-novak.txt"), "Tady je Novak a nic jineho.\n");
    }

    private static SearchOptions roots(String... roots) {
        SearchOptions options = new SearchOptions();
        options.setRoots(Arrays.asList(roots));
        return options;
    }

    private static SearchOptions options(String query, Path... roots) {
        List<String> list = new ArrayList<>();
        for (Path root : roots) {
            list.add(root.toString());
        }
        SearchOptions options = new SearchOptions();
        options.setRoots(list);
        options.setQuery(query);
        options.setMode(SearchMode.CONTENT);
        options.setIgnoreDiacritics(true);
        return options;
    }

    // ------------------------------------------------------------------ the list of folders

    @Test
    @DisplayName("One folder still reads as one folder")
    void oneFolderStillReadsAsOneFolder() {
        SearchOptions options = new SearchOptions();
        options.setRootPath(path("Zakazky"));

        assertEquals(path("Zakazky"), options.getRootPath());
        assertEquals(Collections.singletonList(path("Zakazky")), options.rootList());
    }

    @Test
    @DisplayName("The same folder twice is one folder")
    void theSameFolderTwiceIsOneFolder() {
        SearchOptions options = roots(path("Zakazky"), path("zakazky") + SEP, "  ", path("Zakazky"));

        assertEquals(Collections.singletonList(path("Zakazky")), options.rootList());
    }

    /** A folder inside another one would hand every file under it to the search twice. */
    @Test
    @DisplayName("A folder inside another one is dropped")
    void aFolderInsideAnotherOneIsDropped() {
        assertEquals(Collections.singletonList(path("Zakazky")),
                roots(path("Zakazky"), path("Zakazky", "2026", "Novak")).rootList());
    }

    @Test
    @DisplayName("The wider folder wins whichever way round they were typed")
    void theWiderFolderWins() {
        assertEquals(Collections.singletonList(path("Zakazky")),
                roots(path("Zakazky", "2026"), path("Zakazky")).rootList());
    }

    @Test
    @DisplayName("Two folders that merely start alike are both kept")
    void twoFoldersThatMerelyStartAlikeAreBothKept() {
        assertEquals(Arrays.asList(path("Zakazky"), path("Zakazky 2026")),
                roots(path("Zakazky"), path("Zakazky 2026")).rootList());
    }

    @Test
    @DisplayName("A file is told which of the folders it came from")
    void aFileIsToldWhichFolderItCameFrom() {
        String share = SEP + SEP + "nas" + SEP + "archiv";
        List<String> roots = Arrays.asList(path("Zakazky"), share);

        assertEquals(share, SearchOptions.rootFor(roots, share + SEP + "2019" + SEP + "smlouva.pdf"));
        assertEquals(path("Zakazky"), SearchOptions.rootFor(roots, path("Zakazky", "2026", "smlouva.pdf")));
        assertEquals("", SearchOptions.rootFor(roots, path("jinde", "smlouva.pdf")));
    }

    // ------------------------------------------------------------------ searching both

    @Test
    @DisplayName("Searches every folder it was given")
    void searchesEveryFolderItWasGiven() {
        List<String> found = Searches.run(options("faktura", first, second)).names();

        assertTrue(found.contains("loni.txt"));
        assertTrue(found.contains("letos.txt"));
    }

    @Test
    @DisplayName("Lists a file once even when the folders overlap")
    void listsAFileOnceEvenWhenTheFoldersOverlap() {
        Searches.Outcome outcome = Searches.run(options("faktura", second, second.getParent()));

        outcome.single("letos.txt");
    }

    /** One share being down is exactly the case where half a result set would pass for the whole. */
    @Test
    @DisplayName("Says which folder could not be opened and searches the rest")
    void saysWhichFolderCouldNotBeOpened() {
        Path missing = stem.resolve("StoparChybi");

        Searches.Outcome outcome = Searches.run(options("faktura", first, missing));

        assertTrue(outcome.found("loni.txt"));
        assertTrue(outcome.errors.stream().anyMatch(e -> e.path().equals(missing.toString())), outcome.errors.toString());
    }

    // ------------------------------------------------------------------ several terms

    private SearchOptions terms(Join join, String... terms) {
        SearchOptions options = options(terms[0], second);
        options.setTerms(Arrays.asList(terms).subList(1, terms.length));
        options.setTermJoin(join);
        return options;
    }

    /**
     * The crux. Three words are hardly ever one paragraph, so asking each paragraph for all of them
     * finds nothing — and "nic nenalezeno" is the one answer that must not be made up.
     */
    @Test
    @DisplayName("All the terms are asked of the file, not of one paragraph")
    void allTheTermsAreAskedOfTheFile() {
        Searches.Outcome outcome = Searches.run(terms(Join.ALL, "pocasi", "Novaka", "smlouve"));

        assertEquals(Collections.singletonList("zprava.txt"), outcome.names());
    }

    @Test
    @DisplayName("A file with only one of the terms is not a hit")
    void aFileWithOnlyOneOfTheTermsIsNotAHit() {
        List<String> found = Searches.run(terms(Join.ALL, "Novak", "smlouve")).names();

        assertTrue(found.contains("zprava.txt"));
        assertFalse(found.contains("jenom-novak.txt"));
    }

    @Test
    @DisplayName("Any of the terms is enough when that is what was asked")
    void anyOfTheTermsIsEnough() {
        List<String> found = Searches.run(terms(Join.ANY, "Novak", "smlouve")).names();

        assertTrue(found.contains("zprava.txt"));
        assertTrue(found.contains("jenom-novak.txt"));
    }

    /** A word in the name and a word inside is still a file that holds both. */
    @Test
    @DisplayName("The name counts towards the terms as much as the text does")
    void theNameCountsTowardsTheTerms() {
        SearchOptions options = terms(Join.ALL, "letos", "objednavka");
        options.setMode(SearchMode.BOTH);

        assertEquals(Collections.singletonList("letos.txt"), Searches.run(options).names());
    }

    @Test
    @DisplayName("Every term is counted where it was found")
    void everyTermIsCountedWhereItWasFound() {
        assertEquals(2, Searches.run(terms(Join.ALL, "objednavka", "faktura")).single("letos.txt").hitCount());
    }

    // ------------------------------------------------------------------ the marks themselves

    private static List<MatchSpan> marks(String text, Join join, String... terms) {
        SearchOptions options = new SearchOptions();
        options.setQuery(terms[0]);
        options.setTerms(Arrays.asList(terms).subList(1, terms.length));
        options.setTermJoin(join);
        options.setIgnoreDiacritics(true);
        return new TermMatcher(options, false).matches(text);
    }

    /** Two terms landing on the same characters are one mark, not two drawn over each other. */
    @Test
    @DisplayName("Terms that overlap are marked once")
    void termsThatOverlapAreMarkedOnce() {
        assertEquals(Collections.singletonList(new MatchSpan(8, 7)), marks("tady je faktura", Join.ANY, "fakt", "faktura"));
    }

    @Test
    @DisplayName("Marks that merely touch stay two")
    void marksThatMerelyTouchStayTwo() {
        assertEquals(2, marks("abab", Join.ANY, "ab").size());
    }

    @Test
    @DisplayName("The marks come out in the order the text reads")
    void theMarksComeOutInReadingOrder() {
        List<MatchSpan> marks = marks("smlouva a faktura", Join.ANY, "faktura", "smlouva");

        assertEquals(2, marks.size());
        assertEquals(0, marks.get(0).start());
        assertEquals(10, marks.get(1).start());
    }

    @Test
    @DisplayName("The tally decides for the whole file")
    void theTallyDecidesForTheWholeFile() {
        SearchOptions options = new SearchOptions();
        options.setQuery("Novak");
        options.setTerms(Collections.singletonList("smlouve"));
        TermMatcher all = new TermMatcher(options, false);
        options.setTermJoin(Join.ANY);
        TermMatcher any = new TermMatcher(options, false);

        boolean[] tally = all.newTally();
        all.matches("zminuje Novaka", tally);
        assertFalse(all.holds(tally));
        assertTrue(any.holds(tally));
        all.matches("mluvi o smlouve", tally);
        assertTrue(all.holds(tally));
        assertEquals(2, all.terms());
    }
}
