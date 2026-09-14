package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.annotation.ThreadSafe;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Glyph names to Unicode, following the Adobe Glyph List specification: a table of known names
 * ({@code ccaron}, {@code afii10017}), the computed forms {@code uni010D} and {@code u1F600}, a
 * suffix after a dot ignored ({@code a.sc}) and ligatures joined with underscores ({@code f_f_i}).
 */
@ThreadSafe
final class GlyphList {

    private GlyphList() {
    }

    /** Loaded on first use, then shared and never modified. */
    private static final class Table {
        static final Map<String, String> NAMES = load();
    }

    /** The text of a glyph name, or {@code null} when the name means nothing known. */
    static @Nullable String unicode(String glyphName) {
        String name = glyphName;
        int dot = name.indexOf('.');
        if (dot == 0) {
            return null;
        }
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        if (name.indexOf('_') < 0) {
            return component(name);
        }
        StringBuilder sb = new StringBuilder();
        for (String part : name.split("_")) {
            String text = part.isEmpty() ? null : component(part);
            if (text != null) {
                sb.append(text);
            }
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    private static @Nullable String component(String name) {
        String known = Table.NAMES.get(name);
        if (known != null) {
            return known;
        }
        if (name.startsWith("uni") && name.length() >= 7 && (name.length() - 3) % 4 == 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 3; i < name.length(); i += 4) {
                int value = hex(name, i, i + 4);
                if (value < 0 || (value >= 0xD800 && value <= 0xDFFF)) {
                    return null;
                }
                sb.append((char) value);
            }
            return sb.toString();
        }
        if (name.startsWith("u") && name.length() >= 5 && name.length() <= 7) {
            int value = hex(name, 1, name.length());
            if (value >= 0 && value <= 0x10FFFF && (value < 0xD800 || value > 0xDFFF)) {
                return new String(Character.toChars(value));
            }
        }
        return null;
    }

    private static int hex(String text, int from, int to) {
        int value = 0;
        for (int i = from; i < to; i++) {
            int digit = Lexer.hexValue(text.charAt(i));
            if (digit < 0) {
                return -1;
            }
            value = value * 16 + digit;
        }
        return value;
    }

    private static Map<String, String> load() {
        Map<String, String> names = new HashMap<>(2048);
        InputStream in = GlyphList.class.getResourceAsStream("glyphlist.txt");
        if (in == null) {
            throw new IllegalStateException("glyphlist.txt is missing from the reader's jar");
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                int semicolon = line.indexOf(';');
                if (semicolon <= 0) {
                    continue;
                }
                int value = hex(line, semicolon + 1, line.length());
                if (value >= 0) {
                    names.put(line.substring(0, semicolon), new String(Character.toChars(value)));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return names;
    }
}
