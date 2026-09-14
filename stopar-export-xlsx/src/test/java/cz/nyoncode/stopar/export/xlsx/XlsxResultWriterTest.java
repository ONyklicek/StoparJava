package cz.nyoncode.stopar.export.xlsx;

import cz.nyoncode.stopar.core.export.ExportTable;
import cz.nyoncode.stopar.core.export.ResultWriter;
import cz.nyoncode.stopar.core.export.ResultWriters;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.io.ZipArchive;
import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.MatchSpan;
import cz.nyoncode.stopar.core.model.Occurrence;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class XlsxResultWriterTest {

    private static FileResult result(String name, String text) {
        FileResult result = new FileResult("/data/" + name, name, "/data", "txt", 0L, FileResult.UNKNOWN_TIME, 2048);
        result.addHits(1);
        result.occurrences().add(new Occurrence("Řádek 3", text, Collections.singletonList(new MatchSpan(0, 5)), 2));
        return result;
    }

    private static byte[] write(ExportTable table) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new XlsxResultWriter().write(table, out);
        return out.toByteArray();
    }

    private static Document part(byte[] workbook, String name) throws Exception {
        ZipArchive zip = ZipArchive.open(new BytesInput(workbook));
        ZipArchive.Entry entry = zip.entry(name);
        assertNotNull(entry, name);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(zip.read(entry, 10_000_000)));
    }

    private static List<List<String>> cells(Document sheet) {
        List<List<String>> rows = new ArrayList<>();
        NodeList rowNodes = sheet.getElementsByTagNameNS("*", "row");
        for (int r = 0; r < rowNodes.getLength(); r++) {
            List<String> row = new ArrayList<>();
            NodeList texts = ((Element) rowNodes.item(r)).getElementsByTagNameNS("*", "t");
            for (int c = 0; c < texts.getLength(); c++) {
                row.add(texts.item(c).getTextContent());
            }
            rows.add(row);
        }
        return rows;
    }

    @Test
    void isFoundByTheServiceLoader() {
        ResultWriter writer = ResultWriters.byId("xlsx");
        assertNotNull(writer);
        assertEquals(".xlsx", writer.extension());
    }

    @Test
    void writesAWorkbookWithTheHeaderAndOneRowPerFile() throws Exception {
        byte[] bytes = write(ExportTable.of(Arrays.asList(result("a.txt", "Zakázka číslo 4471")), false, true));

        Document workbook = part(bytes, "xl/workbook.xml");
        assertEquals("Nálezy", ((Element) workbook.getElementsByTagNameNS("*", "sheet").item(0)).getAttribute("name"));

        List<List<String>> rows = cells(part(bytes, "xl/worksheets/sheet1.xml"));
        assertEquals(2, rows.size());
        assertEquals(Arrays.asList("Soubor", "Typ", "Nálezů", "Umístění", "Náhled", "Změněno", "Vytvořeno", "Velikost",
                "Složka", "Poznámka"), rows.get(0));
        assertEquals("a.txt", rows.get(1).get(0));
        assertEquals("«Zakáz»ka číslo 4471", rows.get(1).get(4));
        assertEquals("2 kB", rows.get(1).get(7));
    }

    @Test
    void theHeaderIsFrozenAndBold() throws Exception {
        byte[] bytes = write(ExportTable.of(Arrays.asList(result("a.txt", "Zakázka")), false, true));
        Document sheet = part(bytes, "xl/worksheets/sheet1.xml");
        Element pane = (Element) sheet.getElementsByTagNameNS("*", "pane").item(0);
        assertEquals("frozen", pane.getAttribute("state"));
        assertEquals("1", pane.getAttribute("ySplit"));
        Element firstCell = (Element) sheet.getElementsByTagNameNS("*", "c").item(0);
        assertEquals("1", firstCell.getAttribute("s"));
    }

    @Test
    void withoutTextTheColumnIsDroppedWhole() throws Exception {
        byte[] bytes = write(ExportTable.of(Arrays.asList(result("a.txt", "Zakázka číslo 4471")), false, false));
        List<List<String>> rows = cells(part(bytes, "xl/worksheets/sheet1.xml"));
        assertEquals(9, rows.get(0).size());
        assertFalse(rows.get(0).contains("Náhled"));
        for (String value : rows.get(1)) {
            assertFalse(value.contains("4471"));
        }
    }

    @Test
    void valuesThatLookLikeFormulasOrMarkupStayText() throws Exception {
        byte[] bytes = write(ExportTable.of(Arrays.asList(result("=cmd|' /C calc'!A0.txt", "<b>a & b</b>")), false, true));
        List<List<String>> rows = cells(part(bytes, "xl/worksheets/sheet1.xml"));
        assertEquals("=cmd|' /C calc'!A0.txt", rows.get(1).get(0));
        assertEquals("«<b>a »& b</b>", rows.get(1).get(4));
    }

    @Test
    void controlCharactersAndLiteralEscapesSurvive() throws Exception {
        StringWriter out = new StringWriter();
        XlsxResultWriter.escape(out, "ab_x0041_c");
        assertEquals("a_x0001_b_x005F_x0041_c", out.toString());
    }

    @Test
    void longValuesAreCutToTheCellLimit() throws Exception {
        char[] filler = new char[40_000];
        Arrays.fill(filler, 'x');
        FileResult wide = new FileResult("/data/w.txt", "w.txt", new String(filler), "txt", 0L, 0L, 1);
        List<List<String>> rows = cells(part(write(ExportTable.of(Arrays.asList(wide), false, true)),
                "xl/worksheets/sheet1.xml"));
        assertEquals(XlsxResultWriter.CELL_LIMIT, rows.get(1).get(8).length());
        assertEquals("A", XlsxResultWriter.column(0));
        assertEquals("AA", XlsxResultWriter.column(26));
    }

    @Test
    void identicalResultsGiveIdenticalFiles() throws Exception {
        ExportTable table = ExportTable.of(Arrays.asList(result("a.txt", "Zakázka")), true, true);
        assertArrayEquals(write(table), write(table));
    }

    @Test
    void writingToAFileReplacesItOnlyWhenComplete(@TempDir Path folder) throws Exception {
        Path target = folder.resolve("nalezy.xlsx");
        ResultWriters.write(new XlsxResultWriter(), target, Arrays.asList(result("a.txt", "Zakázka")), false, true);
        assertTrue(Files.size(target) > 500);
        try (java.util.stream.Stream<Path> files = Files.list(folder)) {
            assertEquals(1, files.count());
        }
    }
}
