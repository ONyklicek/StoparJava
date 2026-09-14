package cz.nyoncode.stopar.core.search;

/**
 * The expression spent longer on one block than it is allowed to. The engine turns it into a listed
 * problem and keeps going with the next file: giving up quietly would look exactly like finding nothing.
 */
public final class QueryTooSlowException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public static final String MESSAGE = "Výraz je na tento soubor příliš složitý, hledání v něm se nedokončilo.";

    public QueryTooSlowException() {
        super(MESSAGE);
    }
}
