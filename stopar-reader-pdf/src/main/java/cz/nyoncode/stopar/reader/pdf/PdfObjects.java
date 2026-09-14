package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Nullable;

/** Type tests over already resolved objects. */
final class PdfObjects {

    private PdfObjects() {
    }

    /** A dictionary, or the dictionary of a stream. */
    static @Nullable PdfDict dict(@Nullable Object object) {
        if (object instanceof PdfDict) {
            return (PdfDict) object;
        }
        if (object instanceof PdfStream) {
            return ((PdfStream) object).dict;
        }
        return null;
    }

    static @Nullable String name(@Nullable Object object) {
        return object instanceof PdfName ? ((PdfName) object).value : null;
    }

    static double number(@Nullable Object object, double fallback) {
        return object instanceof Number ? ((Number) object).doubleValue() : fallback;
    }
}
