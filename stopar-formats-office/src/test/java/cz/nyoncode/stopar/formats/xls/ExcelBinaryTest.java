package cz.nyoncode.stopar.formats.xls;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.testkit.office.CompoundFileWriter;
import cz.nyoncode.stopar.testkit.office.Xls;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExcelBinaryTest {

    private static List<TextBlock> read(byte[] bytes) throws IOException {
        List<TextBlock> blocks = new ArrayList<>();
        new ExcelBinaryReader().read(".xls", new BytesInput(bytes),
                ReadContext.of(new SearchOptions(), Extractors.standard()), BlockSink.into(blocks));
        return blocks;
    }

    private static List<String> lines(List<TextBlock> blocks) {
        List<String> lines = new ArrayList<>();
        for (TextBlock block : blocks) {
            lines.add(block.location() + " = " + block.text().replace('\u00A0', ' '));
        }
        return lines;
    }

    @Test
    void rk_numbers_are_decoded() {
        assertEquals(4471.0, BiffWorkbook.rk(Xls.rkInteger(4471)));
        assertEquals(-7.0, BiffWorkbook.rk(Xls.rkInteger(-7)));
        assertEquals(12.34, BiffWorkbook.rk(Xls.rkCents(1234)), 1e-12);
        assertEquals(0.5, BiffWorkbook.rk(Xls.rkDouble(0.5)));
        assertEquals(1024.0, BiffWorkbook.rk(Xls.rkDouble(1024.0)));
        // the documented example: 0x3FF00000 is 1.0
        assertEquals(1.0, BiffWorkbook.rk(0x3FF00000));
        assertEquals(0.01, BiffWorkbook.rk(0x3FF00001), 1e-12);
    }

    @Test
    void every_kind_of_value_cell_is_read() throws IOException {
        Xls workbook = new Xls();
        int threeDecimals = workbook.style(164);
        workbook.format(164, "0.000");
        workbook.sheet("Hodnoty")
                .label(0, 0, "sdílený text")
                .inlineLabel(0, 1, "vlastní text")
                .number(0, 2, 3.14159, threeDecimals)
                .rk(1, 0, Xls.rkInteger(4471), Xls.DEFAULT_STYLE)
                .rk(1, 1, Xls.rkCents(1250), Xls.DEFAULT_STYLE)
                .mulrk(2, 0, Xls.rkInteger(1), Xls.rkInteger(2), Xls.rkDouble(0.5))
                .bool(3, 0, true)
                .bool(3, 1, false)
                .error(3, 2, 0x07)
                .formula(4, 0, 42, Xls.DEFAULT_STYLE)
                .formulaText(4, 1, "vypočtený text")
                .formulaBool(4, 2, true)
                .formulaError(4, 3, 0x2A);

        assertEquals(Arrays.asList(
                "Hodnoty!A1 = sdílený text",
                "Hodnoty!B1 = vlastní text",
                "Hodnoty!C1 = 3,142",
                "Hodnoty!A2 = 4471",
                "Hodnoty!B2 = 12,5",
                "Hodnoty!A3 = 1",
                "Hodnoty!B3 = 2",
                "Hodnoty!C3 = 0,5",
                "Hodnoty!A4 = TRUE",
                "Hodnoty!B4 = FALSE",
                "Hodnoty!C4 = #DIV/0!",
                "Hodnoty!A5 = 42",
                "Hodnoty!B5 = vypočtený text",
                "Hodnoty!C5 = TRUE",
                "Hodnoty!D5 = #N/A"), lines(read(workbook.build())));
    }

    @Test
    void a_formula_gives_its_value_and_never_a_formula_block() throws IOException {
        Xls workbook = new Xls();
        workbook.sheet("List1").number(0, 0, 1).number(0, 1, 2).formula(0, 2, 3, Xls.DEFAULT_STYLE);

        List<TextBlock> blocks = read(workbook.build());
        assertEquals(Arrays.asList("List1!A1 = 1", "List1!B1 = 2", "List1!C1 = 3"), lines(blocks));
        assertFalse(blocks.stream().anyMatch(b -> b.location().contains("vzorec")));
    }

    @Test
    void cells_come_by_row_then_column_whatever_order_the_records_are_in() throws IOException {
        Xls workbook = new Xls();
        workbook.sheet("List1")
                .label(5, 2, "F")
                .label(0, 1, "B")
                .label(0, 0, "A")
                .label(5, 0, "D")
                .label(0, 0, "A znovu")
                .label(27, 27, "AB28");

        assertEquals(Arrays.asList("List1!A1 = A znovu", "List1!B1 = B", "List1!A6 = D", "List1!C6 = F", "List1!AB28 = AB28"),
                lines(read(workbook.build())));
    }

    @Test
    void blank_cells_are_left_out() throws IOException {
        Xls workbook = new Xls();
        workbook.sheet("List1").label(0, 0, "   ").inlineLabel(0, 1, "").label(0, 2, "x");
        assertEquals(Arrays.asList("List1!C1 = x"), lines(read(workbook.build())));
    }

    @Test
    void sheets_are_named_and_chart_sheets_skipped() throws IOException {
        Xls workbook = new Xls();
        workbook.sheet("První").label(0, 0, "jedna");
        workbook.chartSheet("Graf");
        workbook.sheet("Třetí").label(0, 0, "tři");

        assertEquals(Arrays.asList("První!A1 = jedna", "Třetí!A1 = tři"), lines(read(workbook.build())));
    }

    @Test
    void strings_split_across_continue_records_are_joined() throws IOException {
        StringBuilder longAnsi = new StringBuilder();
        StringBuilder longWide = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            longAnsi.append("faktura ").append(i).append(' ');
            longWide.append("Řezáč ").append(i).append(' ');
        }
        Xls workbook = new Xls().recordLimit(50);
        workbook.sheet("List1")
                .label(0, 0, longAnsi.toString())
                .label(1, 0, longWide.toString())
                .label(2, 0, "krátký")
                .inlineLabel(3, 0, longWide.toString())
                .formulaText(4, 0, longAnsi.toString());

        assertEquals(Arrays.asList(
                "List1!A1 = " + longAnsi,
                "List1!A2 = " + longWide,
                "List1!A3 = krátký",
                "List1!A4 = " + longWide,
                "List1!A5 = " + longAnsi), lines(read(workbook.build())));
    }

    @Test
    void the_same_strings_in_real_record_sizes_split_too() throws IOException {
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 2000; i++) {
            big.append("Žluťoučký kůň ").append(i).append(' ');
        }
        Xls workbook = new Xls();
        workbook.sheet("List1").label(0, 0, big.toString()).label(1, 0, "za ním");
        assertEquals(Arrays.asList("List1!A1 = " + big, "List1!A2 = za ním"), lines(read(workbook.build())));
    }

    @Test
    void dates_follow_the_workbook_date_system() throws IOException {
        Xls workbook = new Xls().date1904();
        int date = workbook.style(14);
        workbook.sheet("List1").number(0, 0, 46034 - 1462, date);
        assertEquals(Arrays.asList("List1!A1 = 12.01.2026"), lines(read(workbook.build())));
    }

    @Test
    void a_locked_workbook_says_so() {
        Xls workbook = new Xls().locked();
        workbook.sheet("List1").label(0, 0, "tajné");
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class, () -> read(workbook.build()));
        assertEquals("Sešit Excelu je chráněný heslem.", failure.getMessage());
        assertTrue(failure.isLocked());
    }

    @Test
    void an_excel_95_workbook_is_not_read_as_biff8() {
        Xls workbook = new Xls();
        workbook.sheet("List1").label(0, 0, "x");
        byte[] stream = workbook.stream();
        stream[4] = 0x00;
        stream[5] = 0x05;
        byte[] file = new CompoundFileWriter().stream("Book", stream).build();

        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class, () -> read(file));
        assertEquals("Sešit Excelu je poškozený nebo v neobvyklém formátu.", failure.getMessage());
    }

    @Test
    void a_workbook_stream_called_book_is_read_too() throws IOException {
        Xls workbook = new Xls();
        workbook.sheet("List1").label(0, 0, "x");
        byte[] file = new CompoundFileWriter().stream("Book", workbook.stream()).build();
        assertEquals(Arrays.asList("List1!A1 = x"), lines(read(file)));
    }

    @Test
    void a_compound_file_without_a_workbook_is_damaged() {
        byte[] file = new CompoundFileWriter().stream("WordDocument", new byte[100]).build();
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class, () -> read(file));
        assertEquals("Sešit Excelu je poškozený nebo v neobvyklém formátu.", failure.getMessage());
    }

    @Test
    void cell_references_count_columns_like_excel() {
        assertEquals("A1", ExcelBinaryReader.reference(0, 0));
        assertEquals("Z10", ExcelBinaryReader.reference(9, 25));
        assertEquals("AA1", ExcelBinaryReader.reference(0, 26));
        assertEquals("IV65536", ExcelBinaryReader.reference(65535, 255));
    }
}
