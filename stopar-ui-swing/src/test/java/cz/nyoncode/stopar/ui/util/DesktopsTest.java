package cz.nyoncode.stopar.ui.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What asks before it is opened: the extension read the way the system's launcher reads it. */
class DesktopsTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("Trailing dots and spaces do not hide a program, nor does a name that is only an extension")
    void extensionAsTheLauncherSeesIt() {
        assertEquals(".exe", Desktops.launcherExtension("C:\\\\Faktury\\\\faktura.exe."));
        assertEquals(".exe", Desktops.launcherExtension("C:\\\\Faktury\\\\faktura.EXE . ."));
        assertEquals(".bat", Desktops.launcherExtension("C:\\Faktury\\.bat"));
        assertTrue(Desktops.isExecutable("C:\\Faktury\\.bat"));
        assertTrue(Desktops.isExecutable("C:\\Faktury\\.EXE."));
        assertEquals(".pdf", Desktops.launcherExtension("/home/a/b.c/faktura.pdf"));
        assertEquals("", Desktops.launcherExtension("/home/a/b.c/nastroj"));
        assertTrue(Desktops.isExecutable("C:\\\\Faktury\\\\faktura.exe."));
        assertTrue(Desktops.isExecutable("C:\\\\Faktury\\\\odkaz.url"));
        assertFalse(Desktops.isExecutable(temp.resolve("faktura.pdf").toString()));
    }

    @Test
    @DisabledOnOs(OS.WINDOWS)
    @DisplayName("Outside Windows an executable with an unknown extension asks; a document does not")
    void executableBit() throws IOException {
        Path tool = Files.createFile(temp.resolve("nastroj.v2"));
        Path document = Files.createFile(temp.resolve("faktura.pdf"));
        assertFalse(Desktops.isExecutable(tool.toString()));
        assertTrue(tool.toFile().setExecutable(true));
        assertTrue(document.toFile().setExecutable(true));
        assertTrue(Desktops.isExecutable(tool.toString()));
        assertFalse(Desktops.isExecutable(document.toString()));
    }
}
