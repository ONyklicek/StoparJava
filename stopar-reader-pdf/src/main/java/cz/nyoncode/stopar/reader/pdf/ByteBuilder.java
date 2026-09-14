package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

import java.util.Arrays;

/**
 * A growable byte array without the synchronisation of {@code ByteArrayOutputStream}, with a hard
 * size limit: appending past the limit is silently dropped and {@link #full()} turns true, so a
 * decoder can stop early instead of expanding a zip bomb.
 */
@NotThreadSafe
final class ByteBuilder {

    private byte[] data;
    private int size;
    private final int limit;

    ByteBuilder(int initialCapacity, int limit) {
        this.data = new byte[Math.max(16, Math.min(initialCapacity, limit))];
        this.limit = limit;
    }

    ByteBuilder(int initialCapacity) {
        this(initialCapacity, Integer.MAX_VALUE - 16);
    }

    void append(int b) {
        if (size >= limit) {
            return;
        }
        if (size == data.length) {
            grow(size + 1);
        }
        data[size++] = (byte) b;
    }

    void append(byte[] bytes, int offset, int count) {
        int n = Math.min(count, limit - size);
        if (n <= 0) {
            return;
        }
        if (size + n > data.length) {
            grow(size + n);
        }
        System.arraycopy(bytes, offset, data, size, n);
        size += n;
    }

    void append(byte[] bytes) {
        append(bytes, 0, bytes.length);
    }

    int size() {
        return size;
    }

    boolean full() {
        return size >= limit;
    }

    /** The internal array; valid up to {@link #size()}. Saves a copy for short-lived use. */
    byte[] buffer() {
        return data;
    }

    void clear() {
        size = 0;
    }

    byte[] toArray() {
        return Arrays.copyOf(data, size);
    }

    private void grow(int needed) {
        long capacity = Math.max((long) data.length * 2, needed);
        data = Arrays.copyOf(data, (int) Math.min(capacity, Math.max(needed, limit)));
    }
}
