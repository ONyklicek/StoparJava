package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.core.export.ExportTable;
import cz.nyoncode.stopar.core.export.ResultArchive;
import cz.nyoncode.stopar.core.export.ResultWriter;
import cz.nyoncode.stopar.core.export.ResultWriters;
import cz.nyoncode.stopar.core.extract.Extractors;
import cz.nyoncode.stopar.core.extract.TextReaders;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.model.ScanError;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.model.SearchSummary;
import cz.nyoncode.stopar.core.preview.Context;
import cz.nyoncode.stopar.core.preview.SheetSlice;
import cz.nyoncode.stopar.core.preview.Sheets;
import cz.nyoncode.stopar.core.preview.Surroundings;
import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchListener;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.util.CancellationToken;
import cz.nyoncode.stopar.testkit.office.Docx;
import cz.nyoncode.stopar.testkit.office.Odf;
import cz.nyoncode.stopar.testkit.office.Pptx;
import cz.nyoncode.stopar.testkit.office.Xls;
import cz.nyoncode.stopar.testkit.office.Xlsx;
import cz.nyoncode.stopar.testkit.office.ZipWriter;
import cz.nyoncode.stopar.testkit.pdf.TestPdf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Everything together, as the application runs it: every reader registered through the class path, a
 * folder of real documents of every kind, the search, the preview read-back and the exports.
 */
class EndToEndTest {

    @TempDir
    static Path root;

    @BeforeAll
    static void sampleTree() throws IOException {
        Path orders = Files.createDirectories(root.resolve("Zakazky"));
        Path archive = Files.createDirectories(root.resolve("Archiv"));

        Files.write(orders.resolve("smlouva.docx"),
                new Docx().document("Smlouva o dílo", "Zákazka 4471 pro firmu Řezáč.").build());

        Xlsx workbook = new Xlsx();
        Xlsx.Sheet sheet = workbook.sheet("List1");
        sheet.text("A1", "Položka").text("B1", "Popis").text("C1", "Cena");
        for (int row = 2; row <= 30; row++) {
            sheet.text("A" + row, "P" + row).text("B" + row, row == 14 ? "Zákazka 4471" : "Řádek " + row).number("C" + row, String.valueOf(row * 100));
        }
        Files.write(orders.resolve("rozpocet.xlsx"), workbook.build());

        Xls old = new Xls();
        old.sheet("List1").label(0, 0, "Položka").label(0, 1, "Popis").label(6, 0, "P7").label(6, 1, "Zákazka 4471 loni");
        Files.write(archive.resolve("stary.xls"), old.build());

        Files.write(orders.resolve("prezentace.pptx"), new Pptx().slide("Úvod").slide("Zákazka 4471 v kostce").build());
        Files.write(orders.resolve("zapis.odt"), Odf.text().paragraph("Program").paragraph("Projednána zákazka 4471.").build());

        TestPdf pdf = new TestPdf();
        pdf.page().text("Titulni strana");
        pdf.page().czech("Zakázka 4471 je vyfakturována");
        Files.write(orders.resolve("faktura.pdf"), pdf.build());

        Files.write(archive.resolve("balik.zip"), new ZipWriter()
                .add("vnitrni.docx", new Docx().document("Obsah", "Zákazka 4471 uvnitř archivu").build()).build());

        Files.write(orders.resolve("poznamka.txt"), "První řádek\nzákazka 4471 v poznámce\n".getBytes(StandardCharsets.UTF_8));
    }

    private static final class Outcome implements SearchListener {
        final List<FileResult> results = Collections.synchronizedList(new ArrayList<>());
        final List<ScanError> errors = Collections.synchronizedList(new ArrayList<>());
        SearchSummary summary;

        @Override
        public void resultFound(FileResult result) {
            results.add(result);
        }

        @Override
        public void errorFound(ScanError error) {
            errors.add(error);
        }

        FileResult result(String name) {
            synchronized (results) {
                for (FileResult result : results) {
                    if (result.fileName().equals(name)) {
                        return result;
                    }
                }
            }
            throw new AssertionError("no result for " + name + " in " + results);
        }
    }

    private static SearchOptions options(String query) {
        SearchOptions options = new SearchOptions();
        options.setRootPath(root.toString());
        options.setQuery(query);
        options.setMode(SearchMode.CONTENT);
        options.setSearchZip(true);
        return options;
    }

    private static Outcome search(SearchOptions options) {
        Outcome outcome = new Outcome();
        outcome.summary = new SearchEngine().run(options, new CancellationToken(), outcome);
        return outcome;
    }

    @Test
    void theRegistryOffersEveryFormatAndNothingElse() {
        Set<String> expected = new TreeSet<>();
        expected.addAll(TextReaders.PLAIN);
        expected.addAll(TextReaders.MARKUP);
        expected.addAll(TextReaders.XML);
        expected.addAll(TextReaders.BINARY_ONLY);
        expected.addAll(Arrays.asList(".rtf", ".eml",
                ".docx", ".docm", ".dotx", ".dotm",
                ".xlsx", ".xlsm", ".xltx", ".xltm",
                ".pptx", ".pptm", ".ppsx", ".potx", ".potm",
                ".odt", ".ods", ".odp",
                ".doc", ".dot", ".xls", ".xlt",
                ".pdf", ".zip"));
        assertEquals(expected, Extractors.standard().supportedExtensions());
    }

