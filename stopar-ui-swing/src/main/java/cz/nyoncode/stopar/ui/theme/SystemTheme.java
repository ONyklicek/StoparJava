package cz.nyoncode.stopar.ui.theme;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Whether the operating system is set to dark. The JDK does not say, so the setting is read where it
 * lives: the registry on Windows, the global defaults on macOS, the GTK theme name elsewhere.
 */
final class SystemTheme {

    private SystemTheme() {
    }

    static boolean isDark() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.startsWith("windows")) {
                String out = run(Arrays.asList("reg", "query",
                        "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "/v", "AppsUseLightTheme"));
                // "AppsUseLightTheme    REG_DWORD    0x0" means dark
                return out.contains("AppsUseLightTheme") && out.trim().endsWith("0x0");
            }
            if (os.contains("mac")) {
                return run(Arrays.asList("defaults", "read", "-g", "AppleInterfaceStyle")).trim().equalsIgnoreCase("Dark");
            }
            String gtk = System.getenv("GTK_THEME");
            return gtk != null && gtk.toLowerCase(Locale.ROOT).contains("dark");
        } catch (IOException | RuntimeException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static String run(List<String> command) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        StringBuilder out = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), Charset.defaultCharset()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                out.append(line).append('\n');
            }
        }
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroy();
            return "";
        }
        return out.toString();
    }
}
