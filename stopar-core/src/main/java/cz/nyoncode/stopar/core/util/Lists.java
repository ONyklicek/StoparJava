package cz.nyoncode.stopar.core.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Unmodifiable lists with the semantics of Java 9+ {@code List.of} / {@code List.copyOf}:
 * {@code null} elements are rejected and the result never changes.
 */
public final class Lists {

    private Lists() {
    }

    public static <E> List<E> of() {
        return Collections.emptyList();
    }

    @SafeVarargs
    public static <E> List<E> of(E... elements) {
        if (elements.length == 0) {
            return Collections.emptyList();
        }
        List<E> copy = new ArrayList<>(elements.length);
        for (E e : elements) {
            copy.add(Objects.requireNonNull(e, "element"));
        }
        return Collections.unmodifiableList(copy);
    }

    public static <E> List<E> copyOf(Collection<? extends E> elements) {
        if (elements.isEmpty()) {
            return Collections.emptyList();
        }
        List<E> copy = new ArrayList<>(elements);
        for (E e : copy) {
            Objects.requireNonNull(e, "element");
        }
        return Collections.unmodifiableList(copy);
    }
}
