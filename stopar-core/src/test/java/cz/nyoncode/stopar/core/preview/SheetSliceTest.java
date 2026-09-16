package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.model.TextBlock;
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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from SheetSliceTests: a slice of a spreadsheet around the match — the row it is on, the rows
 * either side, and the header above them.
 *
 * <p>The original built real workbooks. Slicing is done on the cells a workbook reader hands over,
 * so here the cells are handed over directly, in the order a reader produces them; reading the
 * workbooks themselves is covered where those readers live.
 */
class SheetSliceTest {

    private static final List<String> HEADER = Lists.of("Položka", "Zakázka", "Množství", "Cena");

    private static final String[][] DATA = {
            {"Beton C20/25", "2026/11", "48 m3", "112 400"},
            {"Výztuž B500B", "2026/12", "3,2 t", "88 900"},
            {"Bednění stěn", "2026/13", "210 m2", "64 300"},
            {"Izolace spodní", "2026/14", "180 m2", "41 750"},   // row 5, the one searched for
            {"Zásyp štěrkem", "2026/15", "95 m3", "27 100"},
            {"Terénní úpravy", "2026/16", "1 kpl", "18 400"},
    };

    @TempDir
    Path root;

    /** The budget sheet as cells, row by row, the header in row 1. */
    private static List<TextBlock> workbook() {
        List<TextBlock> blocks = new ArrayList<>();
        row(blocks, "Rozpočet", 1, HEADER.toArray(new String[0]));
        for (int r = 0; r < DATA.length; r++) {
            row(blocks, "Rozpočet", r + 2, DATA[r]);
        }
        return blocks;
    }

    private static void row(List<TextBlock> blocks, String sheet, int row, String... cells) {
        for (int c = 0; c < cells.length; c++) {
            if (cells[c] != null) {
                blocks.add(new TextBlock(sheet + "!" + SheetSlice.lettersOf(c + 1) + row, cells[c]));
            }
        }
    }

    private static int indexOf(List<TextBlock> blocks, String text) {
        for (int i = 0; i < blocks.size(); i++) {
            if (blocks.get(i).text().contains(text)) {
                return i;
            }
        }
        throw new AssertionError(text + " not in the sheet");
    }

    private static SheetSlice slice(List<TextBlock> blocks, String query, int radius, int maxCells) {
        return Objects.requireNonNull(Sheets.slice(blocks, indexOf(blocks, query), radius, maxCells));
    }

    private static SheetSlice slice(String query) {
        return slice(workbook(), query, Sheets.DEFAULT_RADIUS, Sheets.NO_BUDGET);
    }

    private static List<Integer> rows(SheetSlice slice) {
        List<Integer> rows = new ArrayList<>();
        for (SheetSlice.Line line : slice.lines()) {
            rows.add(line.row());
        }
        return rows;
    }

    private static SheetSlice.Line line(SheetSlice slice, int row) {
        for (SheetSlice.Line line : slice.lines()) {
            if (line.row() == row) {
                return line;
            }
        }
        throw new AssertionError("row " + row + " not in the slice");
    }

    @Test
    @DisplayName("Knows which cell matched")
    void knowsWhichCellMatched() {
        SheetSlice slice = slice("2026/14");

        assertEquals("Rozpočet", slice.sheet());
        assertEquals(5, slice.matchRow());
        assertEquals("B", slice.matchColumn());

        SheetSlice.Line line = line(slice, 5);
        assertTrue(Objects.requireNonNull(line.cell("B")).isMatch());
        assertFalse(Objects.requireNonNull(line.cell("A")).isMatch());
    }

    @Test
    @DisplayName("Brings the rows either side")
    void bringsTheRowsEitherSide() {
        SheetSlice slice = slice("2026/14");

        assertEquals(Arrays.asList(3, 4, 5, 6, 7), rows(slice));
        assertEquals("Bednění stěn", line(slice, 4).cells().get(0).text());
        assertEquals("Zásyp štěrkem", line(slice, 6).cells().get(0).text());
    }

    @Test
    @DisplayName("Brings the header so the number means something")
    void bringsTheHeader() {
        SheetSlice.Line header = slice("2026/14").header();

        assertNotNull(header);
        assertEquals(1, header.row());
        List<String> texts = new ArrayList<>();
        for (SheetSlice.Cell cell : header.cells()) {
            texts.add(cell.text());
        }
        assertEquals(HEADER, texts);
    }

    /** A match near the top of a sheet has the header inside its own window; it is drawn only once. */
    @Test
    @DisplayName("Does not repeat the header as a row of the slice")
    void doesNotRepeatTheHeaderAsARowOfTheSlice() {
        SheetSlice slice = slice("2026/11");

        assertEquals(2, slice.matchRow());
        assertNotNull(slice.header());
        assertEquals(1, Objects.requireNonNull(slice.header()).row());
        assertFalse(rows(slice).contains(1));
        assertEquals(2, slice.lines().get(0).row());
    }

