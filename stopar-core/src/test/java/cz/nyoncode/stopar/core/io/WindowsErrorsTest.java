package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.search.SearchEngine;
import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.testing.Searches;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A file held by another program is recognised by the words of the Windows it happens on. The
 * portable tests hand in the Czech texts; the Windows ones make Windows say them.
 */
class WindowsErrorsTest {

    private static final String HELD = "Soubor je právě otevřený v jiném programu.";

    /** What a Czech Windows says, line break and all. */
    private static final WindowsErrors CZECH = new WindowsErrors(
            "Proces nemůže přistupovat k souboru, protože jej používá jiný proces.\r\n",
            "Proces nemůže přistupovat k souboru, protože jiný proces uzamkl část souboru.\r\n");

    @TempDir
    Path temp;

    @Test
    @DisplayName("A sharing violation in the language of the system is recognised")
    void sharingViolationInCzech() {
        FileSystemException refused = new FileSystemException("C:\\zakazky\\smlouva.docx", null,
                "Proces nemůže přistupovat k souboru, protože jej používá jiný proces.");

        assertTrue(CZECH.isHeldByAnotherProgram(refused));
    }

    @Test
    @DisplayName("A lock violation arrives as a bare message, and may be wrapped by the reader that hit it")
    void lockViolationWrappedInCauses() {
        IOException locked = new IOException("Proces nemůže přistupovat k souboru, protože jiný proces uzamkl část souboru");

        assertTrue(CZECH.isHeldByAnotherProgram(locked));
        assertTrue(CZECH.isHeldByAnotherProgram(new UncheckedIOException(locked)));
        assertTrue(CZECH.isHeldByAnotherProgram(new IllegalStateException("čtení PDF", new UncheckedIOException(locked))));
    }

    @Test
    @DisplayName("Anything else is not taken for a held file")
    void otherErrorsAreNot() {
        assertFalse(CZECH.isHeldByAnotherProgram(new FileSystemException("C:\\a.txt", null, "Síťová cesta nebyla nalezena.")));
        assertFalse(CZECH.isHeldByAnotherProgram(new IOException((String) null)));
        assertFalse(CZECH.isHeldByAnotherProgram(new IllegalStateException(
                "Proces nemůže přistupovat k souboru, protože jej používá jiný proces.")));
        assertFalse(new WindowsErrors(null, null).isHeldByAnotherProgram(
                new FileSystemException("C:\\a.txt", null, "Proces nemůže přistupovat k souboru, protože jej používá jiný proces.")));
    }

    @Test
    @DisplayName("A name longer than any file system takes is explained as too long, whatever the system called it")
    void overlongNameIsTooLong() {
        String name = Searches.repeat('a', 300) + ".txt";
        FileSystemException refused = new FileSystemException("C:\\slozka\\" + name, null,
                "Syntaxe názvu souboru, adresáře nebo jmenovky svazku je nesprávná.");

        assertEquals("Cesta je příliš dlouhá.", SearchEngine.describe(refused));
    }

    // ---------------------------------------------------------------- Windows, saying it in its own words

    @Test
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("A file open without delete sharing is explained as held by another program")
    void realSharingViolation() throws IOException {
        Path file = Files.write(temp.resolve("otevreny.docx"), new byte[] {1, 2, 3});

        try (FileInputStream held = new FileInputStream(file.toFile())) {
            assertTrue(held.getFD().valid());
            FileSystemException refused = assertThrows(FileSystemException.class, () -> Files.delete(file));
            assertFalse(refused instanceof AccessDeniedException);

            assertTrue(WindowsErrors.system().isHeldByAnotherProgram(refused));
            assertEquals(HELD, SearchEngine.describe(refused));
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("A file locked by another program is reported as held by the search that runs into it")
    void realLockViolationDuringSearch() throws IOException {
        Path file = Files.write(temp.resolve("ucetnictvi.txt"), "faktura 2026".getBytes(StandardCharsets.UTF_8));
        SearchOptions options = Searches.options(temp, "faktura");

        try (FileChannel owner = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            FileLock lock = owner.lock();
            try {
                Searches.Outcome outcome = Searches.run(options);

                assertTrue(outcome.errors.stream().anyMatch(e -> e.reason().equals(HELD)),
                        () -> "errors: " + outcome.errors);
            } finally {
                lock.release();
            }
        }
    }
}
