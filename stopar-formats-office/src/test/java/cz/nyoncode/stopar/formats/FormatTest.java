package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.testkit.office.OfficeSamples;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static cz.nyoncode.stopar.formats.Documents.anyText;
import static cz.nyoncode.stopar.formats.Documents.blocks;
import static cz.nyoncode.stopar.formats.Documents.contains;
import static cz.nyoncode.stopar.testkit.office.OfficeSamples.NEEDLE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every office format the program says it can read, read. Ported from the original FormatTests. */
class FormatTest {

    private static Stream<Arguments> everyExtension() {
        List<Arguments> all = new ArrayList<>();
        add(all, "Word", () -> OfficeSamples.wordOpenXml(NEEDLE), ".docx", ".docm", ".dotx", ".dotm");
        add(all, "Excel", () -> OfficeSamples.excelOpenXml(NEEDLE), ".xlsx", ".xlsm", ".xltx", ".xltm");
        add(all, "PowerPoint", () -> OfficeSamples.powerPointOpenXml(NEEDLE), ".pptx", ".pptm", ".ppsx", ".potx", ".potm");
        add(all, "OpenDocument", () -> OfficeSamples.openDocument(NEEDLE), ".odt", ".ods", ".odp");
        add(all, "Word 97", OfficeSamples::wordBinary, ".doc", ".dot");
        add(all, "Excel 97", () -> OfficeSamples.excelBinary(NEEDLE), ".xls", ".xlt");
        add(all, "Archiv", () -> OfficeSamples.archive(NEEDLE), ".zip");
        add(all, "Hrubé prohledání", () -> OfficeSamples.compoundFile(NEEDLE), ".ppt", ".pps", ".msg");
        add(all, "Excel binárně", () -> OfficeSamples.binaryWorkbook(NEEDLE), ".xlsb");
        return all.stream();
    }

    private static void add(List<Arguments> all, String family, Supplier<byte[]> build, String... extensions) {
        for (String extension : extensions) {
            all.add(Arguments.of(family, extension, build));
        }
    }

    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("everyExtension")
    void every_format_gives_up_its_text(String family, String extension, Supplier<byte[]> build) throws IOException {
        List<TextBlock> blocks = blocks(extension, build.get());

        assertFalse(blocks.isEmpty(), family);
        assertTrue(anyText(blocks, NEEDLE), family + " " + blocks);
    }

    @Test
    void the_office_readers_are_registered_for_exactly_their_extensions() {
        Extractors extractors = Extractors.standard();
        for (String extension : new String[] {".docx", ".docm", ".dotx", ".dotm", ".xlsx", ".xlsm", ".xltx", ".xltm",
                ".pptx", ".pptm", ".ppsx", ".potx", ".potm", ".odt", ".ods", ".odp", ".doc", ".dot", ".xls", ".xlt", ".zip"}) {
            assertTrue(extractors.isSupported(extension), extension);
        }
        assertTrue(extractors.hasBinaryFallback(".doc"));
        assertTrue(extractors.hasBinaryFallback(".dot"));
        assertTrue(extractors.hasBinaryFallback(".xls"));
        assertTrue(extractors.hasBinaryFallback(".xlt"));
        assertFalse(extractors.hasBinaryFallback(".docx"));
        assertFalse(extractors.hasBinaryFallback(".xlsx"));
        assertFalse(extractors.hasBinaryFallback(".odt"));
        assertFalse(extractors.hasBinaryFallback(".zip"));
    }

    // ---------------------------------------------------------------- where it was

    @Test
    void a_word_document_says_which_paragraph() throws IOException {
        assertTrue(contains(blocks(".docx", OfficeSamples.wordOpenXml(NEEDLE)), "Odstavec 2", NEEDLE));
    }

    @Test
    void a_workbook_says_which_sheet_and_cell() throws IOException {
        List<TextBlock> blocks = blocks(".xlsx", OfficeSamples.excelOpenXml(NEEDLE));
        assertTrue(contains(blocks, "List1!C14", NEEDLE), blocks.toString());
    }

    @Test
    void a_presentation_says_which_slide() throws IOException {
        assertTrue(contains(blocks(".pptx", OfficeSamples.powerPointOpenXml(NEEDLE)), "Snímek 2", NEEDLE));
    }

    @Test
    void an_old_workbook_says_which_sheet_and_cell() throws IOException {
        List<TextBlock> blocks = blocks(".xls", OfficeSamples.excelBinary(NEEDLE));
        assertTrue(contains(blocks, "List1!B7", NEEDLE), blocks.toString());
    }

    @Test
    void an_old_format_says_that_the_place_is_only_approximate() throws IOException {
        // Nothing in a .msg says where in the document the text sat, so the column says so.
        List<TextBlock> blocks = blocks(".msg", OfficeSamples.compoundFile("Zákazka 4471 pro Řezáče"));

        assertTrue(blocks.stream().anyMatch(b -> b.location().startsWith("Hrubé prohledání")));
        assertFalse(blocks.stream().anyMatch(b -> b.location().startsWith("Odstavec")));
        assertTrue(anyText(blocks, "Řezáče"));
        assertTrue(anyText(blocks, "Nabidka pro nemocnici"));
    }

    // ---------------------------------------------------------------- what the format can do

    @Test
    void a_word_97_document_is_read_piece_by_piece() throws IOException {
        List<TextBlock> blocks = blocks(".doc", OfficeSamples.wordBinary());

        assertTrue(contains(blocks, "Odstavec 1", NEEDLE), blocks.toString());
        assertTrue(contains(blocks, "Odstavec 2", "Řezáče"), blocks.toString());
    }

    @Test
    void a_phrase_split_across_runs_is_still_found() throws IOException {
        byte[] bytes = OfficeSamples.wordOpenXmlSplitRuns();

        assertFalse(rawPart(bytes, "word/document.xml").contains(NEEDLE));
        assertTrue(anyText(blocks(".docx", bytes), NEEDLE));
    }

    @Test
    void an_open_document_is_read_the_same_way_a_word_one_is() throws IOException {
        assertTrue(contains(blocks(".odt", OfficeSamples.openDocument(NEEDLE)), "Odstavec 2", NEEDLE));
    }

    @Test
    void blocks_come_in_document_order() throws IOException {
        List<TextBlock> blocks = blocks(".docx", OfficeSamples.wordOpenXml(NEEDLE));
        assertEquals("Odstavec 1", blocks.get(0).location());
        assertEquals("Uvodni odstavec.", blocks.get(0).text());
        assertEquals("Odstavec 2", blocks.get(1).location());
    }

    private static String rawPart(byte[] bytes, String name) throws IOException {
        ZipArchive zip = ZipArchive.open(new BytesInput(bytes));
        ZipArchive.Entry entry = zip.entry(name);
        if (entry == null) {
            throw new AssertionError(name);
        }
        try (InputStream in = zip.open(entry)) {
            return new String(BytesInput.copyOf(in, Long.MAX_VALUE).readAll(Integer.MAX_VALUE), StandardCharsets.UTF_8);
        }
    }
}
