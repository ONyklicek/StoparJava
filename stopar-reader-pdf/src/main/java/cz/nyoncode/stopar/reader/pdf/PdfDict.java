package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * A dictionary object. Keys are name values without the slash. The typed getters follow references
 * through the given resolver and answer {@code null} for anything missing or of another type, which
 * is what a reader of damaged files wants far more often than an exception.
 */
@NotThreadSafe
final class PdfDict {

    private final Map<String, Object> entries = new LinkedHashMap<>();

    void put(String key, Object value) {
        entries.put(key, value);
    }

    /** The raw value, a reference left unresolved. */
    @Nullable Object get(String key) {
        return entries.get(key);
    }

    boolean has(String key) {
        return entries.containsKey(key);
    }

    Set<Map.Entry<String, Object>> entries() {
        return entries.entrySet();
    }

    int size() {
        return entries.size();
    }

    @Nullable Object resolved(String key, Resolver resolver) {
        return resolver.resolve(entries.get(key));
    }

    @Nullable PdfDict dict(String key, Resolver resolver) {
        return PdfObjects.dict(resolver.resolve(entries.get(key)));
    }

    @Nullable PdfArray array(String key, Resolver resolver) {
        Object value = resolver.resolve(entries.get(key));
        return value instanceof PdfArray ? (PdfArray) value : null;
    }

    @Nullable PdfStream stream(String key, Resolver resolver) {
        Object value = resolver.resolve(entries.get(key));
        return value instanceof PdfStream ? (PdfStream) value : null;
    }

    @Nullable String name(String key, Resolver resolver) {
        Object value = resolver.resolve(entries.get(key));
        return value instanceof PdfName ? ((PdfName) value).value : null;
    }

    @Nullable String name(String key) {
        Object value = entries.get(key);
        return value instanceof PdfName ? ((PdfName) value).value : null;
    }

    @Nullable PdfString string(String key, Resolver resolver) {
        Object value = resolver.resolve(entries.get(key));
        return value instanceof PdfString ? (PdfString) value : null;
    }

    double number(String key, Resolver resolver, double fallback) {
        Object value = resolver.resolve(entries.get(key));
        return value instanceof Number ? ((Number) value).doubleValue() : fallback;
    }

    /** An integer value; a real is truncated, anything else gives the fallback. */
    long integer(String key, Resolver resolver, long fallback) {
        Object value = resolver.resolve(entries.get(key));
        return value instanceof Number ? ((Number) value).longValue() : fallback;
    }

    boolean bool(String key, Resolver resolver, boolean fallback) {
        Object value = resolver.resolve(entries.get(key));
        return value instanceof Boolean ? (Boolean) value : fallback;
    }

    /** Whether {@code /Type} (taken directly, as the specification requires) is the given name. */
    boolean isType(String type) {
        return type.equals(name("Type"));
    }

    @Override
    public String toString() {
        return entries.toString();
    }
}
