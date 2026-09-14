package cz.nyoncode.stopar.core.update;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * What the administrator of the machine has decided, which beats what the settings file says. There
 * is exactly one such decision: where — and whether — Stopař asks about a newer version.
 *
 * <p>It lives in the registry because that is how every other policy on Windows is delivered: one
 * value, rolled out once for the whole machine by GPO or Intune, in a key ordinary users cannot write
 * to. The JDK has no registry API, so the value is read with {@code reg.exe}, which every Windows has.
 */
public final class Policy {

    /** {@code HKEY_LOCAL_MACHINE\SOFTWARE\Policies\nyoncode\Stopar}; not subject to 32/64-bit redirection. */
    public static final String KEY = "HKLM\\SOFTWARE\\Policies\\nyoncode\\Stopar";

    /** The name of the value; a string ({@code REG_SZ}). */
    public static final String UPDATE_URL_VALUE = "UpdateUrl";

    private Policy() {
    }

    /** The address the administrator prescribed, or null when there is none (or this is not Windows). */
    public static @Nullable String updateUrl() {
        return updateUrlIn(KEY);
    }

    /**
     * Which address to ask: the prescribed one when there is one, otherwise whatever the settings say.
     * A value that is there but is not an address means the check is off — the update check turns
     * down anything that is not an absolute https address, so that needs no special case.
     */
    public static String addressOr(String configured) {
        String prescribed = updateUrl();
        return prescribed != null ? prescribed : configured;
    }

    /** The key is a parameter so a test can read from somewhere it is allowed to write (HKCU). */
    public static @Nullable String updateUrlIn(String key) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            return null;
        }
        try {
            Process process = new ProcessBuilder("reg", "query", key, "/v", UPDATE_URL_VALUE)
                    .redirectErrorStream(true)
                    .start();
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(),
                    Charset.defaultCharset()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                }
            }
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroy();
                return null;
            }
            return process.exitValue() == 0 ? parse(lines) : null;
        } catch (IOException | RuntimeException e) {
            // A key that cannot be read is a machine that has not been told anything.
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * Picks the value out of what {@code reg query} prints: {@code    UpdateUrl    REG_SZ    https://…}.
     * A number where an address belongs is somebody's mistake, and guessing what they meant by it is
     * worse than behaving as though they had set nothing.
     */
    static @Nullable String parse(List<String> lines) {
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.regionMatches(true, 0, UPDATE_URL_VALUE, 0, UPDATE_URL_VALUE.length())) {
                continue;
            }
            String rest = trimmed.substring(UPDATE_URL_VALUE.length());
            if (rest.isEmpty() || !Character.isWhitespace(rest.charAt(0))) {
                continue;
            }
            rest = rest.trim();
            if (rest.startsWith("REG_SZ") || rest.startsWith("REG_EXPAND_SZ")) {
                int type = rest.startsWith("REG_SZ") ? "REG_SZ".length() : "REG_EXPAND_SZ".length();
                String value = rest.substring(type);
                return value.trim();
            }
            return null;
        }
        return null;
    }
}
