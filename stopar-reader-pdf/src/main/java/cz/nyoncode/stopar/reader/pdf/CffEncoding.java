package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;

import java.nio.charset.StandardCharsets;

/**
 * The built-in encoding of a CFF (Type 1C) font program: which glyph name each one-byte code
 * selects. Ghostscript writes simple fonts without /Encoding and relies on it, ligatures and dashes
 * included.
 */
final class CffEncoding {

    /** The standard strings of the CFF specification, by string id. */
    private static final String[] STANDARD_STRINGS = {
            ".notdef", "space", "exclam", "quotedbl", "numbersign", "dollar", "percent", "ampersand", "quoteright",
            "parenleft", "parenright", "asterisk", "plus", "comma", "hyphen", "period", "slash", "zero", "one",
            "two", "three", "four", "five", "six", "seven", "eight", "nine", "colon", "semicolon", "less", "equal",
            "greater", "question", "at", "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M", "N", "O",
            "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y", "Z", "bracketleft", "backslash", "bracketright",
            "asciicircum", "underscore", "quoteleft", "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l",
            "m", "n", "o", "p", "q", "r", "s", "t", "u", "v", "w", "x", "y", "z", "braceleft", "bar", "braceright",
            "asciitilde", "exclamdown", "cent", "sterling", "fraction", "yen", "florin", "section", "currency",
            "quotesingle", "quotedblleft", "guillemotleft", "guilsinglleft", "guilsinglright", "fi", "fl",
            "endash", "dagger", "daggerdbl", "periodcentered", "paragraph", "bullet", "quotesinglbase",
            "quotedblbase", "quotedblright", "guillemotright", "ellipsis", "perthousand", "questiondown", "grave",
            "acute", "circumflex", "tilde", "macron", "breve", "dotaccent", "dieresis", "ring", "cedilla",
            "hungarumlaut", "ogonek", "caron", "emdash", "AE", "ordfeminine", "Lslash", "Oslash", "OE",
            "ordmasculine", "ae", "dotlessi", "lslash", "oslash", "oe", "germandbls", "onesuperior", "logicalnot",
            "mu", "trademark", "Eth", "onehalf", "plusminus", "Thorn", "onequarter", "divide", "brokenbar",
            "degree", "thorn", "threequarters", "twosuperior", "registered", "minus", "eth", "multiply",
            "threesuperior", "copyright", "Aacute", "Acircumflex", "Adieresis", "Agrave", "Aring", "Atilde",
            "Ccedilla", "Eacute", "Ecircumflex", "Edieresis", "Egrave", "Iacute", "Icircumflex", "Idieresis",
            "Igrave", "Ntilde", "Oacute", "Ocircumflex", "Odieresis", "Ograve", "Otilde", "Scaron", "Uacute",
            "Ucircumflex", "Udieresis", "Ugrave", "Yacute", "Ydieresis", "Zcaron", "aacute", "acircumflex",
            "adieresis", "agrave", "aring", "atilde", "ccedilla", "eacute", "ecircumflex", "edieresis", "egrave",
            "iacute", "icircumflex", "idieresis", "igrave", "ntilde", "oacute", "ocircumflex", "odieresis",
            "ograve", "otilde", "scaron", "uacute", "ucircumflex", "udieresis", "ugrave", "yacute", "ydieresis",
            "zcaron", "exclamsmall", "Hungarumlautsmall", "dollaroldstyle", "dollarsuperior", "ampersandsmall",
            "Acutesmall", "parenleftsuperior", "parenrightsuperior", "twodotenleader", "onedotenleader",
            "zerooldstyle", "oneoldstyle", "twooldstyle", "threeoldstyle", "fouroldstyle", "fiveoldstyle",
            "sixoldstyle", "sevenoldstyle", "eightoldstyle", "nineoldstyle", "commasuperior",
            "threequartersemdash", "periodsuperior", "questionsmall", "asuperior", "bsuperior", "centsuperior",
            "dsuperior", "esuperior", "isuperior", "lsuperior", "msuperior", "nsuperior", "osuperior", "rsuperior",
            "ssuperior", "tsuperior", "ff", "ffi", "ffl", "parenleftinferior", "parenrightinferior",
            "Circumflexsmall", "hyphensuperior", "Gravesmall", "Asmall", "Bsmall", "Csmall", "Dsmall", "Esmall",
            "Fsmall", "Gsmall", "Hsmall", "Ismall", "Jsmall", "Ksmall", "Lsmall", "Msmall", "Nsmall", "Osmall",
            "Psmall", "Qsmall", "Rsmall", "Ssmall", "Tsmall", "Usmall", "Vsmall", "Wsmall", "Xsmall", "Ysmall",
            "Zsmall", "colonmonetary", "onefitted", "rupiah", "Tildesmall", "exclamdownsmall", "centoldstyle",
            "Lslashsmall", "Scaronsmall", "Zcaronsmall", "Dieresissmall", "Brevesmall", "Caronsmall",
            "Dotaccentsmall", "Macronsmall", "figuredash", "hypheninferior", "Ogoneksmall", "Ringsmall",
            "Cedillasmall", "questiondownsmall", "oneeighth", "threeeighths", "fiveeighths", "seveneighths",
            "onethird", "twothirds", "zerosuperior", "foursuperior", "fivesuperior", "sixsuperior",
            "sevensuperior", "eightsuperior", "ninesuperior", "zeroinferior", "oneinferior", "twoinferior",
            "threeinferior", "fourinferior", "fiveinferior", "sixinferior", "seveninferior", "eightinferior",
            "nineinferior", "centinferior", "dollarinferior", "periodinferior", "commainferior", "Agravesmall",
            "Aacutesmall", "Acircumflexsmall", "Atildesmall", "Adieresissmall", "Aringsmall", "AEsmall",
            "Ccedillasmall", "Egravesmall", "Eacutesmall", "Ecircumflexsmall", "Edieresissmall", "Igravesmall",
            "Iacutesmall", "Icircumflexsmall", "Idieresissmall", "Ethsmall", "Ntildesmall", "Ogravesmall",
            "Oacutesmall", "Ocircumflexsmall", "Otildesmall", "Odieresissmall", "OEsmall", "Oslashsmall",
            "Ugravesmall", "Uacutesmall", "Ucircumflexsmall", "Udieresissmall", "Yacutesmall", "Thornsmall",
            "Ydieresissmall", "001.000", "001.001", "001.002", "001.003", "Black", "Bold", "Book", "Light",
            "Medium", "Regular", "Roman", "Semibold"};

