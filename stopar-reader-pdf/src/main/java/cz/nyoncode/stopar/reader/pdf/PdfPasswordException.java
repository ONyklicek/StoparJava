package cz.nyoncode.stopar.reader.pdf;

/** The document is encrypted and the empty user password does not open it. */
final class PdfPasswordException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    PdfPasswordException(String message) {
        super(message);
    }
}
