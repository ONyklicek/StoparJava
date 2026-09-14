package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A parsed CMap: the code space (how many bytes each character code takes) and the mapping of
 * codes to Unicode ({@code bfchar}, {@code bfrange}, as a ToUnicode CMap has them) or to CIDs
 * ({@code cidchar}, {@code cidrange}, as an embedded encoding CMap has them).
 *
 * <p>Built once by {@link #parse} and read-only afterwards.
 */
@Immutable
final class CMap {

    /** A bfrange longer than this stays a range instead of being expanded into the table. */
    private static final int EXPAND_LIMIT = 512;

    /** Entries beyond this are ignored; a CMap has at most a few tens of thousands. */
    private static final int MAX_ENTRIES = 1 << 20;

    private final List<byte[][]> codespace = new ArrayList<>();
    private final Map<Long, String> unicode = new HashMap<>();
    private final List<TextRange> unicodeRanges = new ArrayList<>();
    private final Map<Long, Integer> cids = new HashMap<>();
    private final List<long[]> cidRanges = new ArrayList<>();
    private int minCodeLength = 4;
    private boolean vertical;

    private static final class TextRange {
        final int length;
        final long low;
        final long high;
        final byte[] start;

        TextRange(int length, long low, long high, byte[] start) {
            this.length = length;
            this.low = low;
            this.high = high;
            this.start = start;
        }
    }

    private CMap() {
    }

    static CMap parse(byte[] data) {
        CMap map = new CMap();
        ObjectParser parser = new ObjectParser(new Source(data), false);
        Object previous = null;
        int entries = 0;
        while (entries < MAX_ENTRIES) {
            Object token = parser.next();
            if (token == Keyword.EOF) {
                break;
            }
            if (token instanceof Keyword) {
                String word = ((Keyword) token).text;
                switch (word) {
                    case "begincodespacerange":
                        entries += map.readCodespace(parser);
                        break;
                    case "beginbfchar":
                        entries += map.readBfChar(parser);
                        break;
                    case "beginbfrange":
                        entries += map.readBfRange(parser);
                        break;
                    case "begincidchar":
                        entries += map.readCidChar(parser);
                        break;
                    case "begincidrange":
                        entries += map.readCidRange(parser);
                        break;
                    default:
                        break;
                }
            } else if (previous instanceof PdfName && ((PdfName) previous).is("WMode") && token instanceof Number) {
                map.vertical = ((Number) token).intValue() == 1;
            }
            previous = token;
        }
        if (map.codespace.isEmpty()) {
            map.minCodeLength = 0;
        }
        return map;
    }

    boolean hasCodespace() {
        return !codespace.isEmpty();
    }

    boolean isVertical() {
        return vertical;
    }

    boolean hasUnicode() {
        return !unicode.isEmpty() || !unicodeRanges.isEmpty();
    }

    /**
     * How many bytes the code at {@code pos} takes: the shortest code space range the bytes fall in,
     * else the shortest code length of the map, else {@code fallback}.
     */
    int codeLength(byte[] data, int pos, int fallback) {
        if (codespace.isEmpty()) {
            return fallback;
        }
        int best = 0;
        for (byte[][] range : codespace) {
            int n = range[0].length;
            if (pos + n > data.length || (best != 0 && n >= best)) {
                continue;
            }
            boolean inside = true;
            for (int i = 0; i < n; i++) {
                int b = data[pos + i] & 0xFF;
                if (b < (range[0][i] & 0xFF) || b > (range[1][i] & 0xFF)) {
                    inside = false;
                    break;
                }
            }
            if (inside) {
                best = n;
            }
        }
        return best != 0 ? best : minCodeLength;
    }

    /** The text of a code, or {@code null} when the map does not have it. */
    @Nullable String unicode(int length, long code) {
        String text = unicode.get(key(length, code));
        if (text != null) {
            return text;
        }
        for (TextRange range : unicodeRanges) {
            if (range.length == length && code >= range.low && code <= range.high) {
                return increment(range.start, code - range.low);
            }
        }
        return null;
    }

    /** The CID of a code, or -1. */
    int cid(int length, long code) {
        Integer cid = cids.get(key(length, code));
        if (cid != null) {
            return cid;
        }
        for (long[] range : cidRanges) {
            if (range[0] == length && code >= range[1] && code <= range[2]) {
                return (int) (range[3] + code - range[1]);
            }
        }
        return -1;
    }

    private static long key(int length, long code) {
        return (long) length << 40 | code;
    }

    static long code(byte[] bytes) {
        long value = 0;
        for (int i = 0; i < bytes.length && i < 4; i++) {
            value = value << 8 | bytes[i] & 0xFF;
        }
        return value;
    }

    private int readCodespace(ObjectParser parser) {
        int count = 0;
        while (true) {
            Object low = parser.next();
            if (!(low instanceof PdfString)) {
                return count;
            }
            Object high = parser.next();
            if (!(high instanceof PdfString)) {
                return count;
            }
            byte[] lo = ((PdfString) low).bytes;
            byte[] hi = ((PdfString) high).bytes;
            if (lo.length == hi.length && lo.length >= 1 && lo.length <= 4) {
                codespace.add(new byte[][]{lo, hi});
                minCodeLength = Math.min(minCodeLength, lo.length);
            }
            count++;
        }
    }

    private int readBfChar(ObjectParser parser) {
        int count = 0;
        while (true) {
            Object source = parser.next();
            if (!(source instanceof PdfString)) {
                return count;
            }
            Object destination = parser.next();
            byte[] src = ((PdfString) source).bytes;
            String text = destinationText(destination);
            if (text != null && src.length >= 1 && src.length <= 4) {
                unicode.put(key(src.length, code(src)), text);
            }
            if (destination instanceof Keyword) {
                return count;
            }
            count++;
        }
    }

    private int readBfRange(ObjectParser parser) {
        int count = 0;
        while (true) {
            Object low = parser.next();
            if (!(low instanceof PdfString)) {
                return count;
            }
            Object high = parser.next();
            Object destination = parser.next();
            if (!(high instanceof PdfString) || destination instanceof Keyword) {
                return count;
            }
            byte[] lo = ((PdfString) low).bytes;
            byte[] hi = ((PdfString) high).bytes;
            if (lo.length < 1 || lo.length > 4 || hi.length != lo.length) {
                continue;
            }
            long first = code(lo);
            long last = code(hi);
            if (last < first) {
                continue;
            }
            int length = lo.length;
            if (destination instanceof PdfArray) {
                PdfArray array = (PdfArray) destination;
                for (int i = 0; i < array.size() && first + i <= last; i++) {
                    String text = destinationText(array.get(i));
                    if (text != null) {
                        unicode.put(key(length, first + i), text);
                    }
                }
                count += array.size();
            } else if (destination instanceof PdfString) {
                byte[] start = ((PdfString) destination).bytes;
                if (start.length == 0) {
                    continue;
                }
                if (last - first < EXPAND_LIMIT) {
                    for (long c = first; c <= last; c++) {
                        unicode.put(key(length, c), increment(start, c - first));
                    }
                    count += (int) (last - first + 1);
                } else {
                    unicodeRanges.add(new TextRange(length, first, last, start));
                    count++;
                }
            }
        }
    }

    private int readCidChar(ObjectParser parser) {
        int count = 0;
        while (true) {
            Object source = parser.next();
            if (!(source instanceof PdfString)) {
                return count;
            }
            Object cid = parser.next();
            if (!(cid instanceof Number)) {
                return count;
            }
            byte[] src = ((PdfString) source).bytes;
            if (src.length >= 1 && src.length <= 4) {
                cids.put(key(src.length, code(src)), ((Number) cid).intValue());
            }
            count++;
        }
    }

    private int readCidRange(ObjectParser parser) {
        int count = 0;
        while (true) {
            Object low = parser.next();
            if (!(low instanceof PdfString)) {
                return count;
            }
            Object high = parser.next();
            Object cid = parser.next();
            if (!(high instanceof PdfString) || !(cid instanceof Number)) {
                return count;
            }
            byte[] lo = ((PdfString) low).bytes;
            byte[] hi = ((PdfString) high).bytes;
            if (lo.length >= 1 && lo.length <= 4 && lo.length == hi.length) {
                cidRanges.add(new long[]{lo.length, code(lo), code(hi), ((Number) cid).longValue()});
            }
            count++;
        }
    }

    /** A bfchar destination: UTF-16BE bytes, or a glyph name. */
    private static @Nullable String destinationText(@Nullable Object destination) {
        if (destination instanceof PdfString) {
            return utf16(((PdfString) destination).bytes);
        }
        if (destination instanceof PdfName) {
            return GlyphList.unicode(((PdfName) destination).value);
        }
        return null;
    }

    private static String utf16(byte[] bytes) {
        if (bytes.length == 1) {
            // not UTF-16 at all, but producers write single bytes for Latin-1 characters
            return String.valueOf((char) (bytes[0] & 0xFF));
        }
        int even = bytes.length & ~1;
        return new String(bytes, 0, even, StandardCharsets.UTF_16BE);
    }

    /** The destination of a range for the code {@code offset} past its start: the last code unit counts up. */
    private static String increment(byte[] start, long offset) {
        if (offset == 0) {
            return utf16(start);
        }
        byte[] bytes = start.clone();
        if (bytes.length == 1) {
            return String.valueOf((char) ((bytes[0] & 0xFF) + offset));
        }
        int last = bytes.length - 2;
        int unit = ((bytes[last] & 0xFF) << 8 | bytes[last + 1] & 0xFF) + (int) offset;
        bytes[last] = (byte) (unit >> 8);
        bytes[last + 1] = (byte) unit;
        if (unit > 0xFFFF && last >= 2) {
            // a carry into the previous code unit, which PDF producers rely on for surrogate pairs
            int previous = ((bytes[last - 2] & 0xFF) << 8 | bytes[last - 1] & 0xFF) + (unit >> 16);
            bytes[last - 2] = (byte) (previous >> 8);
            bytes[last - 1] = (byte) previous;
        }
        return utf16(bytes);
    }
}