    private CffEncoding() {
    }

    /**
     * The glyph name of each code, or {@code null} when the program uses the standard or expert
     * encoding, is a CID font, or cannot be read.
     */
    static @Nullable String @Nullable [] glyphNames(byte[] cff) {
        try {
            return read(cff);
        } catch (IndexOutOfBoundsException e) {
            return null;
        }
    }

    private static @Nullable String @Nullable [] read(byte[] cff) {
        int pos = cff[2] & 0xFF;
        int[] names = index(cff, pos);
        int[] topDicts = index(cff, names[names.length - 1]);
        int[] strings = index(cff, topDicts[topDicts.length - 1]);
        if (topDicts.length < 3) {
            return null;
        }
        long charsetOffset = 0;
        long encodingOffset = 0;
        long charStringsOffset = -1;
        double[] operands = new double[48];
        int count = 0;
        int p = topDicts[1];
        int end = topDicts[2];
        while (p < end) {
            int b0 = cff[p] & 0xFF;
            if (b0 <= 21) {
                int operator = b0;
                p++;
                if (b0 == 12) {
                    operator = 1200 + (cff[p++] & 0xFF);
                }
                if (operator == 1230) {
                    // ROS: a CID-keyed font has no encoding of codes to names
                    return null;
                }
                if (count > 0) {
                    if (operator == 15) {
                        charsetOffset = (long) operands[count - 1];
                    } else if (operator == 16) {
                        encodingOffset = (long) operands[count - 1];
                    } else if (operator == 17) {
                        charStringsOffset = (long) operands[count - 1];
                    }
                }
                count = 0;
                continue;
            }
            double value;
            if (b0 == 28) {
                value = (short) ((cff[p + 1] & 0xFF) << 8 | cff[p + 2] & 0xFF);
                p += 3;
            } else if (b0 == 29) {
                value = (cff[p + 1] & 0xFF) << 24 | (cff[p + 2] & 0xFF) << 16 | (cff[p + 3] & 0xFF) << 8 | cff[p + 4] & 0xFF;
                p += 5;
            } else if (b0 == 30) {
                p++;
                // a real number in nibbles; its value never matters for the offsets read here
                while (p < end && (cff[p] & 0x0F) != 0x0F && (cff[p] & 0xF0) != 0xF0) {
                    p++;
                }
                p++;
                value = 0;
            } else if (b0 >= 32 && b0 <= 246) {
                value = b0 - 139;
                p++;
            } else if (b0 >= 247 && b0 <= 250) {
                value = (b0 - 247) * 256 + (cff[p + 1] & 0xFF) + 108;
                p += 2;
            } else if (b0 >= 251 && b0 <= 254) {
                value = -(b0 - 251) * 256 - (cff[p + 1] & 0xFF) - 108;
                p += 2;
            } else {
                p++;
                continue;
            }
            if (count < operands.length) {
                operands[count++] = value;
            }
        }
        if (encodingOffset <= 1 || charStringsOffset <= 0) {
            // the standard or the expert encoding: the base encoding tables cover those
            return null;
        }
        int glyphs = index(cff, (int) charStringsOffset).length - 2;
        String[] glyphNames = new String[Math.max(0, glyphs)];
        for (int gid = 0; gid < glyphNames.length; gid++) {
            glyphNames[gid] = gid == 0 ? ".notdef" : null;
        }
        if (charsetOffset == 0) {
            for (int gid = 1; gid < glyphNames.length && gid < 229; gid++) {
                glyphNames[gid] = STANDARD_STRINGS[gid];
            }
        } else if (charsetOffset > 2) {
            int c = (int) charsetOffset;
            int format = cff[c++] & 0xFF;
            int gid = 1;
            while (gid < glyphNames.length) {
                int sid = (cff[c] & 0xFF) << 8 | cff[c + 1] & 0xFF;
                c += 2;
                if (format == 0) {
                    glyphNames[gid++] = string(cff, strings, sid);
                    continue;
                }
                int left;
                if (format == 1) {
                    left = cff[c++] & 0xFF;
                } else {
                    left = (cff[c] & 0xFF) << 8 | cff[c + 1] & 0xFF;
                    c += 2;
                }
                for (int k = 0; k <= left && gid < glyphNames.length; k++) {
                    glyphNames[gid++] = string(cff, strings, sid + k);
                }
            }
        }

        @Nullable String[] byCode = new String[256];
        int e = (int) encodingOffset;
        int format = cff[e++] & 0xFF;
        if ((format & 0x7F) == 0) {
            int codes = cff[e++] & 0xFF;
            for (int i = 0; i < codes; i++) {
                int code = cff[e++] & 0xFF;
                if (i + 1 < glyphNames.length) {
                    byCode[code] = glyphNames[i + 1];
                }
            }
        } else if ((format & 0x7F) == 1) {
            int ranges = cff[e++] & 0xFF;
            int gid = 1;
            for (int i = 0; i < ranges; i++) {
                int first = cff[e++] & 0xFF;
                int left = cff[e++] & 0xFF;
                for (int k = 0; k <= left && first + k < 256; k++, gid++) {
                    if (gid < glyphNames.length) {
                        byCode[first + k] = glyphNames[gid];
                    }
                }
            }
        } else {
            return null;
        }
        if ((format & 0x80) != 0) {
            int supplements = cff[e++] & 0xFF;
            for (int i = 0; i < supplements; i++) {
                int code = cff[e++] & 0xFF;
                int sid = (cff[e] & 0xFF) << 8 | cff[e + 1] & 0xFF;
                e += 2;
                byCode[code] = string(cff, strings, sid);
            }
        }
        return byCode;
    }

