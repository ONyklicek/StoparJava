package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads what text extraction needs out of an embedded TrueType program: the {@code cmap} table and
 * the glyph names of the {@code post} table. That is the last way to get text out of a font written
 * without a ToUnicode CMap, as some producers do: a CID font mapped from glyph ids back to
 * characters, or a symbolic simple font whose codes lead to named glyphs.
 */
final class TrueTypeCmap {

    /** More code points than this are not looked at in one font. */
    private static final int MAX_CODE_POINTS = 0x110000;

    /** The 258 glyph names every Macintosh TrueType font has without storing them. */
    private static final String[] MAC_GLYPH_NAMES = {
            ".notdef", ".null", "nonmarkingreturn", "space", "exclam", "quotedbl", "numbersign", "dollar",
            "percent", "ampersand", "quotesingle", "parenleft", "parenright", "asterisk", "plus", "comma",
            "hyphen", "period", "slash", "zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
            "nine", "colon", "semicolon", "less", "equal", "greater", "question", "at", "A", "B", "C", "D", "E",
            "F", "G", "H", "I", "J", "K", "L", "M", "N", "O", "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y",
            "Z", "bracketleft", "backslash", "bracketright", "asciicircum", "underscore", "grave", "a", "b", "c",
            "d", "e", "f", "g", "h", "i", "j", "k", "l", "m", "n", "o", "p", "q", "r", "s", "t", "u", "v", "w",
            "x", "y", "z", "braceleft", "bar", "braceright", "asciitilde", "Adieresis", "Aring", "Ccedilla",
            "Eacute", "Ntilde", "Odieresis", "Udieresis", "aacute", "agrave", "acircumflex", "adieresis", "atilde",
            "aring", "ccedilla", "eacute", "egrave", "ecircumflex", "edieresis", "iacute", "igrave", "icircumflex",
            "idieresis", "ntilde", "oacute", "ograve", "ocircumflex", "odieresis", "otilde", "uacute", "ugrave",
            "ucircumflex", "udieresis", "dagger", "degree", "cent", "sterling", "section", "bullet", "paragraph",
            "germandbls", "registered", "copyright", "trademark", "acute", "dieresis", "notequal", "AE", "Oslash",
            "infinity", "plusminus", "lessequal", "greaterequal", "yen", "mu", "partialdiff", "summation",
            "product", "pi", "integral", "ordfeminine", "ordmasculine", "Omega", "ae", "oslash", "questiondown",
            "exclamdown", "logicalnot", "radical", "florin", "approxequal", "Delta", "guillemotleft",
            "guillemotright", "ellipsis", "nonbreakingspace", "Agrave", "Atilde", "Otilde", "OE", "oe", "endash",
            "emdash", "quotedblleft", "quotedblright", "quoteleft", "quoteright", "divide", "lozenge", "ydieresis",
            "Ydieresis", "fraction", "currency", "guilsinglleft", "guilsinglright", "fi", "fl", "daggerdbl",
            "periodcentered", "quotesinglbase", "quotedblbase", "perthousand", "Acircumflex", "Ecircumflex",
            "Aacute", "Edieresis", "Egrave", "Iacute", "Icircumflex", "Idieresis", "Igrave", "Oacute",
            "Ocircumflex", "apple", "Ograve", "Uacute", "Ucircumflex", "Ugrave", "dotlessi", "circumflex", "tilde",
            "macron", "breve", "dotaccent", "ring", "cedilla", "hungarumlaut", "ogonek", "caron", "Lslash",
            "lslash", "Scaron", "scaron", "Zcaron", "zcaron", "brokenbar", "Eth", "eth", "Yacute", "yacute",
            "Thorn", "thorn", "minus", "multiply", "onesuperior", "twosuperior", "threesuperior", "onehalf",
            "onequarter", "threequarters", "franc", "Gbreve", "gbreve", "Idotaccent", "Scedilla", "scedilla",
            "Cacute", "cacute", "Ccaron", "ccaron", "dcroat"};

    private TrueTypeCmap() {
    }

    /** Receives code and glyph id pairs of a cmap subtable. */
    @FunctionalInterface
    private interface Mapping {
        void map(int code, int glyph);
    }

