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
        String extension = launcherExtension(path);
        if (EXECUTABLE.contains(extension)) {
            return true;
        }
        // Outside Windows a file marked executable whose extension no document application claims opens
        // in the terminal and runs. A known document type opens in its application, executable bit or
        // not — and on shares and FAT disks every file carries the bit, so asking then would only teach
        // clicking Yes.
        if (!OS.contains("win") && !DOCUMENTS.contains(extension)) {
            try {
                java.nio.file.Path file = java.nio.file.Paths.get(path);
                return java.nio.file.Files.isRegularFile(file) && java.nio.file.Files.isExecutable(file);
            } catch (RuntimeException e) {
                return false;
            }
        }
        return false;
    }

    /**
     * The extension as the system's launcher reads it, lower case with its dot, or empty. Windows drops
     * trailing dots and spaces, so {@code faktura.exe.} runs as an .exe; and a name that is only an
     * extension, such as {@code .bat}, is taken by Windows for a batch file and run.
     */
    static String launcherExtension(String path) {
        int slash = Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\'));
        String name = path.substring(slash + 1);
        int end = name.length();
        while (end > 0 && (name.charAt(end - 1) == '.' || name.charAt(end - 1) == ' ')) {
            end--;
        }
        name = name.substring(0, end);
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot).toLowerCase(Locale.ROOT) : "";
    }

    /** Types every system opens in an application of their own; an executable bit on them changes nothing. */
    private static final Set<String> DOCUMENTS = new HashSet<>(Arrays.asList(
            ".txt", ".log", ".csv", ".tsv", ".md", ".json", ".xml", ".html", ".htm", ".pdf", ".rtf", ".odt", ".ods",
            ".odp", ".doc", ".docx", ".docm", ".dot", ".dotx", ".xls", ".xlsx", ".xlsm", ".xlsb", ".ppt", ".pptx",
            ".pps", ".ppsx", ".msg", ".eml", ".zip", ".7z", ".rar", ".gz", ".tar", ".jpg", ".jpeg", ".png", ".gif",
            ".bmp", ".tif", ".tiff", ".heic", ".webp", ".svg", ".mp3", ".wav", ".m4a", ".mp4", ".mov", ".avi",
            ".mkv", ".dwg", ".dxf", ".config", ".ini", ".yml", ".yaml", ".properties"));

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