    private static @Nullable String string(byte[] cff, int[] strings, int sid) {
        if (sid < STANDARD_STRINGS.length) {
            return STANDARD_STRINGS[sid];
        }
        int index = sid - STANDARD_STRINGS.length;
        if (index + 2 >= strings.length) {
            return null;
        }
        int from = strings[index + 1];
        int to = strings[index + 2];
        return new String(cff, from, to - from, StandardCharsets.ISO_8859_1);
    }

    /**
     * An INDEX structure: element 0 is unused, elements 1..count+1 are the absolute offsets of the
     * objects and of the end of the data, which is where the next structure starts. For an empty
     * INDEX the only offset is the end.
     */
    private static int[] index(byte[] cff, int at) {
        int count = (cff[at] & 0xFF) << 8 | cff[at + 1] & 0xFF;
        if (count == 0) {
            return new int[]{0, at + 2};
        }
        int offSize = cff[at + 2] & 0xFF;
        if (offSize < 1 || offSize > 4) {
            throw new IndexOutOfBoundsException("bad offSize");
        }
        int base = at + 3 + (count + 1) * offSize - 1;
        int[] offsets = new int[count + 2];
        for (int i = 0; i <= count; i++) {
            int value = 0;
            for (int k = 0; k < offSize; k++) {
                value = value << 8 | cff[at + 3 + i * offSize + k] & 0xFF;
            }
            offsets[i + 1] = base + value;
        }
        if (offsets[count + 1] > cff.length) {
            throw new IndexOutOfBoundsException("INDEX beyond the data");
        }
        return offsets;
    }
}
