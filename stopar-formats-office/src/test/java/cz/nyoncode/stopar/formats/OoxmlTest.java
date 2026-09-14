package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.testkit.office.CompoundFileWriter;
import cz.nyoncode.stopar.testkit.office.Docx;
import cz.nyoncode.stopar.testkit.office.Odf;
import cz.nyoncode.stopar.testkit.office.Pptx;
import cz.nyoncode.stopar.testkit.office.Xlsx;
import cz.nyoncode.stopar.testkit.office.ZipWriter;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static cz.nyoncode.stopar.formats.Documents.blocks;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The rules of the Office Open XML and OpenDocument readers, one at a time. */
class OoxmlTest {

    private static final String W = "xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";

    private static List<String> lines(List<TextBlock> blocks) {
        List<String> lines = new ArrayList<>();
        for (TextBlock block : blocks) {
            lines.add(block.location() + " = " + block.text());
        }
        return lines;
    }

    // ---------------------------------------------------------------- Word

    @Test
    void word_parts_come_in_a_fixed_order_each_numbered_on_its_own() throws IOException {
        byte[] docx = new Docx()
                .document("tělo")
                .comments("komentář")
                .footer(1, "zápatí")
                .header(10, "desáté záhlaví")
                .header(2, "druhé záhlaví")
                .endnotes("vysvětlivka")
                .footnotes("první poznámka", "druhá poznámka")
                .header(1, "první záhlaví")
                .build();

        assertEquals(Arrays.asList(
                "Odstavec 1 = tělo",
                "Záhlaví 1 = první záhlaví",
                "Záhlaví 2 = druhé záhlaví",
                "Záhlaví 10 = desáté záhlaví",
                "Zápatí 1 = zápatí",
                "Poznámka pod čarou 1 = první poznámka",
                "Poznámka pod čarou 2 = druhá poznámka",
                "Vysvětlivka 1 = vysvětlivka",
                "Komentář 1 = komentář"), lines(blocks(".docx", docx)));
    }

    @Test
    void empty_paragraphs_count_towards_the_number() throws IOException {
        byte[] docx = new Docx().documentXml("<w:p/><w:p></w:p><w:p><w:r><w:t> </w:t></w:r></w:p>" + Docx.paragraph("čtvrtý")).build();
        assertEquals(Arrays.asList("Odstavec 4 = čtvrtý"), lines(blocks(".docx", docx)));
    }

    @Test
    void tabs_and_breaks_are_spaces_and_insignificant_white_space_is_not_text() throws IOException {
        byte[] docx = new Docx().documentXml(
                "<w:p><w:r><w:t>a</w:t><w:tab/><w:t>b</w:t><w:br/><w:t>c</w:t><w:cr/><w:t>d</w:t></w:r></w:p>"
                        + "<w:p><w:r><w:t>x</w:t></w:r><w:r><w:t> </w:t></w:r><w:r><w:t>y</w:t></w:r></w:p>"
                        + "<w:p><w:r><w:t>x</w:t></w:r><w:r><w:t xml:space=\"preserve\"> </w:t></w:r><w:r><w:t>y</w:t></w:r></w:p>"
                        + "<w:p>\n  <w:r><w:t><![CDATA[<cdata>]]></w:t></w:r>\n</w:p>").build();

        assertEquals(Arrays.asList("Odstavec 1 = a b c d", "Odstavec 2 = xy", "Odstavec 3 = x y", "Odstavec 4 = <cdata>"),
                lines(blocks(".docx", docx)));
    }

    @Test
    void a_paragraph_inside_a_paragraph_does_not_end_the_outer_one() throws IOException {
        byte[] docx = new Docx().documentXml("<w:p><w:r><w:t>vnější </w:t></w:r><w:r><w:txbxContent><w:p><w:r><w:t>vnitřní</w:t>"
                + "</w:r></w:p></w:txbxContent></w:r><w:r><w:t> konec</w:t></w:r></w:p>").build();
        assertEquals(Arrays.asList("Odstavec 1 = vnější vnitřní konec"), lines(blocks(".docx", docx)));
    }

    @Test
    void broken_xml_ends_the_part_and_keeps_what_was_read() throws IOException {
        byte[] docx = new Docx()
                .part("word/document.xml", "<?xml version=\"1.0\"?><w:document " + W + "><w:body>"
                        + Docx.paragraph("první") + Docx.paragraph("druhý") + "<w:p><w:r><w:t>třetí</w:t></w:x>")
                .header(1, "záhlaví")
                .build();
        assertEquals(Arrays.asList("Odstavec 1 = první", "Odstavec 2 = druhý", "Záhlaví 1 = záhlaví"), lines(blocks(".docx", docx)));
    }

