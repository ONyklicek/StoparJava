package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.Immutable;

/**
 * A stream object: its dictionary and where its raw data lies in the file. The data is read and
 * decoded only when somebody asks for it, so an image of a hundred megabytes costs nothing unless
 * it is needed.
 */
@Immutable
final class PdfStream {

    final PdfDict dict;
    final long offset;
    final long length;
    /** The object number and generation, which the decryption key depends on. */
    final int number;
    final int generation;

    PdfStream(PdfDict dict, long offset, long length, int number, int generation) {
        this.dict = dict;
        this.offset = offset;
        this.length = length;
        this.number = number;
        this.generation = generation;
    }

    @Override
    public String toString() {
        return "stream " + number + " " + generation + " " + dict;
    }
}
