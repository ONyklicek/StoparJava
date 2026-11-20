package cz.nyoncode.stopar.core.preview;

import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.text.Syntax;
import cz.nyoncode.stopar.core.util.CancellationToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The file's own lines around a match, for the preview. */
class SourcesTest {

    @TempDir
    Path temp;

    private static SearchOptions query(String text) {
        SearchOptions options = new SearchOptions();
        options.setQuery(text);
        return options;
    }

    @Test
    @DisplayName("Lines either side, numbered, indentation kept, the match marked")
    void linesAround() throws IOException {
        Path file = temp.resolve("web.config");
        Files.write(file, ("<configuration>\n  <appSettings>\n    <add key=\"db\" value=\"Novák &amp; syn\"/>\n"
                + "  </appSettings>\n</configuration>\n").getBytes(StandardCharsets.UTF_8));

        SourceSlice slice = Sources.read(file.toString(), "Řádek 3", query("novak & syn"), 1, CancellationToken.none());

        assertNotNull(slice);
        assertEquals(Syntax.XML, slice.syntax());
        assertEquals(3, slice.lines().size());
        assertEquals(1, slice.target());
        SourceSlice.Line target = slice.lines().get(1);
        assertEquals(3, target.number());
        assertTrue(target.text().startsWith("    <add"), target.text());
        assertEquals(1, target.matches().size());
        assertTrue(slice.truncated());
    }

    @Test
    @DisplayName("A one-line export is laid out around the match")
    void oneLineExport() throws IOException {
        StringBuilder xml = new StringBuilder("<faktury>");
        for (int i = 0; i < 400; i++) {
            xml.append("<faktura><cislo>").append(i).append("</cislo><odberatel>Firma ").append(i)
                    .append("</odberatel></faktura>");
        }
        xml.append("</faktury>");
        Path file = temp.resolve("export.xml");
        Files.write(file, xml.toString().getBytes(StandardCharsets.UTF_8));

        SourceSlice slice = Sources.read(file.toString(), "Řádek 1", query("Firma 321"), 4, CancellationToken.none());

        assertNotNull(slice);
        assertTrue(slice.reformatted());
        assertEquals(1, slice.reformattedLine());
        SourceSlice.Line target = slice.lines().get(slice.target());
        assertTrue(target.text().contains("<odberatel>Firma 321</odberatel>"), target.text());
        assertFalse(target.matches().isEmpty());
    }

    @Test
    @DisplayName("Not for documents, archives, or locations that are not lines")
    void onlyForLines() throws IOException {
        Path file = temp.resolve("a.txt");
        Files.write(file, "a\nb\n".getBytes(StandardCharsets.UTF_8));
        assertNull(Sources.read(file.toString(), "Odstavec 1", query("a"), 2, CancellationToken.none()));
        assertNull(Sources.read(file.toString(), "[zip] x.txt → Řádek 1", query("a"), 2, CancellationToken.none()));
        assertNull(Sources.read(temp.resolve("a.docx").toString(), "Řádek 1", query("a"), 2, CancellationToken.none()));
        assertNull(Sources.read(file.toString(), "Řádek 9", query("a"), 2, CancellationToken.none()));
        assertEquals(Syntax.LOG, Syntax.forFileName("catalina.2026-11-20.log"));
        assertEquals(Syntax.LOG, Syntax.forFileName("app.log.3"));
    }

    @Test
    @DisplayName("A one-line JSON export is laid out from a whole member, strings intact")
    void oneLineJson() throws IOException {
        StringBuilder json = new StringBuilder("{\"faktury\":[");
        for (int i = 0; i < 300; i++) {
            json.append(i == 0 ? "" : ",").append("{\"cislo\":\"2026/").append(i)
                    .append("\",\"odberatel\":{\"nazev\":\"Firma ").append(i).append(" s.r.o., Praha\"}}");
        }
        json.append("]}");
        Path file = temp.resolve("export.json");
        Files.write(file, json.toString().getBytes(StandardCharsets.UTF_8));

        SourceSlice slice = Sources.read(file.toString(), "Řádek 1", query("Firma 123"), 4, CancellationToken.none());

        assertNotNull(slice);
        assertTrue(slice.reformatted());
        SourceSlice.Line target = slice.lines().get(slice.target());
        assertEquals("\"nazev\": \"Firma 123 s.r.o., Praha\"", target.text().trim());
        assertFalse(target.matches().isEmpty());
    }
}
