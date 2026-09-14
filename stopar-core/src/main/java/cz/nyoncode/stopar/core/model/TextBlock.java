package cz.nyoncode.stopar.core.model;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.Nullable;

/** A piece of a document together with where it came from: "Strana 3", "List1!C14", "Řádek 12". */
@Immutable
public final class TextBlock {

    private final String location;
    private final String text;

    public TextBlock(String location, String text) {
        this.location = location;
        this.text = text;
    }

    public String location() {
        return location;
    }

    public String text() {
        return text;
    }

    @Override
    public boolean equals(@Nullable Object o) {
        if (!(o instanceof TextBlock)) {
            return false;
        }
        TextBlock other = (TextBlock) o;
        return location.equals(other.location) && text.equals(other.text);
    }

    @Override
    public int hashCode() {
        return location.hashCode() * 31 + text.hashCode();
    }

    @Override
    public String toString() {
        return location + ": " + text;
    }
}
