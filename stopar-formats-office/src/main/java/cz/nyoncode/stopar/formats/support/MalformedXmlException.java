package cz.nyoncode.stopar.formats.support;

/**
 * A part is not well-formed XML, or it declares a DTD. Kept apart from {@link java.io.IOException}
 * on purpose: a broken part and a failing disk call for different reactions — the paragraph walker
 * ends the part quietly on the first, the second is a damaged document.
 */
public final class MalformedXmlException extends Exception {

    private static final long serialVersionUID = 1L;

    public MalformedXmlException(String message) {
        super(message);
    }

    public MalformedXmlException(Throwable cause) {
        super(cause.getMessage(), cause);
    }
}