    @Test
    void everyKindOfDocumentSaysWhereTheMatchIs() {
        Outcome outcome = search(options("zakazka 4471"));

        assertTrue(outcome.errors.isEmpty(), outcome.errors.toString());
        assertEquals("Odstavec 2", outcome.result("smlouva.docx").location());
        assertEquals("List1!B14", outcome.result("rozpocet.xlsx").location());
        assertEquals("List1!B7", outcome.result("stary.xls").location());
        assertEquals("Snímek 2", outcome.result("prezentace.pptx").location());
        assertEquals("Odstavec 2", outcome.result("zapis.odt").location());
        assertEquals("Strana 2", outcome.result("faktura.pdf").location());
        assertEquals("[zip] vnitrni.docx → Odstavec 2", outcome.result("balik.zip").location());
        assertEquals("Řádek 2", outcome.result("poznamka.txt").location());
        assertEquals(8, outcome.results.size());
    }

    @Test
    void thePreviewReadsTheSpreadsheetRowAndTheSheetAroundIt() {
        FileResult workbook = search(options("zakazka 4471")).result("rozpocet.xlsx");
        Occurrence occurrence = workbook.firstOccurrence();
        assertNotNull(occurrence);

        SheetSlice slice = Sheets.read(workbook.fullPath(), occurrence.blockIndex(), options("x"));
        assertNotNull(slice);
        assertEquals(14, slice.matchRow());
        assertEquals("B", slice.matchColumn());
        assertNotNull(slice.header());
        assertEquals("Popis", slice.header().cell("B").text());
        assertEquals(Arrays.asList(12, 13, 14, 15, 16), rows(slice));

        Surroundings row = Context.read(workbook.fullPath(), occurrence.blockIndex(), options("x"));
        assertEquals("List1!A14", row.before().get(0).location());
        assertEquals("List1!C14", row.after().get(0).location());
    }

    @Test
    void anOldWorkbookGivesASliceToo() {
        FileResult workbook = search(options("zakazka 4471")).result("stary.xls");
        Occurrence occurrence = workbook.firstOccurrence();
        assertNotNull(occurrence);
        SheetSlice slice = Sheets.read(workbook.fullPath(), occurrence.blockIndex(), options("x"));
        assertNotNull(slice);
        assertEquals(7, slice.matchRow());
        assertNotNull(slice.header());
    }

    @Test
    void aTextDocumentHasNoSlice() {
        FileResult note = search(options("zakazka 4471")).result("poznamka.txt");
        Occurrence occurrence = note.firstOccurrence();
        assertNotNull(occurrence);
        assertNull(Sheets.read(note.fullPath(), occurrence.blockIndex(), options("x")));
        assertEquals("Řádek 1", Context.read(note.fullPath(), occurrence.blockIndex(), options("x")).before().get(0).location());
    }

    private static List<Integer> rows(SheetSlice slice) {
        List<Integer> rows = new ArrayList<>();
        for (SheetSlice.Line line : slice.lines()) {
            rows.add(line.row());
        }
        return rows;
    }

    @Test
    void theWorkbookExportDropsTheTextColumnWhenAsked(@TempDir Path out) throws Exception {
        ResultWriter xlsx = ResultWriters.byId("xlsx");
        assertNotNull(xlsx);
        List<FileResult> results = search(options("zakazka 4471")).results;
        Path target = out.resolve("nalezy.xlsx");
        ResultWriters.write(xlsx, target, results, false, false);

        ZipArchive zip = ZipArchive.open(new BytesInput(Files.readAllBytes(target)));
        ZipArchive.Entry sheet = zip.entry("xl/worksheets/sheet1.xml");
        assertNotNull(sheet);
        String xml = new String(zip.read(sheet, 10_000_000), StandardCharsets.UTF_8);
        assertFalse(xml.contains("Náhled"));
        assertFalse(xml.contains("4471 pro firmu"));
        assertEquals(9, ExportTable.of(results, false, false).headers().size());
    }

    @Test
    void theFoundFilesArePackedWithTheirFolders(@TempDir Path out) throws Exception {
        SearchOptions options = options("zakazka 4471");
        List<FileResult> results = search(options).results;
        Path target = out.resolve("nalezy.zip");

        ResultArchive.Report report = ResultArchive.write(target, results, options.rootList(), true, false, true,
                new CancellationToken(), (done, total, path) -> {
                });

        assertEquals(8, report.files());
        assertTrue(report.skipped().isEmpty());
        Set<String> names = new TreeSet<>();
        for (ZipArchive.Entry entry : ZipArchive.open(new BytesInput(Files.readAllBytes(target))).entries()) {
            names.add(entry.fullName());
        }
        assertTrue(names.contains("Zakazky/smlouva.docx"), names.toString());
        assertTrue(names.contains("Archiv/stary.xls"), names.toString());
        assertTrue(names.contains(ResultArchive.LIST_NAME), names.toString());
    }

