package cz.nyoncode.stopar.reader.pdf;

/**
 * Damaged or unsupported data inside a PDF. Internal: the reader turns it into a user-facing
 * {@link cz.nyoncode.stopar.core.extract.ExtractionFailedException} or skips the page it came from.
 */
final class PdfSyntaxException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    PdfSyntaxException(String message) {
        super(message);
    }

    PdfSyntaxException(String message, Throwable cause) {
        super(message, cause);
    }
}
