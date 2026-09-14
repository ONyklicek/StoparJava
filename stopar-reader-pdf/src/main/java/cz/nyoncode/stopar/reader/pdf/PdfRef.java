package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

/** An indirect reference: {@code 12 0 R}. */
@Immutable
final class PdfRef {

    final int number;
    final int generation;

    PdfRef(int number, int generation) {
        this.number = number;
        this.generation = generation;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (!(other instanceof PdfRef)) {
            return false;
        }
        PdfRef ref = (PdfRef) other;
        return ref.number == number && ref.generation == generation;
    }

    @Override
    public int hashCode() {
        return number * 31 + generation;
    }

    @Override
    public String toString() {
        return number + " " + generation + " R";
    }
}