    /** Every entry of an archive written by the export: path → bytes. */
    private static Map<String, byte[]> unpack(Path zip) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        ZipArchive archive = ZipArchive.open(new BytesInput(Files.readAllBytes(zip)));
        for (ZipArchive.Entry entry : archive.entries()) {
            entries.put(entry.fullName(), archive.read(entry, 100_000_000));
        }
        return entries;
    }

    @Test
    void fromAnArchiveOnlyTheMatchingFilesAreExportedWhole(@TempDir Path tree, @TempDir Path out) throws Exception {
        byte[] contract = new Docx().document("Smlouva", "Zákazka 4471 v záloze").build();
        byte[] note = "zakazka 4471 poznamka\n".getBytes(StandardCharsets.UTF_8);
        byte[] other = new Docx().document("Nic tu není").build();
        Path folder = Files.createDirectories(tree.resolve("Zalohy/2026"));
        Files.write(folder.resolve("zaloha.zip"), new ZipWriter()
                .folder("smlouvy/")
                .add("smlouvy/smlouva-řezáč.docx", contract)
                .stored("poznamky/poznamka.txt", note)
                .add("smlouvy/jina.docx", other)
                .add("obrazek.bin", new byte[] {1, 2, 3}).build());
        Files.write(folder.resolve("mimo.txt"), "zakazka 4471".getBytes(StandardCharsets.UTF_8));

        SearchOptions options = new SearchOptions();
        options.setRootPath(tree.toString());
        options.setQuery("zakazka 4471");
        options.setMode(SearchMode.CONTENT);
        options.setSearchZip(true);
        List<FileResult> results = search(options).results;
        assertEquals(2, results.size(), results.toString());

        Path target = out.resolve("nalezy.zip");
        ResultArchive.Report report = ResultArchive.write(target, results, options.rootList(), true, false, true,
                options, new CancellationToken(), (done, total, path) -> {
                });

        assertTrue(report.skipped().isEmpty(), report.skipped().toString());
        assertEquals(3, report.files());
        Map<String, byte[]> entries = unpack(target);
        assertEquals(new TreeSet<>(Arrays.asList(
                        "Zalohy/2026/mimo.txt",
                        "Zalohy/2026/zaloha (zip)/smlouvy/smlouva-řezáč.docx",
                        "Zalohy/2026/zaloha (zip)/poznamky/poznamka.txt",
                        ResultArchive.LIST_NAME, ResultArchive.RECORD_NAME)),
                new TreeSet<>(entries.keySet()));
        // Taken out whole: byte for byte what was packed in the original archive.
        assertArrayEquals(contract, entries.get("Zalohy/2026/zaloha (zip)/smlouvy/smlouva-řezáč.docx"));
        assertArrayEquals(note, entries.get("Zalohy/2026/zaloha (zip)/poznamky/poznamka.txt"));

        // And it opens: searching the unpacked export finds the same text in the same file.
        Path unpacked = Files.createDirectories(out.resolve("rozbaleno"));
        for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
            Path file = unpacked.resolve(entry.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, entry.getValue());
        }
        SearchOptions again = new SearchOptions();
        again.setRootPath(unpacked.toString());
        again.setQuery("zakazka 4471");
        again.setMode(SearchMode.CONTENT);
        assertEquals("Odstavec 2", search(again).result("smlouva-řezáč.docx").location());

        String record = new String(entries.get(ResultArchive.RECORD_NAME), StandardCharsets.UTF_8);
        assertTrue(record.contains("zaloha.zip → smlouvy/smlouva-řezáč.docx"), record);
        assertTrue(record.contains("zakazka 4471"), record);
    }

    @Test
    void namesFoundInsideAnArchiveAreExportedOnTheirOwn(@TempDir Path tree, @TempDir Path out) throws Exception {
        byte[] invoice = new byte[] {37, 80, 68, 70, 0, 1, 2};
        Files.write(Files.createDirectories(tree.resolve("Zalohy")).resolve("zaloha.zip"), new ZipWriter()
                .add("2026/faktura-novak.pdf", invoice)
                .add("2026/smlouva.pdf", new byte[] {9}).build());

        SearchOptions options = new SearchOptions();
        options.setRootPath(tree.toString());
        options.setQuery("faktura");
        options.setMode(SearchMode.FILE_NAMES);
        options.setSearchZip(true);
        List<FileResult> results = search(options).results;

        Path target = out.resolve("nalezy.zip");
        ResultArchive.write(target, results, options.rootList(), false, false, true, options,
                new CancellationToken(), (done, total, path) -> {
                });

        Map<String, byte[]> entries = unpack(target);
        assertEquals(new TreeSet<>(Arrays.asList("Zalohy/zaloha (zip)/2026/faktura-novak.pdf", ResultArchive.RECORD_NAME)),
                new TreeSet<>(entries.keySet()));
        assertArrayEquals(invoice, entries.get("Zalohy/zaloha (zip)/2026/faktura-novak.pdf"));
    }
}
