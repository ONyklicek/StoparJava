package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.RandomInput;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from ContextTests: reading the neighbourhood of a match back out of the file. The engine
 * keeps the block that matched and nothing else, so everything here comes off the disk on demand and
 * has to land on the same block the search was standing on.
 *
 * <p>The spreadsheet cases of the original used real workbooks; here a small reader that turns
 * {@code a;b;c} lines into cells stands in for the workbook reader, because what is under test is
 * how a row is cut out of the cells, not how a workbook is read.
 */
class ContextTest {

    @TempDir
    Path root;

    /** What a hit is, and what came back around it. */
    private static final class Look {
        final Occurrence hit;
        final Surroundings around;

        Look(Occurrence hit, Surroundings around) {
            this.hit = hit;
            this.around = around;
        }
    }

    private Path text(String name, int lines) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= lines; i++) {
            sb.append("radek ").append(i).append(i == 400 ? " zakazka 4471" : "").append('\n');
        }
        return Searches.write(root.resolve(name), sb.toString());
    }

    /** Lines wide enough that a handful of them is already a budget's worth. */
    private Path wide(String name, int lines, int width, int match) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i <= lines; i++) {
            sb.append(i == match ? "zakazka 4471 " : "vypln ").append(Searches.repeat('x', width)).append('\n');
        }
        return Searches.write(root.resolve(name), sb.toString());
    }

    /** Thirty rows of six cells, "zakazka 4471" in C14. */
    private Path sheet(String name) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < 30; r++) {
            for (int c = 0; c < 6; c++) {
                if (c > 0) {
                    sb.append(';');
                }
                sb.append(r == 13 && c == 2 ? "zakazka 4471" : "bunka " + (r + 1) + "-" + (c + 1));
            }
            sb.append('\n');
        }
        return Searches.write(root.resolve(name), sb.toString());
    }

    /** Cells as a workbook reader hands them over: "List1!C14", row by row. */
    static final DocumentReader CELLS = new DocumentReader() {
        @Override
        public String id() {
            return "cells-test";
        }

        @Override
        public Set<String> extensions() {
            return Collections.singleton(".xlsx");
        }

        @Override
        public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) throws IOException {
            String all = new String(input.readAll(Integer.MAX_VALUE), StandardCharsets.UTF_8);
            String[] rows = all.split("\n");
            for (int r = 0; r < rows.length; r++) {
                String[] cells = rows[r].split(";", -1);
                for (int c = 0; c < cells.length; c++) {
                    if (!cells[c].isEmpty()) {
                        sink.accept("List1!" + SheetSlice.lettersOf(c + 1) + (r + 1), cells[c]);
                    }
                }
            }
        }
    };

    private static final Extractors WITH_CELLS = new Extractors(Lists.of(CELLS));

    private Look look(Path path, String query) {
        return look(path, query, Context.DEFAULT_RADIUS, Context.NO_BUDGET);
    }

    /** Finds the hit the way the engine does, then asks for its surroundings. */
    private Look look(Path path, String query, int radius, int budget) {
        SearchOptions options = Searches.options(root, query);
        Occurrence hit = Searches.run(new SearchEngine(WITH_CELLS), options, CancellationToken.none())
                .at(path).occurrences().get(0);
        return new Look(hit, Context.read(WITH_CELLS, path.toString(), hit.blockIndex(), options, radius, budget));
    }

    private static List<String> locations(List<TextBlock> blocks) {
        List<String> locations = new ArrayList<>();
        for (TextBlock block : blocks) {
            locations.add(block.location());
        }
        return locations;
    }

    private static TextBlock last(List<TextBlock> blocks) {
        return blocks.get(blocks.size() - 1);
    }

    @Test
    @DisplayName("Reads the lines around a line in a text file")
    void readsTheLinesAroundALine() throws IOException {
        Look look = look(text("velky.log", 1000), "zakazka");

        assertEquals("Řádek 400", look.hit.location());
        assertEquals(Context.DEFAULT_RADIUS, look.around.before().size());
        assertEquals(Context.DEFAULT_RADIUS, look.around.after().size());

        // Contiguous and in order, on both sides of the one that matched.
        assertEquals("Řádek 396", look.around.before().get(0).location());
        assertEquals("Řádek 399", last(look.around.before()).location());
        assertEquals("Řádek 401", look.around.after().get(0).location());
        assertEquals("Řádek 404", last(look.around.after()).location());
    }

    @Test
    @DisplayName("The public overloads read through the standard readers")
    void thePublicOverloadsReadThroughTheStandardReaders() throws IOException {
        Path path = text("velky.log", 1000);
        Look look = look(path, "zakazka");
        SearchOptions options = Searches.options(root, "zakazka");

        Surroundings around = Context.read(path.toString(), look.hit.blockIndex(), options);

        assertEquals(locations(look.around.before()), locations(around.before()));
        assertEquals(locations(look.around.after()), locations(around.after()));
    }

    @Test
    @DisplayName("Stops at the edges of the file")
    void stopsAtTheEdgesOfTheFile() throws IOException {
        Path path = Searches.write(root.resolve("kratky.txt"), "prvni\nzakazka 4471\ntreti\n");

        Surroundings around = look(path, "zakazka").around;

        assertEquals(1, around.before().size());
        assertEquals(1, around.after().size());
    }

    @Test
    @DisplayName("Reads the whole row around a cell")
    void readsTheWholeRowAroundACell() throws IOException {
        Look look = look(sheet("tabulka.xlsx"), "zakazka");

        assertEquals("List1!C14", look.hit.location());

        // The row is what a person means by "where the hit is", so the window is the row: the two
        // cells before it and the three after, and nothing out of row 13 or row 15.
        assertEquals(Lists.of("List1!A14", "List1!B14"), locations(look.around.before()));
        assertEquals(Lists.of("List1!D14", "List1!E14", "List1!F14"), locations(look.around.after()));
    }

    @Test
    @DisplayName("A name match has no surroundings to read")
    void aNameMatchHasNoSurroundingsToRead() throws IOException {
        Path path = Searches.write(root.resolve("zakazka-4471.txt"), "uvnitr nic\n");

        SearchOptions options = Searches.options(root, "zakazka");
        options.setMode(SearchMode.FILE_NAMES);
        Occurrence hit = Searches.run(options).at(path).occurrences().get(0);

        assertEquals(-1, hit.blockIndex());
        assertTrue(Context.read(path.toString(), hit.blockIndex(), options).isEmpty());
    }

    @Test
    @DisplayName("A file that is gone simply has no surroundings")
    void aFileThatIsGoneSimplyHasNoSurroundings() {
        SearchOptions options = Searches.options(root, "zakazka");
        assertSame(Surroundings.NONE, Context.read(root.resolve("neexistuje.txt").toString(), 5, options));
    }

    @Test
    @DisplayName("A block past the end of the file has no surroundings")
    void aBlockPastTheEndHasNoSurroundings() throws IOException {
        Path path = Searches.write(root.resolve("kratky.txt"), "prvni\ndruhy\n");
        assertTrue(Context.read(path.toString(), 7, Searches.options(root, "x")).isEmpty());
    }

    /**
     * Ten lines, and the token of the read cancelled once the seventh is out, as moving to the next row
     * does: past the block asked for, with the lines after it only partly read.
     */
    private static final DocumentReader CANCELS_PART_WAY = new DocumentReader() {
        @Override
        public String id() {
            return "cancels-test";
        }

        @Override
        public Set<String> extensions() {
            // An extension of its own: the built-in text reader keeps .txt.
            return Collections.singleton(".zastaveni");
        }

        @Override
        public void read(String extension, RandomInput input, ReadContext context, BlockSink sink) {
            for (int i = 1; i <= 10; i++) {
                sink.accept("Řádek " + i, "radek " + i);
                if (i == 7) {
                    context.token().cancel();
                }
            }
        }
    };

    @Test
    @DisplayName("A read already stopped does not open the file and has no surroundings")
    void aStoppedReadHasNoSurroundings() throws IOException {
        Path path = text("velky.log", 1000);
        Look look = look(path, "zakazka");
        CancellationToken stopped = new CancellationToken();
        stopped.cancel();

        assertSame(Surroundings.NONE, Context.read(path.toString(), look.hit.blockIndex(),
                Searches.options(root, "zakazka"), stopped));
    }

    @Test
    @DisplayName("A read stopped part-way returns nothing rather than the part read so far")
    void aReadStoppedPartWayReturnsNothing() throws IOException {
        Path path = Searches.write(root.resolve("deset.zastaveni"), "x\n");
        Extractors extractors = new Extractors(Lists.of(CANCELS_PART_WAY));
        SearchOptions options = Searches.options(root, "x");

        assertSame(Surroundings.NONE, Context.read(extractors, path.toString(), 5, options,
                Context.DEFAULT_RADIUS, Context.NO_BUDGET, new CancellationToken()));

        // The same read with nobody to stop it gets to the block and around it.
        Surroundings whole = Context.read(extractors, path.toString(), 5, options,
                Context.DEFAULT_RADIUS, Context.NO_BUDGET, CancellationToken.none());
        assertEquals("Řádek 5", last(whole.before()).location());
    }

    /** The detached window is the one somebody reads in, so it asks for far more than the panel. */
    @Test
    @DisplayName("Reads as wide a window as it is asked for")
    void readsAsWideAWindowAsItIsAskedFor() throws IOException {
        Surroundings around = look(text("velky.log", 1000), "zakazka", 24, Context.NO_BUDGET).around;

        assertEquals(24, around.before().size());
        assertEquals(24, around.after().size());
        assertEquals("Řádek 376", around.before().get(0).location());
        assertEquals("Řádek 424", last(around.after()).location());

        // A thousand lines went on either side of what came back, and the window has to say so.
        assertTrue(around.truncated());
    }

    /** Reaching both ends is the one case where the preview may claim to be the whole file. */
    @Test
    @DisplayName("Knows when it has the whole file")
    void knowsWhenItHasTheWholeFile() throws IOException {
        Path path = Searches.write(root.resolve("kratky.txt"), "prvni\ndruhy\nzakazka 4471\nctvrty\npaty\n");

        assertFalse(look(path, "zakazka", 400, Context.NO_BUDGET).around.truncated());

        // The same file through the panel's peephole is a part of it, and says so.
        assertTrue(look(path, "zakazka", 1, Context.NO_BUDGET).around.truncated());
    }

    /**
     * Blocks come off the reader up to 64 kB apiece, so a wide window over a big file has to stop at
     * a number of characters rather than at a number of blocks — and admit that it did.
     */
    @Test
    @DisplayName("Stops at the budget rather than filling memory")
    void stopsAtTheBudgetRatherThanFillingMemory() throws IOException {
        Surroundings around = look(wide("siroky.log", 40, 2000, 20), "zakazka", 400, 5000).around;

        assertTrue(around.blocks() <= 4);
        assertTrue(around.truncated());

        // The blocks that came back are the ones next to the match, not whatever came first.
        assertEquals("Řádek 19", last(around.before()).location());
        assertEquals("Řádek 21", around.after().get(0).location());
    }

    /**
     * A spreadsheet answers with the row the match is in, and a row is the whole answer — a wider
     * window cannot make it wider, and no budget can cut it short. What it must not do is call that
     * the whole file.
     */
    @Test
    @DisplayName("A row is the whole answer however it is asked for")
    void aRowIsTheWholeAnswerHoweverItIsAskedFor() throws IOException {
        Path path = sheet("tabulka.xlsx");

        Surroundings narrow = look(path, "zakazka").around;
        Surroundings wide = look(path, "zakazka", 768, 40).around;

        assertEquals(locations(narrow.before()), locations(wide.before()));
        assertEquals(locations(narrow.after()), locations(wide.after()));

        // Thirty rows of six cells; the rest of them are still there and unread.
        assertTrue(narrow.truncated());
        assertTrue(wide.truncated());
    }

    /** One read serves both windows: the panel takes the middle of what the wide one asked for. */
    @Test
    @DisplayName("Narrows to the blocks nearest the match")
    void narrowsToTheBlocksNearestTheMatch() throws IOException {
        Surroundings wide = look(text("velky.log", 1000), "zakazka", 24, Context.NO_BUDGET).around;

        Surroundings panel = wide.narrowed(Context.DEFAULT_RADIUS);

        assertEquals(Context.DEFAULT_RADIUS, panel.before().size());
        assertEquals(Context.DEFAULT_RADIUS, panel.after().size());
        assertEquals("Řádek 396", panel.before().get(0).location());
        assertEquals("Řádek 404", last(panel.after()).location());
        assertTrue(panel.truncated());

        // Nothing to cut, nothing new to admit.
        Surroundings whole = new Surroundings(Lists.<TextBlock>of(), Lists.<TextBlock>of(), false);
        assertSame(whole, whole.narrowed(Context.DEFAULT_RADIUS));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "List1!C14|List1!14",
            "List1!C14 (vzorec)|List1!14",
            "Můj list!AB1207|Můj list!1207",
            "Komentář|",
            "Řádek 12|",
            "List1!|",
            "List1!14|"
    })
    @DisplayName("Knows which locations share a row")
    void knowsWhichLocationsShareARow(String location, String expected) {
        assertEquals(expected, Context.cell(location));
    }

    @ParameterizedTest
    @CsvSource({".xlsx, true", ".XLS, true", ".xlsm, true", ".csv, false", ".txt, false", "'', false"})
    @DisplayName("Knows which formats number their blocks by cell")
    void knowsWhichFormatsNumberTheirBlocksByCell(String extension, boolean expected) {
        assertEquals(expected, Context.isSpreadsheet(extension));
    }
}
