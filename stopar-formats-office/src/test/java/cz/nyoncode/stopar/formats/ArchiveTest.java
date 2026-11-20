package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SkipReason;
import cz.nyoncode.stopar.core.model.TextBlock;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.testkit.office.Docx;
import cz.nyoncode.stopar.testkit.office.ZipWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static cz.nyoncode.stopar.formats.Documents.blocks;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an archive leaves unread, and whether it says so. Ported from the original ArchiveTests. */
class ArchiveTest {

    private static byte[] locked() {
        return new ZipWriter()
                .encrypted("tajne.txt", "faktura 2026 Nemocnice".getBytes(StandardCharsets.UTF_8))
                .add("verejne.txt", "faktura 2026")
                .build();
    }

    @Test
    void a_file_locked_with_a_password_is_reported_and_not_read() throws IOException {
        List<Documents.Notice> notices = new ArrayList<>();
        List<TextBlock> blocks = blocks(".zip", locked(), Documents.options(), notices);

        assertTrue(notices.stream().anyMatch(n -> n.reason.contains("tajne.txt") && n.reason.contains("heslem")
                && n.kind == SkipReason.UNREADABLE), notices.toString());
        assertEquals("Soubor „tajne.txt“ v archivu je chráněný heslem, přečíst ho nejde.", notices.get(0).reason);
        // Only its name, which is readable without the password; nothing from inside.
        assertFalse(blocks.stream().anyMatch(b -> b.location().contains("tajne.txt")
                && !b.location().equals("[zip] tajne.txt → Název souboru")));
        assertTrue(blocks.stream().anyMatch(b -> b.location().equals("[zip] tajne.txt → Název souboru")));
        // the archive stays half readable
        assertTrue(blocks.stream().anyMatch(b -> b.location().equals("[zip] verejne.txt → Řádek 1")));
    }

    @Test
    void an_archive_inside_an_archive_is_reported() throws IOException {
        byte[] inner = new ZipWriter().add("uvnitr.txt", "faktura 2026").build();
        byte[] outer = new ZipWriter().add("slozka/vnitrni.zip", inner).add("popis.txt", "faktura 2026").build();

        List<Documents.Notice> notices = new ArrayList<>();
        List<TextBlock> blocks = blocks(".zip", outer, Documents.options(), notices);

        assertEquals(1, notices.size());
        assertEquals("Archiv „slozka/vnitrni.zip“ je uvnitř jiného archivu; hlouběji se nehledá.", notices.get(0).reason);
        assertEquals(SkipReason.UNREADABLE, notices.get(0).kind);
        assertTrue(blocks.stream().anyMatch(b -> b.location().contains("popis.txt") && b.text().contains("faktura")));
    }

    @Test
    void a_file_over_the_size_limit_inside_an_archive_is_reported() throws IOException {
        char[] filler = new char[1_500_000];
        Arrays.fill(filler, 'x');
        byte[] archive = new ZipWriter().add("velky.txt", new String(filler) + " faktura").build();

        SearchOptions options = Documents.options();
        options.setMaxFileSizeMb(1);
        List<Documents.Notice> notices = new ArrayList<>();
        blocks(".zip", archive, options, notices);

        assertEquals(1, notices.size());
        assertEquals("Soubor „velky.txt“ v archivu je větší než 1 MB, dovnitř se nedívalo.", notices.get(0).reason);
        assertEquals(SkipReason.TOO_BIG, notices.get(0).kind);
    }

    @Test
    void what_an_archive_leaves_unread_reaches_the_unread_pane(@TempDir Path root) throws IOException {
        Files.write(root.resolve("zamceny.zip"), locked());

        Documents.Outcome outcome = Documents.search(root, "faktura", SearchMode.CONTENT, true);

        assertTrue(outcome.errors.stream().anyMatch(e -> e.path().endsWith("zamceny.zip") && e.reason().contains("heslem")),
                outcome.errors.toString());
        assertTrue(outcome.summary.errors() > 0);
    }

    @Test
    void an_ordinary_archive_reports_nothing() throws IOException {
        List<Documents.Notice> notices = new ArrayList<>();
        List<TextBlock> blocks = blocks(".zip", new ZipWriter().add("uvnitr.txt", "faktura 2026").build(),
                Documents.options(), notices);

        assertTrue(notices.isEmpty());
        assertTrue(Documents.anyText(blocks, "faktura"));
    }

    @Test
    void an_export_inside_an_archive_is_read_as_the_export_it_is() throws IOException {
        byte[] archive = new ZipWriter().add("faktury.xml",
                "<?xml version=\"1.0\"?><faktury><faktura cislo=\"Zakazka 4471\" stav=\"uhrazeno\"/></faktury>").build();
        List<Documents.Notice> notices = new ArrayList<>();
        List<TextBlock> blocks = blocks(".zip", archive, Documents.options(), notices);

        assertTrue(notices.isEmpty());
        assertTrue(blocks.stream().anyMatch(b -> b.location().contains("faktury.xml") && b.text().contains("Zakazka 4471")));
    }

    @Test
    void the_name_of_an_entry_counts_as_a_name_unless_only_the_content_is_searched() throws IOException {
        byte[] archive = new ZipWriter().folder("vykresy").add("vykresy/zakazka-2026.dwg", new byte[] {1, 2, 3, 4}).build();

        SearchOptions both = Documents.options();
        both.setMode(SearchMode.BOTH);
        List<TextBlock> named = blocks(".zip", archive, both, new ArrayList<>());
        assertEquals(1, named.size());
        // The path inside the archive, so two files of one name in two of its folders tell apart.
        assertEquals("[zip] vykresy/zakazka-2026.dwg → Název souboru", named.get(0).location());
        assertEquals("zakazka-2026.dwg", named.get(0).text());

        SearchOptions content = Documents.options();
        content.setMode(SearchMode.CONTENT);
        assertTrue(blocks(".zip", archive, content, new ArrayList<>()).isEmpty());
    }

    @Test
    void an_office_document_inside_an_archive_is_prefixed() throws IOException {
        byte[] archive = new ZipWriter().add("vnitrni.docx", new Docx().document("Skrytá zákazka v archivu").build()).build();
        SearchOptions content = Documents.options();
        content.setMode(SearchMode.CONTENT);
        List<TextBlock> blocks = blocks(".zip", archive, content, new ArrayList<>());

        assertEquals(1, blocks.size());
        assertEquals("[zip] vnitrni.docx → Odstavec 1", blocks.get(0).location());
    }

    @Test
    void a_damaged_entry_is_skipped_and_the_rest_is_read() throws IOException {
        byte[] archive = new ZipWriter()
                .add("rozbity.docx", new byte[] {1, 2, 3, 4, 5, 6, 7, 8})
                .add("stary.xls", new byte[] {9, 9, 9})
                .add("popis.txt", "faktura 2026")
                .build();
        SearchOptions content = Documents.options();
        content.setMode(SearchMode.CONTENT);
        List<TextBlock> blocks = blocks(".zip", archive, content, new ArrayList<>());

        assertEquals(1, blocks.size());
        assertEquals("[zip] popis.txt → Řádek 1", blocks.get(0).location());
    }

    @Test
    void something_that_is_not_an_archive_gives_nothing() throws IOException {
        assertTrue(blocks(".zip", "tohle neni zip".getBytes(StandardCharsets.UTF_8)).isEmpty());
        // an empty but valid archive
        assertTrue(blocks(".zip", new byte[] {0x50, 0x4B, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0}).isEmpty());
    }
}
