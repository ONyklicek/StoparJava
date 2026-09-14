package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.testkit.pdf.PdfWriter;
import cz.nyoncode.stopar.testkit.pdf.TestPdf;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** File structures and fonts that the high-level test document does not produce. */
class PdfStructureTest {

    // ---------------------------------------------------------------- cross-reference data

    @Test
    void a_healthy_file_is_not_recovered_and_a_damaged_one_is() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Text");
        String text = latin1(pdf.build());
        assertFalse(PdfFile.open(new BytesInput(bytes(text))).isRecovered());

        int at = text.lastIndexOf("startxref\n") + "startxref\n".length();
        String damaged = text.substring(0, at) + "7" + text.substring(at);
        assertTrue(PdfFile.open(new BytesInput(bytes(damaged))).isRecovered());
        assertEquals("Text", only(bytes(damaged)));
    }

    @Test
    void offsets_counted_from_the_header_after_junk_are_shifted() throws IOException {
        for (PdfWriter.Xref xref : PdfWriter.Xref.values()) {
            TestPdf pdf = new TestPdf().xref(xref);
            pdf.page().czech(TestPdf.CZECH_PANGRAM);
            String shifted = "Content-Type: application/pdf\r\n\r\n" + latin1(pdf.build());

            assertFalse(PdfFile.open(new BytesInput(bytes(shifted))).isRecovered());
            assertEquals(TestPdf.CZECH_PANGRAM, only(bytes(shifted)));
        }
    }

    @Test
    void a_table_numbered_from_one_is_read_as_starting_at_zero() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Posunuta tabulka");
        String text = latin1(pdf.build());
        String shifted = text.replace("xref\n0 ", "xref\n1 ");

        assertFalse(PdfFile.open(new BytesInput(bytes(shifted))).isRecovered());
        assertEquals("Posunuta tabulka", only(bytes(shifted)));
    }

    @Test
    void a_hybrid_file_finds_compressed_objects_through_xrefstm() throws IOException {
        TestPdf pdf = new TestPdf().xref(PdfWriter.Xref.STREAM);
        pdf.page().czech(TestPdf.CZECH_PANGRAM);
        String text = latin1(pdf.build());

        int xrefStreamStart = text.lastIndexOf("\n", text.lastIndexOf(" 0 obj\n<</Type/XRef")) + 1;
        String body = text.substring(0, text.lastIndexOf("startxref"));
        StringBuilder table = new StringBuilder("xref\n0 1\n0000000000 65535 f\r\n");
        Matcher objects = Pattern.compile("(?m)^(\\d+) 0 obj").matcher(body);
        while (objects.find()) {
            // every object in its own subsection
            table.append(objects.group(1)).append(" 1\n").append(String.format("%010d 00000 n\r\n", objects.start()));
        }
        Matcher root = Pattern.compile("/Root (\\d+) 0 R").matcher(text);
        Matcher size = Pattern.compile("/Size (\\d+)").matcher(text);
        assertTrue(root.find() && size.find());
        String hybrid = body + table + "trailer\n<</Size " + size.group(1) + "/Root " + root.group(1) + " 0 R/XRefStm "
                + xrefStreamStart + ">>\nstartxref\n" + body.length() + "\n%%EOF\n";

        assertFalse(PdfFile.open(new BytesInput(bytes(hybrid))).isRecovered());
        assertEquals(TestPdf.CZECH_PANGRAM, only(bytes(hybrid)));
    }

    @Test
    void an_indirect_length_that_points_nowhere_is_scanned() throws IOException {
        TestPdf pdf = new TestPdf().compress(false);
        pdf.page().text("Delka odkazem");
        String damaged = latin1(pdf.build()).replaceAll("<</Length \\d+>>\nstream", "<</Length 9999 0 R>>\nstream");

        assertEquals("Delka odkazem", only(bytes(damaged)));
    }

    @Test
    void a_page_tree_with_a_cycle_and_inherited_resources() throws IOException {
        PdfWriter w = new PdfWriter();
        int catalog = w.reserve();
        int root = w.reserve();
        int middle = w.reserve();
        int font = w.add("<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>");
        int c1 = w.addStream("", bytes("BT /F 12 Tf 10 10 Td (Jedna) Tj ET"), true);
        int c2 = w.addStream("", bytes("BT /F 12 Tf 10 10 Td (Dva) Tj ET"), false);
        int p1 = w.add("<</Type/Page/Parent " + middle + " 0 R/Contents " + c1 + " 0 R>>");
        int p2 = w.add("<</Type/Page/Parent " + root + " 0 R/Contents[" + c2 + " 0 R]>>");
        w.set(middle, "<</Type/Pages/Parent " + root + " 0 R/Kids[" + p1 + " 0 R " + root + " 0 R]/Count 1"
                + "/Resources<</Font<</F " + font + " 0 R>>>>>>");
        w.set(root, "<</Type/Pages/Kids[" + middle + " 0 R " + p2 + " 0 R " + p1 + " 0 R]/Count 2"
                + "/Resources<</Font<</F " + font + " 0 R>>>>>>");
        w.set(catalog, "<</Type/Catalog/Pages " + root + " 0 R>>");

        List<TextBlock> blocks = read(w.build(catalog));

        assertEquals(2, blocks.size());
        assertEquals(new TextBlock("Strana 1", "Jedna"), blocks.get(0));
        assertEquals(new TextBlock("Strana 2", "Dva"), blocks.get(1));
    }

    // ---------------------------------------------------------------- filters in documents

    @Test
    void lzw_and_ascii85_content() throws IOException {
        // "BT /F 12 Tf (LZW) Tj ET" is short enough to encode as literal 9-bit codes without a table
        byte[] plain = bytes("BT /F 12 Tf 10 10 Td (Obsah LZW) Tj ET");
        byte[] lzw = literalLzw(plain);
        String a85 = ascii85(plain);
        String two = onePage("<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>",
                "/Filter/LZWDecode", lzw);
        assertEquals("Obsah LZW", only(bytes(two)));
        String three = onePage("<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>",
                "/Filter/ASCII85Decode", bytes(a85));
        assertEquals("Obsah LZW", only(bytes(three)));
    }

    // ---------------------------------------------------------------- fonts

    @Test
    void a_simple_font_with_tounicode_wins_over_its_encoding() throws IOException {
        PdfWriter w = new PdfWriter();
        int cmap = w.addStream("", bytes("begincmap 1 begincodespacerange <00> <FF> endcodespacerange\n"
                + "2 beginbfchar <41> <0158> <42> <D835DC00> endbfchar\n"
                + "1 beginbfrange <61> <63> [<0161> <00660069> <010D>] endbfrange endcmap"), true);
        String pdf = latin1(page(w, "<</Type/Font/Subtype/TrueType/BaseFont/Arial/Encoding/WinAnsiEncoding"
                + "/FirstChar 65/LastChar 66/Widths[600 600]/ToUnicode " + cmap + " 0 R>>", "(ABabcZ) Tj"));

        assertEquals("Ř" + new String(Character.toChars(0x1D400)) + "šfičZ", only(bytes(pdf)));
    }

    @Test
    void a_type1_font_with_a_builtin_encoding_in_its_program() throws IOException {
        PdfWriter w = new PdfWriter();
        byte[] program = bytes("%!PS-AdobeFont-1.0: Test\n/Encoding 256 array\n0 1 255 {1 index exch /.notdef put} for\n"
                + "dup 65 /Scaron put\ndup 66 /uni0165 put\nreadonly def\ncurrentfile eexec\n");
        int file = w.addStream("/Length1 " + program.length + "/Length2 0/Length3 0", program, true);
        int descriptor = w.add("<</Type/FontDescriptor/FontName/Test/Flags 4/FontFile " + file + " 0 R>>");
        String pdf = latin1(page(w, "<</Type/Font/Subtype/Type1/BaseFont/ABCDEF+Test/FontDescriptor " + descriptor
                + " 0 R/Encoding<</Differences[67/f_f_i]>>>>", "(ABCa) Tj"));

        assertEquals("Šťffia", only(bytes(pdf)));
    }

    @Test
    void a_type3_font_with_its_font_matrix() throws IOException {
        PdfWriter w = new PdfWriter();
        String font = "<</Type/Font/Subtype/Type3/FontBBox[0 0 10 10]/FontMatrix[0.01 0 0 0.01 0 0]"
                + "/CharProcs<<>>/Encoding<</Differences[1/K/uring/n/g7]>>/FirstChar 1/LastChar 4"
                + "/Widths[60 55 55 50]/Resources<<>>>>";
        String pdf = latin1(page(w, font, "<01020304> Tj ( ) Tj <0102> Tj"));

        assertEquals("Kůn Ků", only(bytes(pdf)));
    }

    @Test
    void a_vertical_cid_font_reads_top_down() throws IOException {
        PdfWriter w = new PdfWriter();
        int cmap = w.addStream("", bytes("begincodespacerange <0000> <FFFF> endcodespacerange\n"
                + "1 beginbfrange <0001> <0003> <0041> endbfrange"), false);
        int descendant = w.add("<</Type/Font/Subtype/CIDFontType0/BaseFont/Test/CIDSystemInfo<</Registry(Adobe)"
                + "/Ordering(Identity)/Supplement 0>>/DW 1000>>");
        String pdf = latin1(page(w, "<</Type/Font/Subtype/Type0/BaseFont/Test/Encoding/Identity-V/DescendantFonts["
                + descendant + " 0 R]/ToUnicode " + cmap + " 0 R>>", "<000100020003> Tj"));

        assertEquals("ABC", only(bytes(pdf)));
    }

    @Test
    void an_embedded_cmap_with_one_and_two_byte_codes() throws IOException {
        PdfWriter w = new PdfWriter();
        int encoding = w.addStream("/Type/CMap/CMapName/Test", bytes("begincmap\n"
                + "2 begincodespacerange <00> <7F> <8000> <FFFF> endcodespacerange\n"
                + "1 begincidrange <20> <7F> 32 endcidrange\n1 begincidchar <8140> 500 endcidchar endcmap"), false);
        int toUnicode = w.addStream("", bytes("2 begincodespacerange <00> <7F> <8000> <FFFF> endcodespacerange\n"
                + "1 beginbfrange <41> <5A> <0041> endbfrange\n1 beginbfchar <8140> <3042> endbfchar"), false);
        int descendant = w.add("<</Type/Font/Subtype/CIDFontType0/BaseFont/Test/CIDSystemInfo<</Registry(Adobe)"
                + "/Ordering(Japan1)/Supplement 0>>/DW 1000/W[500[1000]]>>");
        String pdf = latin1(page(w, "<</Type/Font/Subtype/Type0/BaseFont/Test/Encoding " + encoding
                + " 0 R/DescendantFonts[" + descendant + " 0 R]/ToUnicode " + toUnicode + " 0 R>>",
                "<41814042> Tj"));

        assertEquals("A" + (char) 0x3042 + "B", only(bytes(pdf)));
    }

    @Test
    void a_cid_font_without_any_mapping_drops_its_glyphs_instead_of_emitting_garbage() {
        PdfWriter w = new PdfWriter();
        int descendant = w.add("<</Type/Font/Subtype/CIDFontType2/BaseFont/Test/CIDSystemInfo<</Registry(Adobe)"
                + "/Ordering(Identity)/Supplement 0>>>>");
        byte[] pdf = page(w, "<</Type/Font/Subtype/Type0/BaseFont/Test/Encoding/Identity-H/DescendantFonts["
                + descendant + " 0 R]>>", "<00410042> Tj");

        ExtractionFailedException e = assertThrows(ExtractionFailedException.class, () -> read(pdf));
        assertEquals(PdfReader.ONLY_IMAGES, e.getMessage());
    }

    // ---------------------------------------------------------------- hostile content

    @Test
    void hostile_content_stays_an_extraction_failure_or_is_read() throws IOException {
        StringBuilder deep = new StringBuilder("BT /F 12 Tf 10 10 Td (Pred) Tj ET ");
        for (int i = 0; i < 5000; i++) {
            deep.append('[');
        }
        String font = "<</Type/Font/Subtype/Type1/BaseFont/Helvetica>>";
        assertEquals("Pred", only(page(new PdfWriter(), font, deep.toString().replace("BT /F 12 Tf 10 10 Td ", ""))));

        // a form that draws itself
        PdfWriter w = new PdfWriter();
        int catalog = w.reserve();
        int pages = w.reserve();
        int form = w.reserve();
        int fontObject = w.add(font);
        w.setStream(form, "/Type/XObject/Subtype/Form/BBox[0 0 10 10]/Resources<</XObject<</X " + form
                + " 0 R>>/Font<</F " + fontObject + " 0 R>>>>", bytes("BT /F 12 Tf (Znovu) Tj ET /X Do"), false);
        int content = w.addStream("", bytes("/X Do"), false);
        int page = w.add("<</Type/Page/Parent " + pages + " 0 R/Resources<</XObject<</X " + form + " 0 R>>>>/Contents "
                + content + " 0 R>>");
        w.set(pages, "<</Type/Pages/Kids[" + page + " 0 R]/Count 1>>");
        w.set(catalog, "<</Type/Catalog/Pages " + pages + " 0 R>>");
        assertEquals("Znovu", only(w.build(catalog)));
    }

    @Test
    void a_zip_bomb_is_cut_off() {
        byte[] zeros = new byte[64 * 1024 * 1024];
        byte[] compressed = PdfWriter.deflate(zeros);
        byte[] out = Filters.flate(compressed);
        assertEquals(zeros.length, out.length);
        assertTrue(compressed.length < 200_000);
    }

    // ---------------------------------------------------------------- lexer, CMap, glyph names, text

    @Test
    void literal_strings_names_and_numbers() {
        Lexer lexer = new Lexer(new Source(bytes("(a(b)c\\n\\101\\\r\nd\\q) /A#20B#2 --5 4. .5 -.25 <4 1 6> <<>> 12abc")));
        assertEquals("a(b)c\nAdq", ((PdfString) lexer.next()).latin1());
        assertEquals("A B#2", ((PdfName) lexer.next()).value);
        assertEquals(-5L, lexer.next());
        assertEquals(4.0, lexer.next());
        assertEquals(0.5, lexer.next());
        assertEquals(-0.25, lexer.next());
        assertEquals("A`", ((PdfString) lexer.next()).latin1());
        assertEquals(Keyword.DICT_START, lexer.next());
        assertEquals(Keyword.DICT_END, lexer.next());
        assertEquals("12abc", ((Keyword) lexer.next()).text);
        assertEquals(Keyword.EOF, lexer.next());
    }

    @Test
    void references_arrays_and_dictionaries() {
        ObjectParser parser = new ObjectParser(new Source(bytes("<</A 1 0 R/B[1 2 R 3]/C null/D true>> endobj")), true);
        PdfDict dict = (PdfDict) parser.next();
        assertEquals(new PdfRef(1, 0), dict.get("A"));
        assertEquals("[1 2 R, 3]", String.valueOf(dict.get("B")));
        assertFalse(dict.has("C"));
        assertEquals(Boolean.TRUE, dict.get("D"));
        assertTrue(((Keyword) parser.next()).is("endobj"));
    }

    @Test
    void cmap_ranges_with_carry_and_surrogates() {
        CMap map = CMap.parse(bytes("1 begincodespacerange <0000> <FFFF> endcodespacerange\n"
                + "2 beginbfrange <0010> <0012> <D83DDE00> <00FE> <0101> <00FE> endbfrange /WMode 1 def"));
        assertEquals(new String(Character.toChars(0x1F601)), map.unicode(2, 0x11));
        assertEquals(String.valueOf((char) 0x100), map.unicode(2, 0x100));
        assertEquals(2, map.codeLength(new byte[]{1, 2}, 0, 1));
        assertTrue(map.isVertical());
        assertEquals(null, map.unicode(1, 0x11));
    }

    @Test
    void glyph_names() {
        assertEquals("č", GlyphList.unicode("ccaron"));
        assertEquals("ů", GlyphList.unicode("uring"));
        assertEquals("Ж", GlyphList.unicode("afii10024"));
        assertEquals("λ", GlyphList.unicode("lambda"));
        assertEquals("ť", GlyphList.unicode("uni0165"));
        assertEquals("ťŘ", GlyphList.unicode("uni01650158"));
        assertEquals(new String(Character.toChars(0x1F600)), GlyphList.unicode("u1F600"));
        assertEquals("a", GlyphList.unicode("a.sc"));
        assertEquals("ffi", GlyphList.unicode("f_f_i"));
        assertEquals("ﬁ", GlyphList.unicode("fi"));
        assertEquals(null, GlyphList.unicode(".notdef"));
        assertEquals(null, GlyphList.unicode("g123"));
    }

    @Test
    void the_collector_expands_ligatures_and_drops_control_characters() {
        TextCollector collector = new TextCollector();
        collector.glyph("ﬁ", 0, 0, 5, 0, 1, 0, 10);
        collector.glyph("x" + (char) 1 + (char) 0xE001 + "y", 5, 0, 5, 0, 1, 0, 10);
        collector.glyph("z", 30, 0, 5, 0, 1, 0, 10);
        collector.glyph("w", 0, -20, 5, 0, 1, 0, 10);
        assertEquals("fixy z\nw", collector.text());
    }

    @Test
    void rc4_known_vector() {
        byte[] out = StandardSecurity.rc4(bytes("Key"), bytes("Plaintext"));
        StringBuilder hex = new StringBuilder();
        for (byte b : out) {
            hex.append(String.format("%02X", b & 0xFF));
        }
        assertEquals("BBF316E8D940AF0AD3", hex.toString());
    }

    // ---------------------------------------------------------------- helpers

    private static byte[] page(PdfWriter w, String font, String showOperators) {
        int catalog = w.reserve();
        int pages = w.reserve();
        int fontObject = w.add(font);
        int content = w.addStream("", bytes("BT /F 12 Tf 72 700 Td " + showOperators + " ET"), true);
        int page = w.add("<</Type/Page/Parent " + pages + " 0 R/Resources<</Font<</F " + fontObject
                + " 0 R>>>>/Contents " + content + " 0 R>>");
        w.set(pages, "<</Type/Pages/Kids[" + page + " 0 R]/Count 1>>");
        w.set(catalog, "<</Type/Catalog/Pages " + pages + " 0 R>>");
        return w.build(catalog);
    }

    private static String onePage(String font, String filter, byte[] encodedContent) {
        PdfWriter w = new PdfWriter();
        int catalog = w.reserve();
        int pages = w.reserve();
        int fontObject = w.add(font);
        int content = w.addStream(filter, encodedContent, false);
        int page = w.add("<</Type/Page/Parent " + pages + " 0 R/Resources<</Font<</F " + fontObject
                + " 0 R>>>>/Contents " + content + " 0 R>>");
        w.set(pages, "<</Type/Pages/Kids[" + page + " 0 R]/Count 1>>");
        w.set(catalog, "<</Type/Catalog/Pages " + pages + " 0 R>>");
        return latin1(w.build(catalog));
    }

    /** LZW with only literal codes and a clear code every 200 bytes, so no table is ever needed. */
    private static byte[] literalLzw(byte[] data) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        long buffer = 0;
        int count = 0;
        List<Integer> codes = new ArrayList<>();
        codes.add(256);
        for (byte b : data) {
            codes.add(b & 0xFF);
        }
        codes.add(257);
        int width = 9;
        int next = 258;
        boolean first = true;
        for (int code : codes) {
            buffer = buffer << width | code;
            count += width;
            while (count >= 8) {
                out.write((int) (buffer >>> (count - 8)));
                count -= 8;
            }
            if (code < 256) {
                if (!first && next < 4096) {
                    next++;
                    if (next + 1 >= (1 << width) && width < 12) {
                        width++;
                    }
                }
                first = false;
            }
        }
        if (count > 0) {
            out.write((int) (buffer << (8 - count)));
        }
        return out.toByteArray();
    }

    private static String ascii85(byte[] data) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < data.length; i += 4) {
            int n = Math.min(4, data.length - i);
            long value = 0;
            for (int k = 0; k < 4; k++) {
                value = value << 8 | (k < n ? data[i + k] & 0xFF : 0);
            }
            char[] group = new char[5];
            for (int k = 4; k >= 0; k--) {
                group[k] = (char) ('!' + value % 85);
                value /= 85;
            }
            sb.append(group, 0, n + 1);
            if (i % 40 == 0) {
                sb.append('\n');
            }
        }
        return sb.append("~>").toString();
    }

    private static String only(byte[] pdf) throws IOException {
        List<TextBlock> blocks = read(pdf);
        assertEquals(1, blocks.size(), blocks.toString());
        return blocks.get(0).text();
    }

    private static List<TextBlock> read(byte[] pdf) throws IOException {
        List<TextBlock> blocks = new ArrayList<>();
        new PdfReader().read(".pdf", new BytesInput(pdf),
                ReadContext.of(new SearchOptions(), new Extractors(Collections.<DocumentReader>emptyList())),
                BlockSink.into(blocks));
        return blocks;
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static String latin1(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }
}
