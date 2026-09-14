package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.testkit.office.Xls;
import cz.nyoncode.stopar.testkit.office.Xlsx;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A spreadsheet stores 46034 and a format; the sheet shows 12.01.2026. People search for what they saw,
 * in both formats and whatever regional settings the workstation carries. Ported from the original
 * SpreadsheetTests; the workbooks mirror what NPOI wrote there.
 */
class SpreadsheetTest {

    /** 12 January 2026. */
    private static final double DATE = 46034;

    static byte[] xlsx() {
        Xlsx workbook = new Xlsx().numberFormat(164, "dd.mm.yyyy");
        int spelledOut = workbook.style(164);
        int amount = workbook.style(4);
        int machineDate = workbook.style(14);
        workbook.sheet("List1")
                .number("A1", "46034", spelledOut)       // a format spelled out in the file
                .number("B1", "12480.5", amount)         // a format the file only numbers
                .number("C1", "46034", machineDate)      // "whatever short date this machine uses"
                .number("D1", "4471")                    // no format at all
                .text("E1", "faktura 2026");
        return workbook.build();
    }

    static byte[] xls() {
        Xls workbook = new Xls().format(164, "dd.mm.yyyy");
        int spelledOut = workbook.style(164);
        int amount = workbook.style(4);
        int machineDate = workbook.style(14);
        workbook.sheet("List1")
                .number(0, 0, DATE, spelledOut)
                .number(0, 1, 12480.5, amount)
                .number(0, 2, DATE, machineDate)
                .number(0, 3, 4471)
                .label(0, 4, "faktura 2026");
        return workbook.build();
    }

    private static String cell(String extension, byte[] bytes, String reference) throws IOException {
        List<TextBlock> blocks = Documents.blocks(extension, bytes);
        for (TextBlock block : blocks) {
            if (block.location().equals("List1!" + reference)) {
                // Czech groups thousands with a no-break space; normalising it keeps the expected values readable.
                return block.text().replace('\u00A0', ' ');
            }
        }
        throw new AssertionError(reference + " not in " + blocks);
    }

    private static String xlsx(String reference) throws IOException {
        return cell(".xlsx", xlsx(), reference);
    }

    private static String xls(String reference) throws IOException {
        return cell(".xls", xls(), reference);
    }

    @Test
    void shows_a_date_the_way_the_sheet_does() throws IOException {
        assertEquals("12.01.2026", xlsx("A1"));
        assertEquals("12.01.2026", xls("A1"));
    }

    @Test
    void shows_an_amount_the_way_the_sheet_does() throws IOException {
        assertEquals("12 480,50", xlsx("B1"));
        assertEquals("12 480,50", xls("B1"));
    }

    @Test
    void spells_out_the_date_format_the_file_leaves_to_the_machine() throws IOException {
        assertEquals("12.01.2026", xlsx("C1"));
        assertEquals("12.01.2026", xls("C1"));
    }

    @Test
    void leaves_an_unformatted_number_exactly_as_it_is_stored() throws IOException {
        assertEquals("4471", xlsx("D1"));
        assertEquals("4471", xls("D1"));
    }

    @Test
    void leaves_text_alone() throws IOException {
        assertEquals("faktura 2026", xlsx("E1"));
        assertEquals("faktura 2026", xls("E1"));
    }

    @Test
    void the_grouping_space_is_the_no_break_one() throws IOException {
        assertEquals("12\u00A0480,50", Documents.blocks(".xls", xls()).get(1).text());
    }

    @ParameterizedTest
    @ValueSource(strings = {"cs-CZ", "en-US", "de-DE"})
    void reads_the_same_whatever_the_workstation_is_set_to(String machine) throws IOException {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag(machine));
        try {
            for (String extension : new String[] {".xlsx", ".xls"}) {
                byte[] bytes = extension.equals(".xlsx") ? xlsx() : xls();
                assertEquals("12.01.2026", cell(extension, bytes, "A1"));
                assertEquals("12 480,50", cell(extension, bytes, "B1"));
                assertEquals("12.01.2026", cell(extension, bytes, "C1"));
                assertEquals("4471", cell(extension, bytes, "D1"));
            }
        } finally {
            Locale.setDefault(previous);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"12.01.2026", "12 480,50", "4471"})
    void a_search_finds_what_the_sheet_shows(String query, @TempDir Path root) throws IOException {
        Files.write(root.resolve("rozpocet.xlsx"), xlsx());
        Files.write(root.resolve("rozpocet.xls"), xls());

        Documents.Outcome outcome = Documents.search(root, query, SearchMode.CONTENT, false);

        // Both workbooks hold the same values, so both have to answer.
        assertEquals(2, outcome.results.size(), outcome.results + " " + outcome.errors);
    }
}
