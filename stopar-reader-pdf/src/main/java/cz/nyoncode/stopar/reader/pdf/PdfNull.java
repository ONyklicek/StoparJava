package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;

/** The PDF {@code null} object, used where a Java {@code null} cannot stand: inside arrays. */
@Immutable
enum PdfNull {
    INSTANCE;

    @Override
    public String toString() {
        return "null";
    }
}