    @Test
    void a_document_type_declaration_is_refused() throws IOException {
        byte[] bomb = new Docx().part("word/document.xml", "<?xml version=\"1.0\"?><!DOCTYPE w:document [<!ENTITY a \"Zakazka\">]>"
                + "<w:document " + W + "><w:body><w:p><w:r><w:t>&a;</w:t></w:r></w:p></w:body></w:document>").build();
        byte[] external = new Docx().part("word/document.xml", "<?xml version=\"1.0\"?><!DOCTYPE w:document [<!ENTITY a SYSTEM \"file:///etc/hosts\">]>"
                + "<w:document " + W + "><w:body><w:p><w:r><w:t>&a;</w:t></w:r></w:p></w:body></w:document>").build();

        assertEquals(0, blocks(".docx", bomb).size());
        assertEquals(0, blocks(".docx", external).size());
    }

    @Test
    void parts_are_decoded_by_their_mark_or_declaration_and_bad_bytes_do_not_stop_the_reading() throws IOException {
        String body = "<w:document " + W + "><w:body>" + Docx.paragraph("Řezáč") + "</w:body></w:document>";
        byte[] utf8Mark = concat(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, body.getBytes(StandardCharsets.UTF_8));
        byte[] utf16 = concat(new byte[] {(byte) 0xFF, (byte) 0xFE},
                ("<?xml version=\"1.0\" encoding=\"UTF-16\"?>" + body).getBytes(StandardCharsets.UTF_16LE));
        byte[] latin2 = ("<?xml version=\"1.0\" encoding=\"ISO-8859-2\"?>" + body).getBytes(Charset.forName("ISO-8859-2"));
        byte[] broken = concat(concat(("<w:document " + W + "><w:body>" + Docx.paragraph("před") + "<w:p><w:r><w:t>")
                .getBytes(StandardCharsets.UTF_8), new byte[] {'a', (byte) 0xC3, 'b'}),
                "</w:t></w:r></w:p></w:body></w:document>".getBytes(StandardCharsets.UTF_8));

        for (byte[] part : new byte[][] {utf8Mark, utf16, latin2}) {
            byte[] docx = new ZipWriter().add("word/document.xml", part).build();
            assertEquals(Arrays.asList("Odstavec 1 = Řezáč"), lines(blocks(".docx", docx)));
        }
        byte[] docx = new ZipWriter().add("word/document.xml", broken).build();
        assertEquals(Arrays.asList("Odstavec 1 = před", "Odstavec 2 = a\uFFFDb"), lines(blocks(".docx", docx)));
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] all = Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, all, first.length, second.length);
        return all;
    }

    @Test
    void a_file_that_is_no_package_is_damaged() {
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class,
                () -> blocks(".docx", "tohle není dokument".getBytes(StandardCharsets.UTF_8)));
        assertEquals("Dokument je poškozený nebo v neobvyklém formátu.", failure.getMessage());
    }

    @Test
    void a_document_locked_with_a_password_says_so() {
        byte[] encrypted = new CompoundFileWriter()
                .stream("EncryptionInfo", new byte[200])
                .stream("EncryptedPackage", new byte[5000])
                .build();
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class, () -> blocks(".xlsx", encrypted));
        assertEquals("Dokument je chráněný heslem.", failure.getMessage());
    }

    // ---------------------------------------------------------------- Excel

    @Test
    void a_workbook_gives_values_formulas_and_comments_in_order() throws IOException {
        Xlsx workbook = new Xlsx();
        int twoDecimals = workbook.style(2);
        workbook.sheet("Rozpočet")
                .text("C14", "Zákazka 4471 Řezáč")
                .formula("D14", "SUM(A1:A2)", "3")
                .inline("E14", "vložený text")
                .number("F14", "12480.5")
                .number("G14", "12480.5", 0)
                .number("H14", "3.14159", twoDecimals)
                .raw("<c r=\"I14\" t=\"b\"><v>1</v></c>")
                .raw("<c r=\"J14\" t=\"s\"><v>99</v></c>")
                .raw("<c r=\"K14\" t=\"str\"><f>\"a\"&amp;\"b\"</f><v>ab</v></c>")
                .raw("<c r=\"L14\"/>");
        workbook.sheet("Druhý").text("A1", "na druhém listu");
        workbook.comments("poznámka k buňce");

        assertEquals(Arrays.asList(
                "Rozpočet!C14 = Zákazka 4471 Řezáč",
                "Rozpočet!D14 = 3",
                "Rozpočet!D14 (vzorec) = =SUM(A1:A2)",
                "Rozpočet!E14 = vložený text",
                "Rozpočet!F14 = 12480.5",
                "Rozpočet!G14 = 12480.5",
                "Rozpočet!H14 = 3,14",
                "Rozpočet!I14 = 1",
                "Rozpočet!J14 = 99",
                "Rozpočet!K14 = ab",
                "Rozpočet!K14 (vzorec) = =\"a\"&\"b\"",
                "Druhý!A1 = na druhém listu",
                "Komentář = poznámka k buňce"), lines(blocks(".xlsx", workbook.build())));
    }

    @Test
    void sheet_parts_are_found_through_the_relationships() throws IOException {
        byte[] xlsx = new ZipWriter()
                .add("xl/workbook.xml", "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                        + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\"><sheets>"
                        + "<sheet name=\"Absolutní\" r:id=\"rA\"/><sheet name=\"Relativní\" r:id=\"rB\"/><sheet r:id=\"missing\"/></sheets></workbook>")
                .add("xl/_rels/workbook.xml.rels", "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                        + "<Relationship Id=\"rA\" Target=\"/xl/data/b.xml\"/><Relationship Id=\"rB\" Target=\"data/a.xml\"/></Relationships>")
                .add("xl/data/a.xml", sheet("A1", "z a"))
                .add("xl/data/b.xml", sheet("B2", "z b"))
                .add("xl/worksheets/sheet3.xml", sheet("C3", "třetí podle pořadí"))
                .build();

        assertEquals(Arrays.asList("Absolutní!B2 = z b", "Relativní!A1 = z a", "List3!C3 = třetí podle pořadí"),
                lines(blocks(".xlsx", xlsx)));
    }

    @Test
    void without_a_workbook_part_the_sheets_are_taken_by_their_number() throws IOException {
        byte[] xlsx = new ZipWriter()
                .add("xl/worksheets/sheet10.xml", sheet("A1", "desátý"))
                .add("xl/worksheets/sheet2.xml", sheet("A1", "druhý"))
                .build();
        assertEquals(Arrays.asList("sheet2!A1 = druhý", "sheet10!A1 = desátý"), lines(blocks(".xlsx", xlsx)));
    }

    private static String sheet(String reference, String text) {
        return "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData><row><c r=\""
                + reference + "\" t=\"inlineStr\"><is><t>" + text + "</t></is></c></row></sheetData></worksheet>";
    }

    @Test
    void a_workbook_counting_from_1904_shows_its_own_dates() throws IOException {
        Xlsx workbook = new Xlsx().date1904();
        int date = workbook.style(14);
        workbook.sheet("List1").number("A1", "0", date);
        assertEquals(Arrays.asList("List1!A1 = 01.01.1904"), lines(blocks(".xlsx", workbook.build())));
    }

    @Test
    void a_damaged_sheet_fails_as_a_damaged_document() {
        Xlsx workbook = new Xlsx();
        workbook.sheet("List1").text("A1", "x");
        workbook.part("xl/worksheets/sheet1.xml", "<worksheet><sheetData><row><c r=\"A1\"><v>1</v></c>");
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class, () -> blocks(".xlsx", workbook.build()));
        assertEquals("Dokument je poškozený nebo v neobvyklém formátu.", failure.getMessage());
    }

    @Test
    void a_damaged_styles_part_leaves_the_numbers_as_stored() throws IOException {
        Xlsx workbook = new Xlsx();
        workbook.sheet("List1").number("A1", "12480.5", 1);
        workbook.part("xl/styles.xml", "<styleSheet><cellXfs><xf numFmtId=\"0\"/><xf numFmtId=\"4\"/><broken");
        assertEquals(Arrays.asList("List1!A1 = 12\u00A0480,50"), lines(blocks(".xlsx", workbook.build())));
    }

    // ---------------------------------------------------------------- PowerPoint and OpenDocument

    @Test
    void slides_by_number_then_their_notes() throws IOException {
        Pptx pptx = new Pptx();
        for (int i = 1; i <= 10; i++) {
            pptx.slide("snímek " + i, "druhý odstavec " + i);
        }
        pptx.notes(2, "poznámka ke druhému");
        List<String> lines = lines(blocks(".pptx", pptx.build()));

        assertEquals("Snímek 1 = snímek 1", lines.get(0));
        assertEquals("Snímek 1 = druhý odstavec 1", lines.get(1));
        assertEquals("Snímek 2 = snímek 2", lines.get(2));
        assertEquals("Snímek 10 = snímek 10", lines.get(18));
        assertEquals("Poznámky ke snímku 2 = poznámka ke druhému", lines.get(20));
        assertEquals(21, lines.size());
    }

    @Test
    void open_document_reads_content_then_styles() throws IOException {
        byte[] odt = Odf.text().heading("Nadpis").paragraph("").paragraph("text").stylesParagraph("záhlaví").build();
        assertEquals(Arrays.asList("Odstavec 1 = Nadpis", "Odstavec 3 = text", "Odstavec 1 = záhlaví"), lines(blocks(".odt", odt)));

        byte[] ods = Odf.spreadsheet().contentXml("<table:table><table:table-row><table:table-cell><text:p>buňka</text:p>"
                + "<text:p>druhá<text:tab/>část<text:line-break/>konec</text:p></table:table-cell></table:table-row></table:table>").build();
        assertEquals(Arrays.asList("Odstavec 1 = buňka", "Odstavec 2 = druhá část konec"), lines(blocks(".ods", ods)));
    }

    @Test
    void a_locked_open_document_says_so() {
        ExtractionFailedException failure = assertThrows(ExtractionFailedException.class,
                () -> blocks(".odt", Odf.text().paragraph("tajné").encrypted().build()));
        assertEquals("Dokument je chráněný heslem.", failure.getMessage());
    }
}
