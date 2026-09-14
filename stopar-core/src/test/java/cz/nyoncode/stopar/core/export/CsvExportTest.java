package cz.nyoncode.stopar.core.export;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.testing.SampleTree;
import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from ExporterTests (the CSV half; the workbook belongs to the XLSX module) and from the
 * export half of DiscretionTests, over the text-based sample tree.
 */
class CsvExportTest {

    @TempDir
    static Path temp;

    private static SampleTree tree;

    @TempDir
    Path out;

    @BeforeAll
    static void createTree() throws IOException {
        tree = SampleTree.create(temp.resolve("strom"));
    }

    private Path export(String name, List<FileResult> results, boolean allHits, boolean withText) throws IOException {
        Path path = out.resolve(name);
        ResultWriters.write(new CsvResultWriter(), path, results, allHits, withText);
        return path;
    }

    private static String read(Path path) throws IOException {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    /** Lines of the file without the byte-order mark. */
    private static List<String> lines(Path path) throws IOException {
        String text = read(path);
        if (text.startsWith("﻿")) {
            text = text.substring(1);
        }
        return Arrays.asList(text.split("\r\n"));
    }

    /** Without the byte-order mark Czech Excel mangles the diacritics on open. */
    @Test
    @DisplayName("CSV starts with a UTF-8 byte-order mark")
    void csvStartsWithAUtf8ByteOrderMark() throws IOException {
        byte[] bytes = Files.readAllBytes(export("a.csv", tree.search("Zakazka"), false, true));

        assertArrayEquals(new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, Arrays.copyOf(bytes, 3));
    }

    @Test
    @DisplayName("CSV is separated by semicolons and ends lines with CRLF")
    void csvIsSeparatedBySemicolons() throws IOException {
        Path path = export("a.csv", tree.search("Zakazka"), false, true);
        String header = lines(path).get(0);

        assertTrue(header.contains(";"));
        assertTrue(header.startsWith("Soubor;"));
        assertEquals(10, header.split(";").length);
        assertTrue(read(path).endsWith("\r\n"));
    }

    /** The count column would otherwise disagree with the number of rows. */
    @Test
    @DisplayName("Says so when it lists only the first matches")
    void saysSoWhenItListsOnlyTheFirstMatches() throws IOException {
        Path folder = out.resolve("cap");
        Searches.write(folder.resolve("mnoho.txt"),
                Stream.iterate(1, i -> i + 1).limit(120).map(i -> "zakazka " + i).collect(Collectors.joining("\n")));

        SearchOptions options = Searches.options(folder, "zakazka");
        options.setMaxHitsPerFile(50);
        List<FileResult> results = Searches.run(options).results;
        assertEquals(1, results.size());

        List<String> lines = lines(export("cap.csv", results, true, true));

        assertEquals(120, results.get(0).hitCount());
        assertEquals(50, lines.size() - 1);
        assertTrue(lines.get(0).contains("Poznámka"));
        assertTrue(lines.get(1).contains("prvních 50 z 120"), lines.get(1));
        assertFalse(lines.get(2).contains("prvních"));
    }

    @Test
    @DisplayName("Every hit gets its own row when asked")
    void everyHitGetsItsOwnRowWhenAsked() throws IOException {
        List<FileResult> results = tree.search("zakazka").stream()
                .filter(r -> r.fileName().equals("opakovani.txt")).collect(Collectors.toList());

        assertEquals(2, lines(export("soubor.csv", results, false, true)).size());   // header + one file
        assertEquals(5, lines(export("nalez.csv", results, true, true)).size());     // header + four matches
    }

    @Test
    @DisplayName("The match is marked in the preview column")
    void theMatchIsMarkedInThePreviewColumn() throws IOException {
        List<String> lines = lines(export("a.csv", tree.search("Zakazka"), false, true));

        assertTrue(lines.stream().anyMatch(l -> l.startsWith("poznamka.txt;txt;1;Řádek 2;«Zákazka» číslo 4471")),
                lines.toString());
    }

    @Test
    @DisplayName("Writing to a file leaves no temporary file behind")
    void writingLeavesNoTemporaryFileBehind() throws IOException {
        export("a.csv", tree.search("Zakazka"), false, true);

        try (Stream<Path> files = Files.list(out)) {
            assertEquals(Lists.of("a.csv"), files.map(p -> p.getFileName().toString()).collect(Collectors.toList()));
        }
    }

    @Test
    @DisplayName("A file with no hit inside is still listed with its note")
    void aFileWithNoHitInsideIsStillListed() {
        FileResult bare = new FileResult("/x/prazdny.txt", "prazdny.txt", "/x", "txt", FileResult.UNKNOWN_TIME,
                FileResult.UNKNOWN_TIME, 512);
        bare.addHits(3);

        ExportTable table = ExportTable.of(Lists.of(bare), true, true);

        assertEquals(1, table.rows().size());
        List<String> row = table.rows().get(0);
        assertEquals("prazdny.txt", row.get(0));
        assertEquals("", row.get(5));
        assertEquals("512 B", row.get(7));
        assertEquals("vypsáno prvních 0 z 3 výskytů", row.get(9));
    }

    @Test
    @DisplayName("The export takes the text from the kept occurrences")
    void theExportTakesTheTextFromTheKeptOccurrences() {
        FileResult result = new FileResult("/x/a.txt", "a.txt", "/x", "txt", 0, 0, 2048);
        result.addHits(2);
        result.occurrences().add(new Occurrence("Řádek 1", "ab ab", Lists.of(new MatchSpan(0, 2), new MatchSpan(3, 2)), 0));

        ExportTable perHit = ExportTable.of(Lists.of(result), true, true);

        assertEquals(2, perHit.rows().size());
        assertEquals("«ab» ab", perHit.rows().get(0).get(4));
        assertEquals("ab «ab»", perHit.rows().get(1).get(4));
        assertEquals("2 kB", perHit.rows().get(0).get(7));
    }

    // ---------------------------------------------------------------- CSV injection and quoting

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "prosty text|prosty text",
            "=SUM(A1)|'=SUM(A1)",
            "+420|'+420",
            "-5|'-5",
            "@cmd|'@cmd",
            "a;b|\"a;b\"",
            "rekl \"ne\"|\"rekl \"\"ne\"\"\""
    })
    @DisplayName("Values are quoted and a formula is defused")
    void valuesAreQuotedAndAFormulaIsDefused(String value, String expected) {
        assertEquals(expected, CsvResultWriter.escape(value));
        assertEquals("\"a\nb\"", CsvResultWriter.escape("a\nb"));
        assertEquals("", CsvResultWriter.escape(""));
    }

    @Test
    @DisplayName("CSV is always available and found by its id")
    void csvIsAlwaysAvailable() {
        assertEquals("csv", ResultWriters.available().get(0).id());
        ResultWriter csv = ResultWriters.byId("CSV");
        assertNotNull(csv);
        assertEquals(".csv", csv.extension());
    }

    // ---------------------------------------------------------------- discretion

    private String exportText(boolean withText) throws IOException {
        return read(export("nalezy.csv", tree.search("Zakazka"), false, withText));
    }

    @Test
    @DisplayName("The export carries the text of the documents as it always did")
    void theExportCarriesTheTextOfTheDocuments() throws IOException {
        String csv = exportText(true);

        assertTrue(csv.contains("Náhled"));
        assertTrue(csv.contains("číslo 4471"));
    }

    /** An export is the moment content leaves the share. Asked not to, it takes paths and counts only. */
    @Test
    @DisplayName("The export leaves the text behind when asked")
    void theExportLeavesTheTextBehindWhenAsked() throws IOException {
        String csv = exportText(false);

        assertFalse(csv.contains("číslo 4471"));
        assertFalse(csv.contains("Řezáče"));

        // Still a usable list: which files, how many hits, and where they are.
        assertTrue(csv.contains("poznamka.txt"));
        assertTrue(csv.contains("Soubor"));
        assertTrue(csv.contains("Nálezů"));
    }

    /** The column goes altogether: an empty one reads as a fault rather than as a decision. */
    @Test
    @DisplayName("The column is dropped rather than left blank")
    void theColumnIsDroppedRatherThanLeftBlank() throws IOException {
        List<String> lines = lines(export("bez.csv", tree.search("Zakazka"), true, false));
        String header = lines.get(0);

        assertFalse(header.contains("Náhled"));
        assertEquals(9, header.split(";").length);
        List<String> widths = new ArrayList<>();
        for (String line : lines) {
            widths.add(String.valueOf(line.split(";", -1).length));
        }
        assertTrue(widths.stream().allMatch("9"::equals), widths.toString());
    }
}
