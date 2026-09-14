package cz.nyoncode.stopar.core.query;

/**
 * What a sentence talks about: words, numbers, dates, and "something with a recognisable form" —
 * which is where e-mail addresses and order numbers live, as {@link Shape} data.
 */
public enum Subject {
    TEXT("text", "text"),
    NUMBER("číslo", "číslo"),
    DATE("datum", "datum"),
    SHAPE("něco ve tvaru", "něco ve tvaru"),
    /** A row written as an expression by hand. */
    EXPRESSION("vlastní výraz", "vlastní výraz");

    private final String label;
    private final String accusative;

    Subject(String label, String accusative) {
        this.label = label;
        this.accusative = accusative;
    }

    /** The word in the menu. */
    public String label() {
        return label;
    }

    /** The same word after "obsahuje"; Czech declines. */
    public String accusative() {
        return accusative;
    }

    @Override
    public String toString() {
        return label;
    }
}