    @Test
    @DisplayName("Leaves the header out when the match is in it")
    void leavesTheHeaderOutWhenTheMatchIsInIt() {
        SheetSlice slice = slice("Zakázka");

        assertEquals(1, slice.matchRow());
        assertNull(slice.header());
    }

    /** The panel shows two rows either side; the detached window asks for as many as it wants. */
    @Test
    @DisplayName("Reads as many rows as it is asked for")
    void readsAsManyRowsAsItIsAskedFor() {
        SheetSlice narrow = slice("2026/14");
        SheetSlice wide = slice(workbook(), "2026/14", 100, Sheets.NO_BUDGET);

        assertTrue(narrow.truncated());
        assertEquals(Arrays.asList(3, 4, 5, 6, 7), rows(narrow));

        // Six rows of data under a header, so a hundred either side is the whole thing.
        assertFalse(wide.truncated());
        assertEquals(Arrays.asList(2, 3, 4, 5, 6, 7), rows(wide));
    }

    /** Cells, not rows, are what a wide window costs — and what it cannot have without saying so. */
    @Test
    @DisplayName("Stops at the cell budget")
    void stopsAtTheCellBudget() {
        SheetSlice slice = slice(workbook(), "2026/14", 100, 8);

        assertTrue(slice.truncated());
        assertTrue(slice.lines().size() < 6);
    }

    /**
     * The next sheet of the workbook changes nothing about this one. The original kept reading and
     * took the first row of the next sheet for the header of this one.
     */
    @Test
    @DisplayName("A later sheet does not take the header away")
    void aLaterSheetDoesNotTakeTheHeaderAway() {
        List<TextBlock> blocks = workbook();
        row(blocks, "List2", 1, "Jiny", "list");
        row(blocks, "List2", 2, "a", "dalsi");

        SheetSlice slice = slice(blocks, "2026/16", Sheets.DEFAULT_RADIUS, Sheets.NO_BUDGET);

        assertEquals("Rozpočet", slice.sheet());
        assertEquals(1, Objects.requireNonNull(slice.header()).row());
        assertEquals("Položka", Objects.requireNonNull(slice.header()).cells().get(0).text());
        assertEquals(Arrays.asList(5, 6, 7), rows(slice));
    }

    @Test
    @DisplayName("A cell's formula after its value does not become a second cell")
    void aFormulaAfterTheValueIsDropped() {
        List<TextBlock> blocks = new ArrayList<>();
        blocks.add(new TextBlock("List1!A1", "celkem"));
        blocks.add(new TextBlock("List1!B1", "4471"));
        blocks.add(new TextBlock("List1!B1 (vzorec)", "SUM(A2:A9)"));

        SheetSlice slice = Objects.requireNonNull(Sheets.slice(blocks, 1, 2, Sheets.NO_BUDGET));

        assertEquals(2, slice.lines().get(0).cells().size());
        assertEquals("4471", Objects.requireNonNull(slice.lines().get(0).cell("B")).text());
    }

    @Test
    @DisplayName("A block that is not a cell has no slice")
    void aBlockThatIsNotACellHasNoSlice() {
        List<TextBlock> blocks = new ArrayList<>(workbook());
        blocks.add(new TextBlock("Komentář", "zakazka 4471"));

        assertNull(Sheets.slice(blocks, blocks.size() - 1, 2, Sheets.NO_BUDGET));
        assertNull(Sheets.slice(blocks, -1, 2, Sheets.NO_BUDGET));
    }

    // ---------------------------------------------------------------- columns

    /** A sheet with a hole in it: the header names four columns and the rows leave the third blank. */
    private static SheetSlice gapped() {
        List<TextBlock> blocks = new ArrayList<>();
        row(blocks, "List1", 1, HEADER.toArray(new String[0]));
        for (int r = 1; r <= 3; r++) {
            row(blocks, "List1", r + 1, "polozka " + r, r == 2 ? "zakazka 4471" : "2026/" + r, null, r + "00");
        }
        return slice(blocks, "4471", Sheets.DEFAULT_RADIUS, Sheets.NO_BUDGET);
    }

    /** Kept, the grid reads the way the sheet does; dropped, it closes up to what somebody filled in. */
    @Test
    @DisplayName("Shows or hides the columns nothing fills")
    void showsOrHidesTheColumnsNothingFills() {
        SheetSlice slice = gapped();

        assertEquals(Arrays.asList("A", "B", "C", "D"), slice.columns(7, true));
        assertEquals(Arrays.asList("A", "B", "D"), slice.columns(7, false));
    }

    /** The gap itself is drawn: A, B and D is a sheet with an empty C. */
    @Test
    @DisplayName("Draws the gap between columns that are far apart")
    void drawsTheGapBetweenColumnsThatAreFarApart() {
        List<TextBlock> blocks = new ArrayList<>();
        row(blocks, "List1", 1, "zakazka 4471", null, null, "vpravo");

        SheetSlice slice = slice(blocks, "zakazka", Sheets.DEFAULT_RADIUS, Sheets.NO_BUDGET);

        assertEquals(Arrays.asList("A", "B", "C", "D"), slice.columns(7, true));
        assertEquals(Arrays.asList("A", "D"), slice.columns(7, false));
    }

