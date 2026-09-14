package cz.nyoncode.stopar.formats.xls;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.io.LittleEndian;

import java.io.IOException;
import java.util.Arrays;

/**
 * The data of one record followed by its CONTINUE records, read as one run of bytes. A record holds at
 * most 8224 bytes, so a long string table or a long string goes on in CONTINUE records — and where the
 * characters of a string cross into the next one, that one starts with a fresh option byte saying whether
 * the rest is one byte or two per character.
 */
@NotThreadSafe
final class Continued {

    static final int CONTINUE = 0x003C;

    private final byte[] data;
    private final int[] starts;
    private final int[] ends;
    private final int count;
    private int segment;
    private int position;

    private Continued(byte[] data, int[] starts, int[] ends, int count) {
        this.data = data;
        this.starts = starts;
        this.ends = ends;
        this.count = count;
        this.position = starts[0];
    }

    /**
     * The record whose header starts at {@code header}, with every CONTINUE that follows it.
     *
     * @throws IOException when a record runs past the end of the stream
     */
    static Continued at(byte[] data, int header) throws IOException {
        int[] starts = new int[4];
        int[] ends = new int[4];
        int count = 0;
        int at = header;
        boolean first = true;
        while (at + 4 <= data.length) {
            int type = LittleEndian.u16(data, at);
            int length = LittleEndian.u16(data, at + 2);
            if (!first && type != CONTINUE) {
                break;
            }
            if (at + 4 + length > data.length) {
                throw new IOException("Record runs past the end of the stream");
            }
            if (count == starts.length) {
                starts = Arrays.copyOf(starts, count * 2);
                ends = Arrays.copyOf(ends, count * 2);
            }
            starts[count] = at + 4;
            ends[count] = at + 4 + length;
            count++;
            at += 4 + length;
            first = false;
        }
        if (count == 0) {
            throw new IOException("No record");
        }
        return new Continued(data, starts, ends, count);
    }

    /** Whether every byte of the record and its continuations has been read. */
    boolean atEnd() {
        int s = segment;
        int p = position;
        while (p >= ends[s]) {
            if (s + 1 >= count) {
                return true;
            }
            s++;
            p = starts[s];
        }
        return false;
    }

    private void advance() throws IOException {
        while (position >= ends[segment]) {
            if (segment + 1 >= count) {
                throw new IOException("Record data ends too early");
            }
            segment++;
            position = starts[segment];
        }
    }

    int u8() throws IOException {
        advance();
        return data[position++] & 0xFF;
    }

    int u16() throws IOException {
        return u8() | (u8() << 8);
    }

    int i32() throws IOException {
        return u16() | (u16() << 16);
    }

    void skip(long bytes) throws IOException {
        if (bytes < 0) {
            throw new IOException("Negative length");
        }
        long left = bytes;
        while (left > 0) {
            advance();
            int n = (int) Math.min(left, ends[segment] - position);
            position += n;
            left -= n;
        }
    }

    /**
     * Characters of a string whose header has been read.
     *
     * @param highByte whether the characters start out two bytes wide
     */
    String characters(int length, boolean highByte) throws IOException {
        StringBuilder sb = new StringBuilder(Math.min(length, 8224));
        boolean wide = highByte;
        int left = length;
        while (left > 0) {
            if (position >= ends[segment]) {
                if (segment + 1 >= count) {
                    throw new IOException("String runs past its record");
                }
                segment++;
                position = starts[segment];
                if (position >= ends[segment]) {
                    continue;
                }
                wide = (data[position++] & 0x01) != 0;
                continue;
            }
            if (wide) {
                if (position + 2 > ends[segment]) {
                    throw new IOException("Character split across records");
                }
                sb.append((char) LittleEndian.u16(data, position));
                position += 2;
            } else {
                sb.append((char) (data[position++] & 0xFF));
            }
            left--;
        }
        return sb.toString();
    }
}
