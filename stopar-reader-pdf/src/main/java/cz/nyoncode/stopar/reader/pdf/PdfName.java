package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

/**
 * A name object: {@code /Type}. The bytes are kept one char per byte (ISO-8859-1), so a name that is
 * not ASCII still compares exactly.
 */
@Immutable
final class PdfName {

    final String value;

    PdfName(String value) {
        this.value = value;
    }

    boolean is(String name) {
        return value.equals(name);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof PdfName && ((PdfName) other).value.equals(value);
    }

    @Override
    public int hashCode() {
        return value.hashCode();
    }

    @Override
    public String toString() {
        return "/" + value;
    }
}
