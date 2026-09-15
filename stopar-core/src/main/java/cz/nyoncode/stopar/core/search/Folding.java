package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.util.Chars;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Strips diacritics and keeps, beside the folded text, a map from every index in it back to an index
 * in the original. Folding is not length-preserving, and without the map a preview would highlight
 * the wrong characters.
 */
@Immutable
public final class Folding {

    /** Letters that canonical decomposition does not take apart, and the spaces an amount is grouped with. */
    private static final Map<Character, String> IRREDUCIBLE = new HashMap<>();

    static {
        // Czech thousands are grouped with a space that is not the space on the keyboard.
        IRREDUCIBLE.put((char) 0x00A0, " ");
        IRREDUCIBLE.put((char) 0x202F, " ");
        IRREDUCIBLE.put((char) 0x2007, " ");
        IRREDUCIBLE.put((char) 0x2009, " ");
        String pairs = "łlŁLđdĐDøoØOðdÐD";
        for (int i = 0; i < pairs.length(); i += 2) {
            IRREDUCIBLE.put(pairs.charAt(i), String.valueOf(pairs.charAt(i + 1)));
        }
        IRREDUCIBLE.put('þ', "th");
        IRREDUCIBLE.put('Þ', "Th");
        IRREDUCIBLE.put('ß', "ss");
        IRREDUCIBLE.put('æ', "ae");
        IRREDUCIBLE.put('Æ', "Ae");
        IRREDUCIBLE.put('œ', "oe");
        IRREDUCIBLE.put('Œ', "Oe");
        IRREDUCIBLE.put('ŧ', "t");
        IRREDUCIBLE.put('Ŧ', "T");
        IRREDUCIBLE.put('ħ', "h");
        IRREDUCIBLE.put('Ħ', "H");
    }

    /**
     * The folded form of every letter up to the end of Latin Extended-B, worked out once. Czech text is
     * mostly these, and running {@link Normalizer} on each accented letter was a sizeable part of
     * searching a document.
     */
    private static final int TABLE_END = 0x0250;
    private static final String[] TABLE = new String[TABLE_END];

    static {
        for (char c = 128; c < TABLE_END; c++) {
            TABLE[c] = slowReplacement(c);
        }
    }

    private final String text;
    /** Null when folding changed nothing: every index maps to itself. */
    private final int @Nullable [] map;

    private Folding(String text, int @Nullable [] map) {
        this.text = text;
        this.map = map;
    }

    /** The folded text. */
    public String text() {
        return text;
    }

    /**
     * For every index of the folded text, the index in the original; one extra trailing entry holds
     * the original length, so a match end maps the same way as a match start.
     */
    public int[] map() {
        if (map != null) {
            return map.clone();
        }
        int[] identity = new int[text.length() + 1];
        for (int i = 0; i < identity.length; i++) {
            identity[i] = i;
        }
        return identity;
    }

    int originalIndex(int foldedIndex) {
        return map == null ? foldedIndex : map[foldedIndex];
    }

    int mapLength() {
        return map == null ? text.length() + 1 : map.length;
    }

    public static Folding fold(String source) {
        int length = source.length();
        int firstToFold = 0;
        while (firstToFold < length && source.charAt(firstToFold) < 128) {
            firstToFold++;
        }
        // Plain ASCII, which is most lines of most files: nothing to fold and no map to build.
        if (firstToFold == length) {
            return new Folding(source, null);
        }

        char[] out = new char[length + 16];
        int[] map = new int[length + 17];
        source.getChars(0, firstToFold, out, 0);
        for (int i = 0; i < firstToFold; i++) {
            map[i] = i;
        }
        int count = firstToFold;

        for (int i = firstToFold; i < length; i++) {
            char c = source.charAt(i);

            // Surrogate pairs are outside the Latin range this cares about: copy verbatim.
            if (Character.isHighSurrogate(c) && i + 1 < length && Character.isLowSurrogate(source.charAt(i + 1))) {
                if (count + 2 >= out.length) {
                    out = Arrays.copyOf(out, out.length * 2);
                    map = Arrays.copyOf(map, out.length + 1);
                }
                out[count] = c;
                map[count++] = i;
                out[count] = source.charAt(i + 1);
                map[count++] = i + 1;
                i++;
                continue;
            }

            if (c < 128) {
                if (count + 1 >= out.length) {
                    out = Arrays.copyOf(out, out.length * 2);
                    map = Arrays.copyOf(map, out.length + 1);
                }
                out[count] = c;
                map[count++] = i;
                continue;
            }

            String replacement = c < TABLE_END ? TABLE[c] : replacement(c);
            if (count + replacement.length() >= out.length) {
                out = Arrays.copyOf(out, Math.max(out.length * 2, count + replacement.length() + 16));
                map = Arrays.copyOf(map, out.length + 1);
            }
            for (int k = 0; k < replacement.length(); k++) {
                out[count] = replacement.charAt(k);
                map[count++] = i;
            }
        }

        map[count] = length;
        return new Folding(new String(out, 0, count), Arrays.copyOf(map, count + 1));
    }

    /**
     * Only the folded text, without the map back to the original — the same text {@link #fold} gives.
     * A line has to be folded before it can be searched, but the map is wanted only for a line that
     * turns out to hold a match, which is almost none of them.
     */
    public static String foldedText(String source) {
        int length = source.length();
        int firstToFold = 0;
        while (firstToFold < length && source.charAt(firstToFold) < 128) {
            firstToFold++;
        }
        if (firstToFold == length) {
            return source;
        }
        StringBuilder out = new StringBuilder(length + 16);
        out.append(source, 0, firstToFold);
        for (int i = firstToFold; i < length; i++) {
            char c = source.charAt(i);
            if (c < 128) {
                out.append(c);
            } else if (Character.isHighSurrogate(c) && i + 1 < length && Character.isLowSurrogate(source.charAt(i + 1))) {
                out.append(c).append(source.charAt(i + 1));
                i++;
            } else {
                out.append(c < TABLE_END ? TABLE[c] : replacement(c));
            }
        }
        return out.toString();
    }

    /** What one character folds to, past the table. */
    private static String replacement(char c) {
        if (Character.isSurrogate(c) || Chars.isNoncharacter(c)) {
            return String.valueOf(c);
        }
        return slowReplacement(c);
    }

    /** Irreducible letters from their table, everything else decomposed with its marks dropped. */
    private static String slowReplacement(char c) {
        if (Character.isSurrogate(c) || Chars.isNoncharacter(c)) {
            return String.valueOf(c);
        }
        String replacement = IRREDUCIBLE.get(c);
        if (replacement != null) {
            return replacement;
        }
        String decomposed = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        StringBuilder kept = new StringBuilder(decomposed.length());
        for (int k = 0; k < decomposed.length(); k++) {
            char d = decomposed.charAt(k);
            if (Character.getType(d) != Character.NON_SPACING_MARK) {
                kept.append(d);
            }
        }
        return kept.toString();
    }
}