    /** Glyph id to text, or {@code null} when the font has no usable Unicode cmap. */
    static @Nullable Map<Integer, String> glyphToUnicode(byte[] font) {
        try {
            return unicodeByGlyph(font);
        } catch (IndexOutOfBoundsException e) {
            return null;
        }
    }

    /**
     * The text of each one-byte code of a symbolic simple font: the glyph the (3,0) or (1,0) cmap
     * selects, named by the post table or mapped by the Unicode cmap. An element is {@code null}
     * when the font has no glyph for the code, empty when the glyph has no known meaning.
     *
     * @return the texts, or {@code null} when the program has no cmap for one-byte codes
     */
    static @Nullable String @Nullable [] simpleFontTexts(byte[] font) {
        try {
            return codeTexts(font);
        } catch (IndexOutOfBoundsException e) {
            return null;
        }
    }

    private static @Nullable String @Nullable [] codeTexts(byte[] font) {
        int cmap = table(font, 0x636D6170L);
        if (cmap < 0) {
            return null;
        }
        Map<Integer, Integer> symbol = null;
        Map<Integer, Integer> mac = null;
        int subtables = u16(font, cmap + 2);
        for (int i = 0; i < subtables; i++) {
            int record = cmap + 4 + i * 8;
            int platform = u16(font, record);
            int encoding = u16(font, record + 2);
            int at = cmap + (int) u32(font, record + 4);
            if (platform == 3 && encoding == 0 && symbol == null) {
                symbol = new HashMap<>();
                read(font, at, symbol::put);
            } else if (platform == 1 && encoding == 0 && mac == null) {
                mac = new HashMap<>();
                read(font, at, mac::put);
            }
        }
        if (symbol == null && mac == null) {
            return null;
        }
        String[] names = glyphNames(font);
        Map<Integer, String> unicode = glyphToUnicode(font);
        @Nullable String[] texts = new String[256];
        for (int code = 0; code < 256; code++) {
            Integer glyph = null;
            if (symbol != null) {
                for (int base : new int[]{0, 0xF000, 0xF100, 0xF200}) {
                    glyph = symbol.get(base + code);
                    if (glyph != null) {
                        break;
                    }
                }
            }
            if (glyph == null && mac != null) {
                glyph = mac.get(code);
            }
            if (glyph == null || glyph == 0) {
                continue;
            }
            String text = null;
            if (names != null && glyph < names.length && names[glyph] != null) {
                text = GlyphList.unicode(names[glyph]);
            }
            if (text == null && unicode != null) {
                text = unicode.get(glyph);
            }
            texts[code] = text == null ? "" : text;
        }
        return texts;
    }

    private static @Nullable Map<Integer, String> unicodeByGlyph(byte[] font) {
        int cmap = table(font, 0x636D6170L);
        if (cmap < 0) {
            return null;
        }
        int subtables = u16(font, cmap + 2);
        int best = -1;
        int bestRank = 0;
        for (int i = 0; i < subtables; i++) {
            int record = cmap + 4 + i * 8;
            int platform = u16(font, record);
            int encoding = u16(font, record + 2);
            int rank;
            if (platform == 3 && encoding == 10) {
                rank = 4;
            } else if (platform == 0) {
                rank = 3;
            } else if (platform == 3 && encoding == 1) {
                rank = 2;
            } else {
                // the symbol subtable (3,0) maps to private-use codes, which are not text
                continue;
            }
            if (rank > bestRank) {
                bestRank = rank;
                best = cmap + (int) u32(font, record + 4);
            }
        }
        if (best < 0) {
            return null;
        }
        Map<Integer, String> result = new HashMap<>();
        read(font, best, (code, glyph) -> {
            // the first character for a glyph wins: the lowest code, usually the plain letter
            if (glyph != 0 && code >= 0x20 && (code < 0xD800 || code > 0xDFFF) && code <= 0x10FFFF
                    && !result.containsKey(glyph)) {
                result.put(glyph, new String(Character.toChars(code)));
            }
        });
        return result.isEmpty() ? null : result;
    }

