package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

import java.util.LinkedHashMap;
import java.util.Map;

/** A map that forgets the entry used longest ago once it holds more than its capacity. */
@NotThreadSafe
final class Lru<K, V> extends LinkedHashMap<K, V> {

    private final int capacity;

    Lru(int capacity) {
        super(Math.min(capacity, 1024), 0.75f, true);
        this.capacity = capacity;
    }

    @Override
    protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
        return size() > capacity;
    }
}
