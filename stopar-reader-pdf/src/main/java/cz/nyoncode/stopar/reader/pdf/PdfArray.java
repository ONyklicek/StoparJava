package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/** An array object. PDF {@code null} elements are kept as {@link PdfNull#INSTANCE}. */
@NotThreadSafe
final class PdfArray {

    private final List<Object> items;

    PdfArray() {
        this.items = new ArrayList<>();
    }

    PdfArray(int capacity) {
        this.items = new ArrayList<>(capacity);
    }

    void add(Object value) {
        items.add(value);
    }

    void set(int index, Object value) {
        items.set(index, value);
    }

    int size() {
        return items.size();
    }

    /** The raw element. */
    Object get(int index) {
        return items.get(index);
    }

    @Nullable Object resolved(int index, Resolver resolver) {
        return index < items.size() ? resolver.resolve(items.get(index)) : null;
    }

    double number(int index, Resolver resolver, double fallback) {
        Object value = resolved(index, resolver);
        return value instanceof Number ? ((Number) value).doubleValue() : fallback;
    }

    @Override
    public String toString() {
        return items.toString();
    }
}
