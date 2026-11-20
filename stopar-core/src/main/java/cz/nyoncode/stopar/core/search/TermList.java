package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.util.Charsets;
import cz.nyoncode.stopar.core.util.FileNames;
import cz.nyoncode.stopar.core.util.Texts;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * A list of things to look for, read from a text file or a spreadsheet saved as CSV: a hundred file
 * names somebody was sent, a column of contract numbers. One term per line; from a CSV the first
 * column. Blank lines and repeats are left out, the order is kept.
 */
public final class TermList {

    /** More than anybody types in by hand; a file with more is most likely the wrong file. */
    public static final int MAX_TERMS = 5000;

    /** A first CSV row with one of these in the first column is a header, not a term. */
    private static final Set<String> HEADERS = new HashSet<>(Arrays.asList(
            "název", "nazev", "název souboru", "nazev souboru", "soubor", "jméno", "jmeno", "name", "file",
            "filename", "file name", "výraz", "vyraz", "hledat", "hledaný výraz", "term"));

    private TermList() {
    }

    /**
     * Reads the file. A {@code .csv} gives its first column, anything else its lines.
     *
     * @throws IOException when the file cannot be read
     */
    public static List<String> read(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        String text = decode(bytes);
        Path name = file.getFileName();
        boolean csv = name != null && ".csv".equals(FileNames.lowerExtension(name.toString()));
        return parse(text, csv);
    }

    /** The terms in a text already read. */
    public static List<String> parse(String text, boolean csv) {
        Set<String> seen = new HashSet<>();
        Set<String> terms = new LinkedHashSet<>();
        String[] lines = text.split("\r\n|\r|\n");
        char separator = csv ? separatorOf(lines) : 0;
        boolean first = true;
        for (String line : lines) {
            String term = Texts.trim(csv ? firstField(line, separator) : line);
            boolean header = first && csv && HEADERS.contains(term.toLowerCase(Locale.ROOT));
            first = false;
            if (term.isEmpty() || header) {
                continue;
            }
            if (seen.add(term.toLowerCase(Locale.ROOT))) {
                terms.add(term);
                if (terms.size() >= MAX_TERMS) {
                    break;
                }
            }
        }
        return new ArrayList<>(terms);
    }

    /** UTF-8 with or without a mark, UTF-16 with a mark, otherwise the Czech Windows code page. */
    static String decode(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charsets.ANSI);
        }
    }

    /** Excel in Czech saves with semicolons, elsewhere with commas; a tab when it was pasted. */
    private static char separatorOf(String[] lines) {
        for (String line : lines) {
            if (line.indexOf(';') >= 0) {
                return ';';
            }
            if (line.indexOf('\t') >= 0) {
                return '\t';
            }
            if (line.indexOf(',') >= 0) {
                return ',';
            }
        }
        return ';';
    }

    /** The first field of a CSV line, quotes taken off: {@code "Novák, s.r.o.";12} gives {@code Novák, s.r.o.}. */
    static String firstField(String line, char separator) {
        String trimmed = Texts.trim(line);
        if (!trimmed.startsWith("\"")) {
            int end = trimmed.indexOf(separator);
            return end < 0 ? trimmed : trimmed.substring(0, end);
        }
        StringBuilder field = new StringBuilder();
        for (int i = 1; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '"') {
                if (i + 1 < trimmed.length() && trimmed.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else {
                    break;
                }
            } else {
                field.append(c);
            }
        }
        return field.toString();
    }
}
