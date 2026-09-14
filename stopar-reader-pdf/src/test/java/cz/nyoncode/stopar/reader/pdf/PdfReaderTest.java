package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.extract.BlockSink;
import cz.nyoncode.stopar.core.extract.DocumentReader;
import cz.nyoncode.stopar.core.extract.ExtractionFailedException;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.ReadContext;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.core.util.CancelledException;
import cz.nyoncode.stopar.testkit.pdf.PdfEncryption;
import cz.nyoncode.stopar.testkit.pdf.PdfWriter;
import cz.nyoncode.stopar.testkit.pdf.TestPdf;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.ServiceLoader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PdfReaderTest {

    private static final String NEEDLE = "Zakazka 4471";

    private final PdfReader reader = new PdfReader();

    // ---------------------------------------------------------------- contract

    @Test
    void describes_itself() {
        assertEquals("pdf", reader.id());
        assertEquals(Collections.singleton(".pdf"), reader.extensions());
        assertFalse(reader.hasBinaryFallback(".pdf"));
    }

    @Test
    void is_registered_as_a_service() {
        boolean found = false;
        for (DocumentReader each : ServiceLoader.load(DocumentReader.class)) {
            found |= each instanceof PdfReader;
        }
        assertTrue(found);
    }

    @Test
    void a_pdf_says_which_page() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text(NEEDLE);

        List<TextBlock> blocks = read(pdf.build());

        assertEquals(1, blocks.size());
        assertEquals("Strana 1", blocks.get(0).location());
        assertTrue(blocks.get(0).text().contains(NEEDLE));
    }

    @Test
    void every_page_is_one_block_and_blank_pages_still_count() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Prvni strana").text("druhy radek");
        pdf.page();
        pdf.page().raw("BT /F1 12 Tf 72 700 Td (   ) Tj ET");
        pdf.page().text("Ctvrta strana");

        List<TextBlock> blocks = read(pdf.build());

        assertEquals(2, blocks.size());
        assertEquals(new TextBlock("Strana 1", "Prvni strana\ndruhy radek"), blocks.get(0));
        assertEquals(new TextBlock("Strana 4", "Ctvrta strana"), blocks.get(1));
    }

    @Test
    void czech_letters_through_differences_come_out_exactly() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().czech(TestPdf.CZECH_PANGRAM).czech("ŽLUŤOUČKÝ KŮŇ, Ďábel, ľadový vŕšok");

        List<TextBlock> blocks = read(pdf.build());

        assertEquals(TestPdf.CZECH_PANGRAM + "\nŽLUŤOUČKÝ KŮŇ, Ďábel, ľadový vŕšok", blocks.get(0).text());
    }

    @Test
    void winansi_text_keeps_its_accents() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Café – “quoted” 100 €");

        assertEquals("Café – “quoted” 100 €", read(pdf.build()).get(0).text());
    }

    @Test
    void a_cid_font_with_tounicode_gives_the_text() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().cid(TestPdf.CZECH_PANGRAM);

        assertEquals(TestPdf.CZECH_PANGRAM, read(pdf.build()).get(0).text());
    }

    @Test
    void a_cid_font_without_tounicode_is_read_through_the_embedded_cmap() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().cidWithoutToUnicode("Řízení 2026");

        assertEquals("Řízení 2026", read(pdf.build()).get(0).text());
    }

    @Test
    void uncompressed_content_reads_the_same() throws IOException {
        TestPdf pdf = new TestPdf().compress(false);
        pdf.page().czech(TestPdf.CZECH_PANGRAM);

        assertEquals(TestPdf.CZECH_PANGRAM, read(pdf.build()).get(0).text());
    }

    @Test
    void cross_reference_stream_with_object_streams() throws IOException {
        TestPdf pdf = new TestPdf().xref(PdfWriter.Xref.STREAM);
        pdf.page().text(NEEDLE);
        pdf.page().cid(TestPdf.CZECH_PANGRAM);

        List<TextBlock> blocks = read(pdf.build());

        assertEquals(Arrays.asList(new TextBlock("Strana 1", NEEDLE), new TextBlock("Strana 2", TestPdf.CZECH_PANGRAM)),
                blocks);
    }

    // ---------------------------------------------------------------- words and lines

    @Test
    void tj_kerning_joins_letters_and_a_large_adjustment_is_a_space() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().kerned("W", 80, "or", -30, "d", -350, "second", -180, "word");

        assertEquals("Word second word", read(pdf.build()).get(0).text());
    }

    @Test
    void a_gap_between_runs_is_a_space_and_touching_runs_are_one_word() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().twoRuns("Faktura", 4, "2026").twoRuns("Fak", 0, "tura").twoRuns("Pre", -0.5, "kryv");

        assertEquals("Faktura 2026\nFaktura\nPrekryv", read(pdf.build()).get(0).text());
    }

    @Test
    void separate_lines_are_separate_lines() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().raw("BT /F1 10 Tf 12 TL 72 700 Td (Jedna) Tj T* (Dva) ' 0 -12 TD (Tri) Tj ET");

        assertEquals("Jedna\nDva\nTri", read(pdf.build()).get(0).text());
    }

    @Test
    void text_in_a_form_xobject_is_read() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Nad formularem").form("Uvnitr formulare").text("Pod formularem");

        assertEquals("Nad formularem\nUvnitr formulare\nPod formularem", read(pdf.build()).get(0).text());
    }

    @Test
    void an_inline_image_is_skipped() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Pred obrazkem").inlineImage().text("Za obrazkem");

        assertEquals("Pred obrazkem\nZa obrazkem", read(pdf.build()).get(0).text());
    }

    @Test
    void text_drawn_twice_for_bold_is_kept_once() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().raw("BT /F1 12 Tf 72 700 Td (Tucne) Tj ET BT /F1 12 Tf 72.4 700 Td (Tucne) Tj ET");

        assertEquals("Tucne", read(pdf.build()).get(0).text());
    }

    @Test
    void scaled_and_rotated_text_still_reads() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().raw("q 0 1 -1 0 300 100 cm BT /F1 1 Tf 20 0 0 20 0 0 Tm (Otoceny) Tj ( text) Tj ET Q");

        assertEquals("Otoceny text", read(pdf.build()).get(0).text());
    }

    // ---------------------------------------------------------------- images

    @Test
    void a_document_of_images_only_is_reported_as_a_scan() {
        TestPdf pdf = new TestPdf();
        pdf.page().image();
        pdf.page().image();

        ExtractionFailedException e = assertThrows(ExtractionFailedException.class, () -> read(pdf.build()));
        assertEquals("PDF je jen obrázek (nejspíš sken), text v něm není.", e.getMessage());
    }

    @Test
    void an_image_page_next_to_text_pages_is_just_skipped() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().image();
        pdf.page().image().text(NEEDLE);

        assertEquals(Collections.singletonList(new TextBlock("Strana 2", NEEDLE)), read(pdf.build()));
    }

    // ---------------------------------------------------------------- encryption

    @Test
    void rc4_40_with_an_owner_password_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.rc4v40("", "vlastnik"), PdfWriter.Xref.TABLE);
    }

    @Test
    void rc4_128_with_an_owner_password_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.rc4v128("", "vlastnik"), PdfWriter.Xref.TABLE);
    }

    @Test
    void aes_128_with_an_owner_password_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.aes128("", "vlastnik"), PdfWriter.Xref.TABLE);
    }

    @Test
    void aes_128_with_object_streams_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.aes128("", "vlastnik"), PdfWriter.Xref.STREAM);
    }

    @Test
    void aes_256_with_an_owner_password_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.aes256("", "vlastnik"), PdfWriter.Xref.TABLE);
    }

    @Test
    void aes_256_with_object_streams_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.aes256("", "vlastnik"), PdfWriter.Xref.STREAM);
    }

    @Test
    void aes_128_with_unencrypted_metadata_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.aes128("", "vlastnik").withPlainMetadata(), PdfWriter.Xref.TABLE);
    }

    @Test
    void aes_256_with_unencrypted_metadata_opens() throws IOException {
        assertOpensEncrypted(PdfEncryption.aes256("", "vlastnik").withPlainMetadata(), PdfWriter.Xref.STREAM);
    }

    @Test
    void a_user_password_is_reported() {
        for (PdfEncryption encryption : Arrays.asList(PdfEncryption.rc4v40("tajne", "vlastnik"),
                PdfEncryption.rc4v128("tajne", "vlastnik"), PdfEncryption.aes128("tajne", "vlastnik"),
                PdfEncryption.aes256("tajne", "vlastnik"))) {
            TestPdf pdf = new TestPdf().encrypt(encryption);
            pdf.page().text(NEEDLE);

            ExtractionFailedException e = assertThrows(ExtractionFailedException.class, () -> read(pdf.build()));
            assertEquals("PDF je chráněné heslem.", e.getMessage());
        }
    }

    private void assertOpensEncrypted(PdfEncryption encryption, PdfWriter.Xref xref) throws IOException {
        TestPdf pdf = new TestPdf().encrypt(encryption).xref(xref).compress(false);
        pdf.page().czech(TestPdf.CZECH_PANGRAM);
        pdf.page().cid(NEEDLE).form("Formular");

        byte[] bytes = pdf.build();
        assertFalse(latin1(bytes).contains(" Tf "), "the content is encrypted");
        List<TextBlock> blocks = read(bytes);

        assertEquals(Arrays.asList(new TextBlock("Strana 1", TestPdf.CZECH_PANGRAM),
                new TextBlock("Strana 2", NEEDLE + "\nFormular")), blocks);
    }

    // ---------------------------------------------------------------- structure and damage

    @Test
    void an_incremental_update_replaces_the_page_content() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Puvodni text");
        pdf.page().text("Druha strana");
        byte[] original = pdf.build();

        byte[] updated = pdf.updatePageText(original, 0, "Opraveny text");

        assertEquals(Arrays.asList(new TextBlock("Strana 1", "Opraveny text"), new TextBlock("Strana 2", "Druha strana")),
                read(updated));
    }

    @Test
    void junk_before_the_header_is_tolerated() throws IOException {
        TestPdf pdf = new TestPdf().junkBeforeHeader("X-Mailer: garbage\r\n\r\n");
        pdf.page().text(NEEDLE);

        assertEquals(NEEDLE, read(pdf.build()).get(0).text());
    }

    @Test
    void a_broken_startxref_is_recovered_by_scanning() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().czech(TestPdf.CZECH_PANGRAM);
        String text = latin1(pdf.build());
        int at = text.lastIndexOf("startxref\n") + "startxref\n".length();
        String damaged = text.substring(0, at) + "999" + text.substring(at);

        assertEquals(TestPdf.CZECH_PANGRAM, read(damaged.getBytes(StandardCharsets.ISO_8859_1)).get(0).text());
    }

    @Test
    void wrong_offsets_in_the_table_are_recovered() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text(NEEDLE);
        String text = latin1(pdf.build());
        // shifting every object by some bytes invalidates each offset in the table
        String damaged = text.replace("%PDF-1.7\n", "%PDF-1.7\n%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%%\n");

        assertEquals(NEEDLE, read(damaged.getBytes(StandardCharsets.ISO_8859_1)).get(0).text());
    }

    @Test
    void a_missing_cross_reference_table_and_trailer_are_recovered() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Prvni");
        pdf.page().text("Druha");
        String text = latin1(pdf.build());
        String damaged = text.substring(0, text.lastIndexOf("xref"));

        assertEquals(Arrays.asList(new TextBlock("Strana 1", "Prvni"), new TextBlock("Strana 2", "Druha")),
                read(damaged.getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    void a_lost_cross_reference_stream_is_recovered_from_object_streams() throws IOException {
        TestPdf pdf = new TestPdf().xref(PdfWriter.Xref.STREAM);
        pdf.page().text(NEEDLE);
        byte[] bytes = pdf.build();
        String text = latin1(bytes);
        int at = text.lastIndexOf("startxref\n") + "startxref\n".length();
        String damaged = text.substring(0, at) + "1" + text.substring(at);

        assertEquals(NEEDLE, read(damaged.getBytes(StandardCharsets.ISO_8859_1)).get(0).text());
    }

    @Test
    void a_wrong_stream_length_is_corrected() throws IOException {
        TestPdf pdf = new TestPdf().compress(false);
        pdf.page().text(NEEDLE);
        String text = latin1(pdf.build());
        String damaged = text.replaceFirst("<</Length (\\d+)>>\nstream", "<</Length 3>>\nstream");

        assertEquals(NEEDLE, read(damaged.getBytes(StandardCharsets.ISO_8859_1)).get(0).text());
    }

    @Test
    void a_truncated_file_fails_as_unopenable_or_recovers() {
        TestPdf pdf = new TestPdf();
        pdf.page().text(NEEDLE);
        byte[] bytes = pdf.build();
        for (int length : new int[]{20, bytes.length / 3, bytes.length / 2, bytes.length - 40}) {
            byte[] truncated = Arrays.copyOf(bytes, length);
            try {
                List<TextBlock> blocks = read(truncated);
                for (TextBlock block : blocks) {
                    assertTrue(block.text().contains(NEEDLE), block.text());
                }
            } catch (ExtractionFailedException e) {
                assertTrue(e.getMessage().equals("PDF se nepodařilo otevřít.")
                        || e.getMessage().equals("PDF je jen obrázek (nejspíš sken), text v něm není."), e.getMessage());
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
    }

    @Test
    void something_that_is_not_a_pdf_cannot_be_opened() {
        ExtractionFailedException e = assertThrows(ExtractionFailedException.class,
                () -> read("Tohle neni PDF.".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("PDF se nepodařilo otevřít.", e.getMessage());

        ExtractionFailedException header = assertThrows(ExtractionFailedException.class,
                () -> read("%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.US_ASCII)));
        assertEquals("PDF se nepodařilo otevřít.", header.getMessage());
    }

    @Test
    void a_damaged_page_is_skipped_and_the_rest_is_read() throws IOException {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Prvni");
        pdf.page().text("Druha");
        pdf.page().text("Treti");
        String text = latin1(pdf.build());
        int second = pdf.contentObject(1);
        String damaged = text.replace("/Contents " + second + " 0 R", "/Contents 9999 0 R");

        assertEquals(Arrays.asList(new TextBlock("Strana 1", "Prvni"), new TextBlock("Strana 3", "Treti")),
                read(damaged.getBytes(StandardCharsets.ISO_8859_1)));
    }

    @Test
    void random_damage_never_escapes_as_anything_but_an_extraction_failure() {
        TestPdf pdf = new TestPdf().xref(PdfWriter.Xref.STREAM);
        pdf.page().czech(TestPdf.CZECH_PANGRAM).form("Formular").inlineImage();
        pdf.page().cid(NEEDLE).cidWithoutToUnicode("Bez mapy");
        byte[] bytes = pdf.build();
        java.util.Random random = new java.util.Random(7);
        for (int round = 0; round < 300; round++) {
            byte[] damaged = bytes.clone();
            for (int i = 0; i < 1 + round % 20; i++) {
                damaged[random.nextInt(damaged.length)] = (byte) random.nextInt(256);
            }
            try {
                read(damaged);
            } catch (ExtractionFailedException e) {
                // expected for some rounds
            } catch (IOException | RuntimeException e) {
                throw new AssertionError("round " + round, e);
            }
        }
    }

    // ---------------------------------------------------------------- cancellation and threads

    @Test
    void cancellation_passes_through() {
        TestPdf pdf = new TestPdf();
        pdf.page().text(NEEDLE);
        byte[] bytes = pdf.build();
        CancellationToken token = new CancellationToken();
        token.cancel();

        assertThrows(CancelledException.class, () -> reader.read(".pdf", new BytesInput(bytes),
                context().withToken(token), (location, text) -> {
                }));
    }

    @Test
    void pages_are_handed_over_one_by_one() {
        TestPdf pdf = new TestPdf();
        pdf.page().text("Prvni");
        pdf.page().text("Druha");
        byte[] bytes = pdf.build();
        CancellationToken token = new CancellationToken();
        List<String> seen = new ArrayList<>();
        BlockSink sink = (location, text) -> {
            seen.add(location);
            token.cancel();
        };

        assertThrows(CancelledException.class,
                () -> reader.read(".pdf", new BytesInput(bytes), context().withToken(token), sink));
        assertEquals(Collections.singletonList("Strana 1"), seen);
    }

    @Test
    void a_cancelling_sink_is_not_turned_into_a_failure() {
        TestPdf pdf = new TestPdf();
        pdf.page().text(NEEDLE);
        byte[] bytes = pdf.build();

        assertThrows(CancelledException.class, () -> reader.read(".pdf", new BytesInput(bytes), context(),
                (location, text) -> {
                    throw new CancelledException();
                }));
    }

    @Test
    void one_reader_serves_several_threads() throws Exception {
        TestPdf pdf = new TestPdf().xref(PdfWriter.Xref.STREAM).encrypt(PdfEncryption.aes128("", "x"));
        for (int i = 0; i < 20; i++) {
            pdf.page().czech(TestPdf.CZECH_PANGRAM + " " + i);
        }
        byte[] bytes = pdf.build();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<List<TextBlock>>> results = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                results.add(pool.submit(() -> read(bytes)));
            }
            for (Future<List<TextBlock>> result : results) {
                List<TextBlock> blocks = result.get();
                assertEquals(20, blocks.size());
                assertEquals(TestPdf.CZECH_PANGRAM + " 19", blocks.get(19).text());
            }
        } finally {
            pool.shutdown();
        }
    }

    // ---------------------------------------------------------------- helpers

    private List<TextBlock> read(byte[] bytes) throws IOException {
        List<TextBlock> blocks = new ArrayList<>();
        reader.read(".pdf", new BytesInput(bytes), context(), BlockSink.into(blocks));
        return blocks;
    }

    private static ReadContext context() {
        return ReadContext.of(new SearchOptions(), new Extractors(Collections.<DocumentReader>emptyList()));
    }

    private static String latin1(byte[] bytes) {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }
}
