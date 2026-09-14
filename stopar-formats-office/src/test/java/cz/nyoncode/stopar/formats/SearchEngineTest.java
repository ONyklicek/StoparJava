package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.testkit.office.Docx;
import cz.nyoncode.stopar.testkit.office.Pptx;
import cz.nyoncode.stopar.testkit.office.Xls;
import cz.nyoncode.stopar.testkit.office.Xlsx;
import cz.nyoncode.stopar.testkit.office.ZipWriter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The office readers inside a whole search, as the original SearchEngineTests saw them on their sample tree. */
class SearchEngineTest {

    @TempDir
    static Path root;

    @BeforeAll
    static void sampleTree() throws IOException {
        Path folder = Files.createDirectories(root.resolve("Zakazka 2026"));
        Files.write(folder.resolve("smlouva.docx"), new Docx().document("Úvodní odstavec.", "Zákazka 4471 byla přijata dne 3. 2. 2026.").build());

        Xlsx workbook = new Xlsx();
        workbook.sheet("List1").text("C14", "Zákazka 4471 Řezáč").formula("D14", "SUM(A1:A2)", "3");
        Files.write(folder.resolve("rozpocet.xlsx"), workbook.build());

        Files.write(folder.resolve("prezentace.pptx"), new Pptx().slide("Nadpis snímku").slide("Zákazka 4471 v prezentaci").build());

        Xls old = new Xls().format(164, "dd.mm.yyyy");
        int date = old.style(164);
        old.sheet("List1").label(6, 1, "Zákazka 4471").number(7, 1, 46095, date);
        Files.write(folder.resolve("stary.xls"), old.build());

        Files.write(folder.resolve("archiv.zip"), new ZipWriter()
                .add("vnitrni.docx", new Docx().document("Úvodní odstavec.", "Skrytá zákazka v archivu").build()).build());
    }

    private static String location(Documents.Outcome outcome, String name) {
        return outcome.result(name).location();
    }

    @Test
    void reports_the_exact_place_inside_the_document() {
        Documents.Outcome outcome = Documents.search(root, "Zakazka", SearchMode.CONTENT, true);

        assertEquals("List1!C14", location(outcome, "rozpocet.xlsx"));
        assertEquals("List1!B7", location(outcome, "stary.xls"));
        assertEquals("Odstavec 2", location(outcome, "smlouva.docx"));
        assertEquals("Snímek 2", location(outcome, "prezentace.pptx"));
        assertTrue(outcome.errors.isEmpty(), outcome.errors.toString());
    }

    @Test
    void looks_inside_archives_when_asked() {
        Documents.Outcome outcome = Documents.search(root, "Zakazka", SearchMode.CONTENT, true);
        assertTrue(location(outcome, "archiv.zip").contains("[zip] vnitrni.docx"));
    }

    @Test
    void leaves_archives_alone_when_not_asked() {
        Documents.Outcome outcome = Documents.search(root, "Zakazka", SearchMode.CONTENT, false);
        assertFalse(outcome.results.stream().anyMatch(r -> r.fileName().equals("archiv.zip")));
    }

    @Test
    void finds_a_formula_and_a_formatted_date() {
        FileResult formula = Documents.search(root, "SUM(A1", SearchMode.CONTENT, false).result("rozpocet.xlsx");
        assertEquals("List1!D14 (vzorec)", formula.location());

        FileResult date = Documents.search(root, "14.03.2026", SearchMode.CONTENT, false).result("stary.xls");
        assertEquals("List1!B8", date.location());
    }

    /**
     * A locked workbook is listed as locked and not dug through with the crude scan: its bytes are
     * encrypted, and text the scan found in them would be noise passing for hits.
     */
    @Test
    void a_locked_workbook_is_reported_and_not_scanned(@TempDir Path folder) throws IOException {
        Xls locked = new Xls().locked();
        locked.sheet("List1").label(0, 0, "tajemstvi");
        Files.write(folder.resolve("zamceny.xls"), locked.build());

        Documents.Outcome outcome = Documents.search(folder, "tajemstvi", SearchMode.CONTENT, false);

        assertTrue(outcome.results.isEmpty(), outcome.results.toString());
        assertEquals(1, outcome.errors.size(), outcome.errors.toString());
        assertEquals("Sešit Excelu je chráněný heslem.", outcome.errors.get(0).reason());
    }
}
