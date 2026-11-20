package cz.nyoncode.stopar.ui.util;

import java.awt.Desktop;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Opening files and folders with whatever the system uses for them, and the clipboard. */
public final class Desktops {

    /** Files that run something when opened; opening one from a search result deserves a question first. */
    private static final Set<String> EXECUTABLE = new HashSet<>(Arrays.asList(
            ".exe", ".com", ".bat", ".cmd", ".ps1", ".psm1", ".vbs", ".vbe", ".js", ".jse", ".wsf", ".wsh", ".msi",
            ".msp", ".scr", ".cpl", ".hta", ".reg", ".lnk", ".pif", ".jar", ".msc", ".gadget", ".application",
            ".sh", ".command", ".app",
            // Windows: shortcuts and containers that run or mount something
            ".url", ".scf", ".settingcontent-ms", ".appref-ms", ".library-ms", ".chm", ".iso", ".img", ".vhd",
            ".vhdx", ".xll", ".inf", ".sct", ".wsc", ".diagcab", ".jnlp", ".py", ".pyw", ".ps1xml", ".psd1",
            ".cpl", ".ws", ".msix", ".appx", ".appxbundle",
            // macOS and Linux
            ".terminal", ".workflow", ".pkg", ".scpt", ".applescript", ".webloc", ".inetloc", ".desktop",
            ".appimage", ".run"));

    private static final String OS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);

    private Desktops() {
    }

    public static boolean isExecutable(String path) {
        int dot = path.lastIndexOf('.');
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        if (dot > slash && EXECUTABLE.contains(path.substring(dot).toLowerCase(Locale.ROOT))) {
            return true;
        }
        // Outside Windows a file without an extension that is marked executable opens in the terminal and
        // runs. With an extension it opens in the application for that extension, executable bit or not —
        // and on shares and FAT disks every file carries the bit, so asking then would only teach clicking Yes.
        if (dot <= slash && !OS.contains("win")) {
            try {
                java.nio.file.Path file = java.nio.file.Paths.get(path);
                return java.nio.file.Files.isRegularFile(file) && java.nio.file.Files.isExecutable(file);
            } catch (RuntimeException e) {
                return false;
            }
        }
        return false;
    }

    /** Opens the file in the application that belongs to it. */
    public static void open(File file) throws IOException {
        if (OS.startsWith("windows")) {
            // Desktop.open refuses some file types on Windows; the shell does not.
            new ProcessBuilder(Arrays.asList("rundll32", "url.dll,FileProtocolHandler", file.getAbsolutePath())).start();
            return;
        }
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            Desktop.getDesktop().open(file);
            return;
        }
        run(OS.contains("mac") ? Arrays.asList("open", file.getAbsolutePath()) : Arrays.asList("xdg-open", file.getAbsolutePath()));
    }

    /** Shows the file selected in its folder, or opens the folder where selecting is not possible. */
    public static void reveal(File file) throws IOException {
        if (OS.startsWith("windows")) {
            new ProcessBuilder(Arrays.asList("explorer.exe", "/select,", file.getAbsolutePath())).start();
            return;
        }
        if (OS.contains("mac")) {
            run(Arrays.asList("open", "-R", file.getAbsolutePath()));
            return;
        }
        File folder = file.isDirectory() ? file : file.getParentFile();
        if (folder != null) {
            open(folder);
        }
    }

    public static void browse(String address) throws IOException {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI.create(address));
        }
    }

    /**
     * Puts text on the clipboard. The original also kept the copy out of the Windows clipboard history;
     * the JDK cannot register those clipboard formats, so the help says so instead.
     *
     * @throws IllegalStateException when another application holds the clipboard
     */
    public static void copy(String text) {
        StringSelection selection = new StringSelection(text);
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(selection, selection);
    }

    private static void run(List<String> command) throws IOException {
        new ProcessBuilder(command).start();
    }
}
