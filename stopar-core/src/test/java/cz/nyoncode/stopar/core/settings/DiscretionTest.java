package cz.nyoncode.stopar.core.settings;

import cz.nyoncode.stopar.core.search.SearchOptions;
import cz.nyoncode.stopar.core.testing.Searches;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ported from DiscretionTests, the settings half: working over a share whose folder names are
 * themselves confidential. Nothing is encrypted — the key would have to sit beside the file. What it
 * does is not write things down. The export half is in {@code export.CsvExportTest}.
 */
class DiscretionTest {

    @TempDir
    Path root;

    @Test
    @DisplayName("Folders are remembered unless somebody says otherwise")
    void foldersAreRememberedUnlessSomebodySaysOtherwise() {
        AppSettings settings = new AppSettings();

        assertTrue(settings.isRememberFolders());

        settings.addRecentFolder("S:\\Zakazky 2026");
        assertEquals(Collections.singletonList("S:\\Zakazky 2026"), settings.getRecentFolders());
    }

    /** A settings file written before the switch existed has to keep behaving as it did. */
    @Test
    @DisplayName("A settings file that predates the switch still remembers")
    void aSettingsFileThatPredatesTheSwitchStillRemembers() throws IOException {
        Path path = Searches.write(root.resolve("settings.json"), "{ \"Theme\": \"Dark\" }");

        AppSettings loaded = AppSettings.load(path);
        assertTrue(loaded.isRememberFolders());
        assertEquals("Dark", loaded.getTheme());
    }

    @Test
    @DisplayName("Nothing is written down while discretion is on")
    void nothingIsWrittenDownWhileDiscretionIsOn() {
        AppSettings settings = new AppSettings();
        settings.setRememberFolders(false);
        settings.addRecentFolder("S:\\Zakazky 2026\\Nemocnice");

        assertTrue(settings.getRecentFolders().isEmpty());
    }

    /** The folders of the run just finished are the other half of it. */
    @Test
    @DisplayName("The folders of the run are kept out of the file too")
    void theFoldersOfTheRunAreKeptOutOfTheFileToo() {
        SearchOptions options = new SearchOptions();
        options.setRoots(Arrays.asList("S:\\Zakazky", "\\\\nas\\archiv"));

        AppSettings remembering = new AppSettings();
        remembering.captureFrom(options);
        assertEquals(2, remembering.getFolders().size());

        AppSettings discreet = new AppSettings();
        discreet.setRememberFolders(false);
        discreet.captureFrom(options);
        assertTrue(discreet.getFolders().isEmpty());
    }

    @Test
    @DisplayName("Forgetting empties both lists and writes that out at once")
    void forgettingEmptiesBothListsAndWritesThatOutAtOnce() throws IOException {
        Path path = root.resolve("zapomen.json");
        AppSettings settings = new AppSettings();
        settings.addRecentFolder("S:\\Zakazky 2026\\Nemocnice Beroun");
        settings.getFolders().add("S:\\Zakazky 2026\\Nemocnice Beroun");
        settings.save(path);
        assertTrue(new String(Files.readAllBytes(path), StandardCharsets.UTF_8).contains("Nemocnice"));

        settings.forgetFolders(path);

        assertTrue(settings.getRecentFolders().isEmpty());
        assertTrue(settings.getFolders().isEmpty());

        // On disk as well, not only in memory: somebody who asks for this asks for it now.
        assertFalse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8).contains("Nemocnice"));
        assertTrue(AppSettings.load(path).getRecentFolders().isEmpty());
        assertTrue(AppSettings.load(path).getFolders().isEmpty());
    }
}
