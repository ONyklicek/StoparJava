package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds a {@link PdfFont} from a font dictionary. The text of a code is taken, in this order,
 * from the ToUnicode CMap, from the encoding with its differences and the glyph list, and — for a
 * simple font — from WinAnsi as the last resort. A CID font without ToUnicode gets its text from
 * the cmap of its embedded TrueType program when it has one, and none otherwise.
 */
final class FontLoader {

    private static final Pattern BUILTIN_ENCODING = Pattern.compile("dup\\s+(\\d+)\\s*/([^\\s/\\[\\]{}()<>]+)\\s+put");

    /** Width entries beyond this are ignored; a CID font has at most 65536 glyphs. */
    private static final int MAX_WIDTHS = 1 << 17;

    private FontLoader() {
    }

    /** A font for a Tf that names nothing usable: WinAnsi text with Helvetica widths. */
    static PdfFont fallback() {
        String[] texts = new String[256];
        double[] widths = new double[256];
        for (int c = 0; c < 256; c++) {
            String text = Encodings.WIN_ANSI[c];
            texts[c] = text == null ? "" : text;
            widths[c] = StandardWidths.width(null, text) / 1000;
        }
        return new SimpleFont(texts, widths, 1);
    }

    static PdfFont load(PdfDict font, PdfFile file) {
        if ("Type0".equals(font.name("Subtype", file))) {
            return composite(font, file);
        }
        return simple(font, file);
    }

    // ---------------------------------------------------------------- simple fonts

    private static PdfFont simple(PdfDict font, PdfFile file) {
        String baseFont = baseFont(font, file);
        boolean type3 = "Type3".equals(font.name("Subtype", file));
        PdfDict descriptor = font.dict("FontDescriptor", file);
        CMap toUnicode = toUnicode(font, file);
        boolean symbol = baseFont.startsWith("Symbol");
        boolean dingbats = baseFont.contains("Dingbats");

        Object encoding = font.resolved("Encoding", file);
        PdfDict encodingDict = encoding instanceof PdfDict ? (PdfDict) encoding : null;
        String encodingName = encodingDict != null ? encodingDict.name("BaseEncoding", file) : PdfObjects.name(encoding);
        @Nullable String[] base = Encodings.byName(encodingName);
        if (base == null) {
            if (symbol) {
                base = Encodings.SYMBOL;
            } else if (dingbats) {
                base = new String[256];
            } else {
                @Nullable String[] builtin = type1Builtin(descriptor, file);
                base = builtin != null ? builtin : Encodings.WIN_ANSI;
            }
        }
        @Nullable String[] table = base.clone();
        if (encodingDict != null) {
            applyDifferences(encodingDict.array("Differences", file), table, file);
        }
        @Nullable String[] lastResort = symbol || dingbats ? new String[256] : Encodings.WIN_ANSI;
        // a TrueType font without an encoding selects glyphs by code through its own cmap
        @Nullable String[] program = encoding == null && "TrueType".equals(font.name("Subtype", file))
                ? trueTypeCodes(descriptor, file) : null;

        String[] texts = new String[256];
        for (int c = 0; c < 256; c++) {
            String text = null;
            if (toUnicode != null) {
                text = toUnicode.unicode(1, c);
                if (text == null && !toUnicode.hasCodespace()) {
                    text = toUnicode.unicode(2, c);
                }
                if (text != null && !PdfFont.usable(text)) {
                    text = null;
                }
            }
            if (text == null && program != null) {
                text = program[c];
            }
            if (text == null) {
                text = table[c];
            }
            if (text == null) {
                text = lastResort[c];
            }
            texts[c] = text == null ? "" : text;
        }

        double[] matrix = type3 ? fontMatrix(font, file) : null;
        double scale = matrix != null ? matrix[0] : 0.001;
        double sizeScale = matrix != null && matrix[3] != 0 ? Math.abs(matrix[3]) * 1000 : 1;
        double[] widths = new double[256];
        PdfArray widthArray = font.array("Widths", file);
        int firstChar = (int) font.integer("FirstChar", file, 0);
        double missing = descriptor == null ? 0 : descriptor.number("MissingWidth", file, 0);
        for (int c = 0; c < 256; c++) {
            int index = c - firstChar;
            if (widthArray != null && index >= 0 && index < widthArray.size()) {
                widths[c] = widthArray.number(index, file, missing) * scale;
            } else if (type3) {
                widths[c] = 0;
            } else if (widthArray != null && missing > 0) {
                widths[c] = missing * scale;
            } else {
                String text = texts[c].isEmpty() ? Encodings.WIN_ANSI[c] : texts[c];
                widths[c] = StandardWidths.width(baseFont, text) * scale;
            }
        }
        return new SimpleFont(texts, widths, sizeScale);
    }

