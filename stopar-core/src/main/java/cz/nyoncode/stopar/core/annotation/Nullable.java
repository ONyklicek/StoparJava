package cz.nyoncode.stopar.core.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The annotated type use may be {@code null}. Everything not annotated inside a {@link NullMarked}
 * scope is non-null.
 *
 * <p>A type-use annotation, so it also works on fields, array elements and type
 * arguments: {@code @Nullable String typePath}, {@code @Nullable String[] values} (elements may be
 * null), {@code List<@Nullable String>}.
 *
 * <p>The project defines its own annotation instead of depending on JSpecify: the core must not
 * depend on any library outside the JDK. The semantics follow JSpecify, so a
 * later switch is a search-and-replace of the import.
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.TYPE_USE)
public @interface Nullable {
}
