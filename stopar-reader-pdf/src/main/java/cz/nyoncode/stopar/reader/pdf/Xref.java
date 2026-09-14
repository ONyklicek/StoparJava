package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

import java.util.Arrays;

/**
 * Where each object lives: at an offset in the file, or at an index inside an object stream. Kept
 * in parallel primitive arrays because a large document has millions of objects.
 */
@NotThreadSafe
final class Xref {

    /** Object numbers above this are ignored: no real document has them, a hostile /Size does. */
    static final int MAX_NUMBER = 32 * 1024 * 1024;

    static final byte NONE = 0;
    static final byte FREE = 1;
    static final byte OFFSET = 2;
    static final byte COMPRESSED = 3;

    private byte[] types = new byte[0];
    /** The offset, or the number of the object stream. */
    private long[] values = new long[0];
    /** The generation, or the index inside the object stream. */
    private int[] extras = new int[0];

    byte type(int number) {
        return number >= 0 && number < types.length ? types[number] : NONE;
    }

    long value(int number) {
        return values[number];
    }

    int extra(int number) {
        return extras[number];
    }

    void put(int number, byte type, long value, int extra) {
        if (number < 0 || number > MAX_NUMBER) {
            return;
        }
        if (number >= types.length) {
            int size = (int) Math.min(MAX_NUMBER + 1L, Math.max(number + 1L, types.length * 2L + 16));
            types = Arrays.copyOf(types, size);
            values = Arrays.copyOf(values, size);
            extras = Arrays.copyOf(extras, size);
        }
        types[number] = type;
        values[number] = value;
        extras[number] = extra;
    }

    void putIfAbsent(int number, byte type, long value, int extra) {
        if (type(number) == NONE) {
            put(number, type, value, extra);
        }
    }

    /** Adds the entries of an older section; entries already known stay. */
    void addOlder(Xref older) {
        for (int n = 0; n < older.types.length; n++) {
            if (older.types[n] != NONE) {
                putIfAbsent(n, older.types[n], older.values[n], older.extras[n]);
            }
        }
    }
}