    /** The glyph names of the post table (formats 1 and 2), or {@code null}. */
    private static @Nullable String @Nullable [] glyphNames(byte[] font) {
        int post = table(font, 0x706F7374L);
        if (post < 0) {
            return null;
        }
        long version = u32(font, post);
        if (version == 0x00010000L) {
            return MAC_GLYPH_NAMES.clone();
        }
        if (version != 0x00020000L) {
            return null;
        }
        int count = u16(font, post + 32);
        int[] indexes = new int[count];
        int custom = 0;
        for (int i = 0; i < count; i++) {
            indexes[i] = u16(font, post + 34 + i * 2);
            custom = Math.max(custom, indexes[i] - 257);
        }
        String[] strings = new String[custom];
        int at = post + 34 + count * 2;
        for (int i = 0; i < custom && at < font.length; i++) {
            int length = font[at] & 0xFF;
            strings[i] = new String(font, at + 1, Math.min(length, font.length - at - 1), StandardCharsets.ISO_8859_1);
            at += 1 + length;
        }
        @Nullable String[] names = new String[count];
        for (int i = 0; i < count; i++) {
            int index = indexes[i];
            names[i] = index < 258 ? MAC_GLYPH_NAMES[index] : strings[index - 258];
        }
        return names;
    }

    /** The offset of a table, or -1. */
    private static int table(byte[] font, long tag) {
        int directory = 0;
        if (font.length >= 16 && u32(font, 0) == 0x74746366L) {
            // a collection: the first font in it
            directory = (int) u32(font, 12);
        }
        int tables = u16(font, directory + 4);
        for (int i = 0; i < tables; i++) {
            int record = directory + 12 + i * 16;
            if (u32(font, record) == tag) {
                return (int) u32(font, record + 8);
            }
        }
        return -1;
    }

    private static void read(byte[] font, int table, Mapping mapping) {
        switch (u16(font, table)) {
            case 0:
                for (int c = 0; c < 256; c++) {
                    mapping.map(c, font[table + 6 + c] & 0xFF);
                }
                break;
            case 4:
                format4(font, table, mapping);
                break;
            case 6:
                int first = u16(font, table + 6);
                int count = u16(font, table + 8);
                for (int i = 0; i < count; i++) {
                    mapping.map(first + i, u16(font, table + 10 + i * 2));
                }
                break;
            case 12:
                format12(font, table, mapping);
                break;
            default:
                break;
        }
    }

    private static void format4(byte[] font, int table, Mapping mapping) {
        int segments = u16(font, table + 6) / 2;
        int ends = table + 14;
        int starts = ends + segments * 2 + 2;
        int deltas = starts + segments * 2;
        int rangeOffsets = deltas + segments * 2;
        for (int s = 0; s < segments; s++) {
            int end = u16(font, ends + s * 2);
            int start = u16(font, starts + s * 2);
            int delta = u16(font, deltas + s * 2);
            int rangeOffset = u16(font, rangeOffsets + s * 2);
            for (int c = start; c <= end && c != 0xFFFF; c++) {
                int glyph;
                if (rangeOffset == 0) {
                    glyph = (c + delta) & 0xFFFF;
                } else {
                    int at = rangeOffsets + s * 2 + rangeOffset + (c - start) * 2;
                    if (at + 1 >= font.length) {
                        break;
                    }
                    glyph = u16(font, at);
                    if (glyph != 0) {
                        glyph = (glyph + delta) & 0xFFFF;
                    }
                }
                if (glyph != 0) {
                    mapping.map(c, glyph);
                }
            }
        }
    }

    private static void format12(byte[] font, int table, Mapping mapping) {
        long groups = u32(font, table + 12);
        int total = 0;
        for (long g = 0; g < groups && total < MAX_CODE_POINTS; g++) {
            int group = table + 16 + (int) g * 12;
            long start = u32(font, group);
            long end = u32(font, group + 4);
            long glyph = u32(font, group + 8);
            for (long c = start; c <= end && c < MAX_CODE_POINTS && total < MAX_CODE_POINTS; c++, total++) {
                mapping.map((int) c, (int) (glyph + c - start));
            }
        }
    }

    private static int u16(byte[] data, int at) {
        return (data[at] & 0xFF) << 8 | data[at + 1] & 0xFF;
    }

    private static long u32(byte[] data, int at) {
        return (long) u16(data, at) << 16 | u16(data, at + 2);
    }
}
