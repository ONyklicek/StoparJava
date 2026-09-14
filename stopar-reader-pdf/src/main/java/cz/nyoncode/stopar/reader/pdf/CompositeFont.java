package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.Map;

/** A Type 0 font over a CIDFont: codes of one to four bytes, glyphs selected by CID. */
@Immutable
final class CompositeFont extends PdfFont {

    /** How codes turn into CIDs. */
    enum Kind {
        /** Identity-H or Identity-V: the two-byte code is the CID. */
        IDENTITY,
        /** A predefined Unicode CMap (UCS2, UTF16): the code is the character itself. */
        UNICODE,
        /** An embedded CMap stream. */
        EMBEDDED,
        /** A predefined CMap this reader does not ship. */
        UNKNOWN
    }

    private final Kind kind;
    private final @Nullable CMap encoding;
    private final @Nullable CMap toUnicode;
    private final boolean vertical;
    private final double defaultWidth;
    private final Map<Integer, Double> widths;
    private final double defaultVertical;
    private final Map<Integer, Double> verticals;
    private final byte @Nullable [] cidToGid;
    private final @Nullable Map<Integer, String> glyphText;

    CompositeFont(Kind kind, @Nullable CMap encoding, @Nullable CMap toUnicode, boolean vertical,
                  double defaultWidth, Map<Integer, Double> widths, double defaultVertical,
                  Map<Integer, Double> verticals, byte @Nullable [] cidToGid,
                  @Nullable Map<Integer, String> glyphText) {
        this.kind = kind;
        this.encoding = encoding;
        this.toUnicode = toUnicode;
        this.vertical = vertical;
        this.defaultWidth = defaultWidth;
        this.widths = widths;
        this.defaultVertical = defaultVertical;
        this.verticals = verticals;
        this.cidToGid = cidToGid;
        this.glyphText = glyphText;
    }

    @Override
    long next(byte[] data, int pos) {
        int length = 2;
        CMap lengths = kind == Kind.EMBEDDED ? encoding : kind == Kind.UNKNOWN ? toUnicode : null;
        if (lengths != null && lengths.hasCodespace()) {
            length = lengths.codeLength(data, pos, 2);
        }
        length = Math.max(1, Math.min(length, data.length - pos));
        long code = 0;
        for (int i = 0; i < length; i++) {
            code = code << 8 | data[pos + i] & 0xFF;
        }
        return (long) length << 32 | code;
    }

    @Override
    String text(int code, int length) {
        CMap map = toUnicode;
        if (map != null) {
            String text = map.unicode(length, code & 0xFFFFFFFFL);
            if (text != null && usable(text)) {
                return text;
            }
        }
        if (kind == Kind.UNICODE) {
            char c = (char) code;
            return code > 0xFFFF || Character.isSurrogate(c) ? "" : String.valueOf(c);
        }
        Map<Integer, String> glyphs = glyphText;
        if (glyphs != null) {
            String text = glyphs.get(glyph(cid(code, length)));
            if (text != null) {
                return text;
            }
        }
        return "";
    }

    @Override
    double width(int code, int length) {
        Double width = widths.get(cid(code, length));
        return (width == null ? defaultWidth : width) / 1000;
    }

    @Override
    boolean isVertical() {
        return vertical;
    }

    @Override
    double verticalAdvance(int code, int length) {
        Double advance = verticals.get(cid(code, length));
        return (advance == null ? defaultVertical : advance) / 1000;
    }

    private int cid(int code, int length) {
        switch (kind) {
            case IDENTITY:
                return code;
            case EMBEDDED:
                CMap map = encoding;
                int cid = map == null ? -1 : map.cid(length, code & 0xFFFFFFFFL);
                return cid < 0 ? 0 : cid;
            default:
                return 0;
        }
    }

    private int glyph(int cid) {
        byte[] map = cidToGid;
        if (map == null) {
            return cid;
        }
        int at = cid * 2;
        return at + 1 < map.length ? (map[at] & 0xFF) << 8 | map[at + 1] & 0xFF : 0;
    }
}
