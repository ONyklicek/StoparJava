package cz.nyoncode.stopar.app;

import cz.nyoncode.stopar.core.model.SearchMode;
import cz.nyoncode.stopar.core.query.Join;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Stopař from a script: what the arguments mean, what is printed, what the exit code says. */
class CommandLineTest {

    @TempDir
    Path temp;

    private final StringWriter out = new StringWriter();
    private final StringWriter err = new StringWriter();

    private int run(String... args) {
        return new CommandLine(new PrintWriter(out, true), new PrintWriter(err, true)).run(args);
    }

    @Test
    @DisplayName("Only --software keeps the window; anything else is the command line")
    void whenTheCommandLineIsWanted() {
        assertFalse(CommandLine.wanted(new String[0]));
        assertFalse(CommandLine.wanted(new String[] {"--software"}));
        assertTrue(CommandLine.wanted(new String[] {"--napoveda"}));
    }

    @Test
    @DisplayName("A list from a file means any of its terms, unless said otherwise")
    void aListMeansAny() throws IOException {
        Path list = Files.write(temp.resolve("nazvy.txt"), "a\nb\n".getBytes(StandardCharsets.UTF_8));
        CommandLine.Request request = CommandLine.parse(new String[] {"-s", temp.toString(), "--seznam", list.toString(), "--nazvy"});
        assertEquals(Arrays.asList("a", "b"), request.options.termList());
        assertEquals(Join.ANY, request.options.getTermJoin());
        assertEquals(SearchMode.FILE_NAMES, request.options.getMode());

        CommandLine.Request all = CommandLine.parse(new String[] {"--seznam=" + list, "--vsechny"});
        assertEquals(Join.ALL, all.options.getTermJoin());
        assertThrows(IllegalArgumentException.class, () -> CommandLine.parse(new String[] {"--neznama"}));
        assertThrows(IllegalArgumentException.class, () -> CommandLine.parse(new String[] {"--slozka"}));
    }

    @Test
    @DisplayName("Found files are printed one per line and packed with the record of the search")
    void searchesPrintsAndPacks() throws IOException {
        Path root = Files.createDirectories(temp.resolve("Zakazky"));
        Files.write(root.resolve("smlouva.txt"), "zakazka 4471".getBytes(StandardCharsets.UTF_8));
        Files.write(root.resolve("jine.txt"), "nic".getBytes(StandardCharsets.UTF_8));
        Path archive = temp.resolve("nalezy.zip");

        int code = run("--slozka", root.toString(), "--hledat", "4471", "--jen-cesty", "--zabalit", archive.toString());

        assertEquals(CommandLine.FOUND, code, err.toString());
        assertEquals(root.resolve("smlouva.txt").toString(), out.toString().trim());
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            assertNotNull(zip.getEntry("smlouva.txt"));
            assertNotNull(zip.getEntry("zaznam-hledani.txt"));
        }
    }

    @Test
    @DisplayName("Nothing found is 1, a wrong command or a missing folder 2")
    void exitCodes() {
        assertEquals(CommandLine.NOTHING, run("-s", temp.toString(), "-q", "neni-tu"));
        assertEquals(CommandLine.FAILED, run("-s", temp.resolve("neexistuje").toString(), "-q", "x"));
        assertEquals(CommandLine.FAILED, run("-s", temp.toString()));
        assertEquals(CommandLine.FOUND, run("--napoveda"));
        assertTrue(out.toString().contains("--slozka"));
    }

    @Test
    @DisplayName("Escape sequences from a file never reach the terminal")
    void controlCharactersAreNotPrinted() {
        assertEquals("List\uFFFD]0;pwned\uFFFD!A1", CommandLine.printable("List\u001B]0;pwned\u0007!A1"));
        assertEquals("a b", CommandLine.printable("a\tb"));
        assertEquals("Řádek 5", CommandLine.printable("Řádek 5"));
    }
}
