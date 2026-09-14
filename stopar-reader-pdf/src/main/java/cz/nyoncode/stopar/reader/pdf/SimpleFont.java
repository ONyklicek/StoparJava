package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;

/** A font with one-byte codes: Type 1, TrueType, Type 3 and their relatives. */
@Immutable
final class SimpleFont extends PdfFont {

    private final String[] texts;
    private final double[] widths;
    private final double sizeScale;

    SimpleFont(String[] texts, double[] widths, double sizeScale) {
        this.texts = texts;
        this.widths = widths;
        this.sizeScale = sizeScale;
    }

    @Override
    long next(byte[] data, int pos) {
        return 1L << 32 | (data[pos] & 0xFF);
    }

    @Override
    String text(int code, int length) {
        return texts[code & 0xFF];
    }

    @Override
    double width(int code, int length) {
        return widths[code & 0xFF];
    }

    @Override
    double sizeScale() {
        return sizeScale;
    }
}
