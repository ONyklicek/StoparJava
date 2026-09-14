package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;

import java.nio.charset.StandardCharsets;

/**
 * A string object. Its bytes are what they are: character codes of a font inside a content stream,
 * PDFDocEncoding or UTF-16 in document metadata. The array is never modified after construction.
 */
@Immutable
final class PdfString {

    final byte[] bytes;

    PdfString(byte[] bytes) {
        this.bytes = bytes;
    }

    /** The bytes one char per byte, for strings known to be ASCII. */
    String latin1() {
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    @Override
    public String toString() {
        return "(" + latin1() + ")";
    }
}
