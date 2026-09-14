package cz.nyoncode.stopar.formats.xls;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The cells of one sheet as they come out of the records, compact: a position packed into a long and the
 * text. Records usually arrive in order already; sorting is paid for only when they do not.
 */
@NotThreadSafe
final class CellList {

    private long[] keys = new long[256];
    private String[] texts = new String[256];
    private int size;
    private boolean ordered = true;

    static long key(int row, int column) {
        return ((long) row << 16) | column;
    }

    static int row(long key) {
        return (int) (key >>> 16);
    }

    static int column(long key) {
        return (int) (key & 0xFFFF);
    }

    void put(int row, int column, String text) {
        long key = key(row, column);
        if (size > 0 && keys[size - 1] >= key) {
            if (keys[size - 1] == key) {
                // the later record for the same cell wins
                texts[size - 1] = text;
                return;
            }
            ordered = false;
        }
        if (size == keys.length) {
            keys = Arrays.copyOf(keys, size * 2);
            texts = Arrays.copyOf(texts, size * 2);
        }
        keys[size] = key;
        texts[size] = text;
        size++;
    }

    /** The cells by row, then column; of two records for one cell the later one. */
    List<BiffWorkbook.Cell> sorted() {
        List<BiffWorkbook.Cell> result = new ArrayList<>(size);
        if (ordered) {
            for (int i = 0; i < size; i++) {
                result.add(new BiffWorkbook.Cell(row(keys[i]), column(keys[i]), texts[i]));
            }
            return result;
        }
        Integer[] order = new Integer[size];
        for (int i = 0; i < size; i++) {
            order[i] = i;
        }
        // Stable: of equal positions the one read later stays later, and is the one kept below.
        Arrays.sort(order, (a, b) -> Long.compare(keys[a], keys[b]));
        for (int i = 0; i < size; i++) {
            int index = order[i];
            if (i + 1 < size && keys[order[i + 1]] == keys[index]) {
                continue;
            }
            result.add(new BiffWorkbook.Cell(row(keys[index]), column(keys[index]), texts[index]));
        }
        return result;
    }
}