    @ParameterizedTest
    @CsvSource({"A, 1", "Z, 26", "AA, 27", "AB, 28", "BA, 53", "AZ, 52", "ZZ, 702", "AAA, 703"})
    @DisplayName("Counts columns the way a spreadsheet does")
    void countsColumnsTheWayASpreadsheetDoes(String column, int index) {
        assertEquals(index, SheetSlice.indexOf(column));
        assertEquals(column, SheetSlice.lettersOf(index));
    }

    @Test
    @DisplayName("Shows the columns the slice uses")
    void showsTheColumnsTheSliceUses() {
        assertEquals(Arrays.asList("A", "B", "C", "D"), slice("2026/14").columns());
    }

    @Test
    @DisplayName("Keeps the matched column in view on a wide sheet")
    void keepsTheMatchedColumnInViewOnAWideSheet() {
        List<TextBlock> blocks = new ArrayList<>();
        for (int r = 0; r < 4; r++) {
            String[] cells = new String[30];
            for (int c = 0; c < 30; c++) {
                cells[c] = r == 2 && c == 20 ? "zakazka 4471" : "b" + r + "-" + c;
            }
            row(blocks, "List1", r + 1, cells);
        }

        SheetSlice slice = slice(blocks, "zakazka", Sheets.DEFAULT_RADIUS, Sheets.NO_BUDGET);
        List<String> columns = slice.columns(7, true);

        assertEquals(7, columns.size());
        assertTrue(columns.contains(slice.matchColumn()));

        // Sheet order, not text order: U comes after T, and AA after Z rather than after A.
        List<String> sorted = new ArrayList<>(columns);
        sorted.sort(SheetSlice.COLUMN_ORDER);
        assertEquals(sorted, columns);
        assertEquals(Arrays.asList("A", "Z", "AA"), sortedColumns("AA", "A", "Z"));
    }

    private static List<String> sortedColumns(String... columns) {
        List<String> list = new ArrayList<>(Arrays.asList(columns));
        list.sort(SheetSlice.COLUMN_ORDER);
        return list;
    }

    // ---------------------------------------------------------------- reading the file

    @Test
    @DisplayName("Reads the slice straight out of the file")
    void readsTheSliceStraightOutOfTheFile() throws IOException {
        StringBuilder sb = new StringBuilder(String.join(";", HEADER)).append('\n');
        for (String[] row : DATA) {
            sb.append(String.join(";", row)).append('\n');
        }
        Path path = Searches.write(root.resolve("rozpocet.xlsx"), sb.toString());
        Extractors extractors = new Extractors(Lists.of(ContextTest.CELLS));

        SheetSlice slice = Sheets.read(extractors, path.toString(), 17, new SearchOptions(), Sheets.DEFAULT_RADIUS,
                Sheets.NO_BUDGET);

        assertNotNull(slice);
        assertEquals("List1", slice.sheet());
        assertEquals(5, slice.matchRow());
        assertEquals("B", slice.matchColumn());
        assertEquals(Arrays.asList(3, 4, 5, 6, 7), rows(slice));
    }

    @Test
    @DisplayName("A read that was stopped has no slice")
    void aStoppedReadHasNoSlice() throws IOException {
        StringBuilder sb = new StringBuilder(String.join(";", HEADER)).append('\n');
        for (String[] row : DATA) {
            sb.append(String.join(";", row)).append('\n');
        }
        Path path = Searches.write(root.resolve("rozpocet.xlsx"), sb.toString());
        Extractors extractors = new Extractors(Lists.of(ContextTest.CELLS));
        CancellationToken stopped = new CancellationToken();
        stopped.cancel();

        assertNull(Sheets.read(extractors, path.toString(), 17, new SearchOptions(), Sheets.DEFAULT_RADIUS,
                Sheets.NO_BUDGET, stopped));
    }

    @Test
    @DisplayName("A text file has no slice to read")
    void aTextFileHasNoSliceToRead() throws IOException {
        Path path = Searches.write(root.resolve("poznamka.txt"), "zakazka 4471\n");

        assertNull(Sheets.read(path.toString(), 0, new SearchOptions()));
    }

    @Test
    @DisplayName("A workbook that is gone has no slice")
    void aWorkbookThatIsGoneHasNoSlice() {
        assertNull(Sheets.read(root.resolve("neni.xlsx").toString(), 3, new SearchOptions()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Rozpočet!B5|Rozpočet|B|5",
            "List1!AB1207 (vzorec)|List1|AB|1207",
            "List1!ab12|List1|AB|12",
            "Komentář|||0",
            "Řádek 12|||0",
            "List1!|||0",
            "List1!B1234567890|||0"
    })
    @DisplayName("Reads a cell reference")
    void readsACellReference(String location, String sheet, String column, int row) {
        Sheets.Reference reference = Sheets.reference(location);

        if (sheet == null) {
            assertNull(reference);
            return;
        }
        assertNotNull(reference);
        assertEquals(sheet, reference.sheet());
        assertEquals(column, reference.column());
        assertEquals(row, reference.row());
    }
}
