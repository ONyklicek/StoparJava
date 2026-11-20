package cz.nyoncode.stopar.formats;

import cz.nyoncode.stopar.core.model.FileResult;
import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.testkit.office.ZipWriter;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Names inside a ZIP count as names: in the file-name mode as much as in the content mode. */
class ArchiveNamesTest {

    @TempDir
    static Path root;

    @BeforeAll
    static void sampleTree() throws IOException {
        Path folder = Files.createDirectories(root.resolve("Zalohy"));
        Files.write(folder.resolve("zaloha.zip"), new ZipWriter()
                .folder("2026/")
                .add("2026/faktura-novak.pdf", "%PDF-1.4 nic")
                .encrypted("2026/tajna-faktura.docx", new byte[] {1, 2, 3})
                .add("jine.txt", "bez shody").build());
    }

    @Test
    @DisplayName("The file-name mode finds names inside an archive when ZIP is ticked")
    void namesModeLooksIntoArchives() {
        Documents.Outcome outcome = Documents.search(root, "faktura", SearchMode.FILE_NAMES, true);
        FileResult archive = outcome.result("zaloha.zip");
        assertEquals(2, archive.hitCount());
        assertEquals("[zip] 2026/faktura-novak.pdf → Název souboru", archive.occurrences().get(0).location());
        assertEquals("[zip] 2026/tajna-faktura.docx → Název souboru", archive.occurrences().get(1).location());
        assertFalse(archive.nameOnly());
        assertTrue(outcome.errors.isEmpty(), outcome.errors.toString());
    }

    @Test
    @DisplayName("Without ZIP ticked the file-name mode does not open archives")
    void namesModeLeavesArchivesAloneWhenNotAsked() {
        Documents.Outcome outcome = Documents.search(root, "faktura", SearchMode.FILE_NAMES, false);
        assertFalse(outcome.results.stream().anyMatch(r -> r.fileName().equals("zaloha.zip")));
    }

    @Test
    @DisplayName("A name mask describes the whole name inside the archive too")
    void maskMatchesTheWholeEntryName() {
        Documents.Outcome outcome = Documents.search(root, "faktura*.pdf", SearchMode.FILE_NAMES, true);
        FileResult archive = outcome.result("zaloha.zip");
        assertEquals(1, archive.hitCount());
    }

    @Test
    @DisplayName("Both modes report the name of a locked entry with its path in the archive")
    void bothModesReportLockedEntryNames() {
        Documents.Outcome outcome = Documents.search(root, "tajna", SearchMode.BOTH, true);
        FileResult archive = outcome.result("zaloha.zip");
        assertTrue(archive.occurrences().stream()
                .anyMatch(o -> o.location().equals("[zip] 2026/tajna-faktura.docx → Název souboru")));
    }
}
