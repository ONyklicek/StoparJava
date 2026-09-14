package cz.nyoncode.stopar.core.search;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.util.Chars;

import java.text.Normalizer;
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

    private final String text;
    private final int[] map;

    private Folding(String text, int[] map) {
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
        return map.clone();
    }

    int originalIndex(int foldedIndex) {
        return map[foldedIndex];
    }

    int mapLength() {
        return map.length;
    }

    public static Folding fold(String source) {
        if (source.isEmpty()) {
            return new Folding("", new int[] {0});
        }

        StringBuilder sb = new StringBuilder(source.length());
        int[] map = new int[source.length() * 2 + 1];
        int count = 0;

        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);

            // Surrogate pairs are outside the Latin range this cares about: copy verbatim.
            if (Character.isHighSurrogate(c) && i + 1 < source.length() && Character.isLowSurrogate(source.charAt(i + 1))) {
                map = ensure(map, count + 2);
                sb.append(c);
                map[count++] = i;
                sb.append(source.charAt(i + 1));
                map[count++] = i + 1;
                i++;
                continue;
            }

            if (c < 128 || Character.isSurrogate(c) || Chars.isNoncharacter(c)) {
                map = ensure(map, count + 1);
                sb.append(c);
                map[count++] = i;
                continue;
            }

            String replacement = IRREDUCIBLE.get(c);
            if (replacement == null) {
                replacement = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
            }
            map = ensure(map, count + replacement.length());
            for (int k = 0; k < replacement.length(); k++) {
                char d = replacement.charAt(k);
                if (Character.getType(d) == Character.NON_SPACING_MARK) {
                    continue;
                }
                sb.append(d);
                map[count++] = i;
            }
        }

        map = ensure(map, count + 1);
        map[count++] = source.length();
        int[] exact = new int[count];
        System.arraycopy(map, 0, exact, 0, count);
        return new Folding(sb.toString(), exact);
    }

    private static int[] ensure(int[] map, int size) {
        if (size + 1 <= map.length) {
            return map;
        }
        int[] bigger = new int[Math.max(size + 1, map.length * 2)];
        System.arraycopy(map, 0, bigger, 0, map.length);
        return bigger;
    }
}