    private static @Nullable String @Nullable [] trueTypeCodes(@Nullable PdfDict descriptor, PdfFile file) {
        PdfStream program = descriptor == null ? null : descriptor.stream("FontFile2", file);
        byte[] data = program == null ? null : file.decoded(program);
        return data == null ? null : TrueTypeCmap.simpleFontTexts(data);
    }

    private static void applyDifferences(@Nullable PdfArray differences, @Nullable String[] table, Resolver resolver) {
        if (differences == null) {
            return;
        }
        int code = -1;
        for (int i = 0; i < differences.size(); i++) {
            Object item = differences.resolved(i, resolver);
            if (item instanceof Number) {
                code = ((Number) item).intValue();
            } else if (item instanceof PdfName && code >= 0 && code < 256) {
                String text = GlyphList.unicode(((PdfName) item).value);
                // a name the glyph list does not know stays unknown instead of falling back to garbage
                table[code] = text == null ? "" : text;
                code++;
            }
        }
    }

    /**
     * The encoding written into an embedded font program: {@code dup 65 /A put} in a Type 1 program,
     * the encoding table of a CFF one.
     */
    private static @Nullable String @Nullable [] type1Builtin(@Nullable PdfDict descriptor, PdfFile file) {
        PdfStream compact = descriptor == null ? null : descriptor.stream("FontFile3", file);
        if (compact != null) {
            byte[] data = file.decoded(compact);
            String[] names = data == null ? null : CffEncoding.glyphNames(data);
            if (names == null) {
                return null;
            }
            @Nullable String[] table = new String[256];
            for (int code = 0; code < 256; code++) {
                if (names[code] != null) {
                    String text = GlyphList.unicode(names[code]);
                    table[code] = text == null ? "" : text;
                }
            }
            return table;
        }
        PdfStream program = descriptor == null ? null : descriptor.stream("FontFile", file);
        if (program == null) {
            return null;
        }
        byte[] data = file.decoded(program);
        if (data == null) {
            return null;
        }
        long clear = program.dict.integer("Length1", file, data.length);
        int length = (int) Math.max(0, Math.min(Math.min(clear, data.length), 256 * 1024));
        String header = new String(data, 0, length, StandardCharsets.ISO_8859_1);
        int encodingAt = header.indexOf("/Encoding");
        if (encodingAt < 0) {
            return null;
        }
        if (header.startsWith("StandardEncoding", skipSpaces(header, encodingAt + 9))) {
            return Encodings.STANDARD;
        }
        @Nullable String[] table = new String[256];
        Matcher matcher = BUILTIN_ENCODING.matcher(header);
        matcher.region(encodingAt, header.length());
        boolean any = false;
        while (matcher.find()) {
            int code;
            try {
                code = Integer.parseInt(matcher.group(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (code < 256) {
                String text = GlyphList.unicode(matcher.group(2));
                table[code] = text == null ? "" : text;
                any = true;
            }
        }
        return any ? table : null;
    }

    private static int skipSpaces(String text, int from) {
        int i = from;
        while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
            i++;
        }
        return i;
    }

    private static double[] fontMatrix(PdfDict font, Resolver resolver) {
        double[] matrix = {0.001, 0, 0, 0.001, 0, 0};
        PdfArray array = font.array("FontMatrix", resolver);
        if (array != null && array.size() == 6) {
            for (int i = 0; i < 6; i++) {
                matrix[i] = array.number(i, resolver, matrix[i]);
            }
        }
        return matrix;
    }

    // ---------------------------------------------------------------- composite fonts

    private static PdfFont composite(PdfDict font, PdfFile file) {
        PdfArray descendants = font.array("DescendantFonts", file);
        PdfDict cidFont = descendants == null ? null : PdfObjects.dict(descendants.resolved(0, file));
        CMap toUnicode = toUnicode(font, file);

        Object encoding = font.resolved("Encoding", file);
        CompositeFont.Kind kind;
        CMap encodingMap = null;
        boolean vertical = false;
        if (encoding instanceof PdfStream) {
            PdfStream stream = (PdfStream) encoding;
            byte[] data = file.decoded(stream);
            encodingMap = data == null ? null : CMap.parse(data);
            String parent = stream.dict.name("UseCMap", file);
            if (encodingMap != null && encodingMap.hasCodespace()) {
                kind = CompositeFont.Kind.EMBEDDED;
                vertical = encodingMap.isVertical();
            } else {
                kind = predefined(parent);
                vertical = parent != null && parent.endsWith("-V");
            }
        } else {
            String name = PdfObjects.name(encoding);
            kind = name == null ? CompositeFont.Kind.IDENTITY : predefined(name);
            vertical = name != null && name.endsWith("-V");
        }

        double defaultWidth = 1000;
        Map<Integer, Double> widths = Collections.emptyMap();
        double defaultVertical = -1000;
        Map<Integer, Double> verticals = Collections.emptyMap();
        byte[] cidToGid = null;
        Map<Integer, String> glyphText = null;
        if (cidFont != null) {
            defaultWidth = cidFont.number("DW", file, 1000);
            widths = widths(cidFont.array("W", file), file, 1);
            PdfArray dw2 = cidFont.array("DW2", file);
            if (dw2 != null && dw2.size() >= 2) {
                defaultVertical = dw2.number(1, file, -1000);
            }
            if (vertical) {
                verticals = widths(cidFont.array("W2", file), file, 3);
            }
            PdfStream gidMap = cidFont.stream("CIDToGIDMap", file);
            if (gidMap != null) {
                cidToGid = file.decoded(gidMap);
            }
            if (toUnicode == null || !toUnicode.hasUnicode()) {
                glyphText = embeddedTrueType(cidFont, file);
            }
        }
        return new CompositeFont(kind, encodingMap, toUnicode, vertical, defaultWidth, widths, defaultVertical,
                verticals, cidToGid, glyphText);
    }

    private static CompositeFont.Kind predefined(@Nullable String name) {
        if (name == null || name.startsWith("Identity")) {
            return CompositeFont.Kind.IDENTITY;
        }
        if (name.contains("-UCS2-") || name.contains("-UTF16-")) {
            return CompositeFont.Kind.UNICODE;
        }
        return CompositeFont.Kind.UNKNOWN;
    }

    /**
     * Parses {@code /W} (entries of one number per CID) or {@code /W2} (three numbers per CID, of
     * which the first, the vertical displacement, is kept).
     */
    private static Map<Integer, Double> widths(@Nullable PdfArray array, Resolver resolver, int group) {
        if (array == null) {
            return Collections.emptyMap();
        }
        Map<Integer, Double> result = new HashMap<>();
        int i = 0;
        while (i < array.size() && result.size() < MAX_WIDTHS) {
            Object first = array.resolved(i, resolver);
            Object second = array.resolved(i + 1, resolver);
            if (!(first instanceof Number)) {
                i++;
                continue;
            }
            int cid = ((Number) first).intValue();
            if (second instanceof PdfArray) {
                PdfArray values = (PdfArray) second;
                for (int k = 0; k + group - 1 < values.size() && result.size() < MAX_WIDTHS; k += group) {
                    result.put(cid + k / group, values.number(k, resolver, 0));
                }
                i += 2;
            } else if (second instanceof Number) {
                Object value = array.resolved(i + 2, resolver);
                int last = ((Number) second).intValue();
                double width = PdfObjects.number(value, 0);
                for (int c = Math.max(0, cid); c <= last && result.size() < MAX_WIDTHS; c++) {
                    result.put(c, width);
                }
                i += 2 + group;
            } else {
                break;
            }
        }
        return result;
    }

    private static @Nullable Map<Integer, String> embeddedTrueType(PdfDict cidFont, PdfFile file) {
        PdfDict descriptor = cidFont.dict("FontDescriptor", file);
        PdfStream program = descriptor == null ? null : descriptor.stream("FontFile2", file);
        if (program == null) {
            return null;
        }
        byte[] data = file.decoded(program);
        return data == null ? null : TrueTypeCmap.glyphToUnicode(data);
    }

    // ---------------------------------------------------------------- shared

    private static @Nullable CMap toUnicode(PdfDict font, PdfFile file) {
        PdfStream stream = font.stream("ToUnicode", file);
        if (stream == null) {
            return null;
        }
        byte[] data = file.decoded(stream);
        return data == null ? null : CMap.parse(data);
    }

    /** BaseFont without the subset tag: {@code ABCDEF+Arial} is {@code Arial}. */
    private static String baseFont(PdfDict font, Resolver resolver) {
        String name = font.name("BaseFont", resolver);
        if (name == null) {
            return "";
        }
        int plus = name.indexOf('+');
        return plus == 6 ? name.substring(7) : name;
    }
}
