package cz.nyoncode.stopar.reader.pdf;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.io.RandomInput;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * Bytes with a current position: a file read through a window, or an array in memory. Reading past
 * the end answers -1 rather than throwing, because damaged files end where they end.
 *
 * <p>I/O errors of the underlying input surface as {@link UncheckedIOException}; the reader unwraps
 * them, so a disk that fails is still reported as an I/O error and not as a damaged PDF.
 */
@NotThreadSafe
final class Source {

    private static final int WINDOW = 64 * 1024;

    private final @Nullable RandomInput input;
    private final long length;
    private final byte[] window;
    /** File position of {@code window[0]}. */
    private long windowStart;
    private int windowLength;
    private long position;

    Source(RandomInput input) throws IOException {
        this.input = input;
        this.length = input.length();
        this.window = new byte[(int) Math.max(1, Math.min(WINDOW, length))];
    }

    /** Bytes already in memory; the array is used as it is, not copied. */
    Source(byte[] bytes) {
        this(bytes, bytes.length);
    }

    Source(byte[] bytes, int length) {
        this.input = null;
        this.length = length;
        this.window = bytes;
        this.windowLength = length;
    }

    long length() {
        return length;
    }

    long position() {
        return position;
    }

    void seek(long newPosition) {
        position = Math.max(0, newPosition);
    }

    void skip(long count) {
        position += count;
    }

    /** The next byte (0–255), or -1 at the end. */
    int read() {
        if (position >= length) {
            return -1;
        }
        long index = position - windowStart;
        if (index < 0 || index >= windowLength) {
            fill(position);
            index = 0;
        }
        position++;
        return window[(int) index] & 0xFF;
    }

    /** The next byte without consuming it. */
    int peek() {
        int b = read();
        if (b >= 0) {
            position--;
        }
        return b;
    }

    /** The byte at an absolute position without moving, or -1. */
    int at(long absolute) {
        long saved = position;
        position = absolute;
        int b = read();
        position = saved;
        return b;
    }

    /**
     * Copies up to {@code count} bytes from an absolute position; fewer at the end. Large reads go
     * straight to the input rather than through the window.
     */
    byte[] bytes(long from, int count) {
        if (from >= length || count <= 0) {
            return new byte[0];
        }
        int n = (int) Math.min(count, length - from);
        byte[] out = new byte[n];
        RandomInput in = input;
        if (in == null) {
            System.arraycopy(window, (int) from, out, 0, n);
            return out;
        }
        try {
            int done = 0;
            while (done < n) {
                int read = in.read(from + done, out, done, n - done);
                if (read <= 0) {
                    break;
                }
                done += read;
            }
            if (done < n) {
                byte[] shorter = new byte[done];
                System.arraycopy(out, 0, shorter, 0, done);
                return shorter;
            }
            return out;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * The absolute position of the first occurrence of {@code pattern} in {@code [from, limit)}, or
     * -1. Reads in window-sized steps that overlap by the pattern length.
     */
    long indexOf(byte[] pattern, long from, long limit) {
        long end = Math.min(limit, length);
        int step = Math.max(WINDOW, pattern.length * 2);
        for (long chunkStart = from; chunkStart < end; chunkStart += step - pattern.length + 1) {
            int size = (int) Math.min(step, end - chunkStart);
            if (size < pattern.length) {
                return -1;
            }
            byte[] chunk = bytes(chunkStart, size);
            int found = indexOf(chunk, chunk.length, pattern, 0);
            if (found >= 0) {
                return chunkStart + found;
            }
            if (chunk.length < size) {
                return -1;
            }
        }
        return -1;
    }

    /** The absolute position of the last occurrence of {@code pattern} in {@code [from, limit)}, or -1. */
    long lastIndexOf(byte[] pattern, long from, long limit) {
        long start = Math.max(0, from);
        long end = Math.min(limit, length);
        if (end - start < pattern.length) {
            return -1;
        }
        byte[] chunk = bytes(start, (int) Math.min(Integer.MAX_VALUE - 16, end - start));
        for (int i = chunk.length - pattern.length; i >= 0; i--) {
            if (matches(chunk, i, pattern)) {
                return start + i;
            }
        }
        return -1;
    }

    static int indexOf(byte[] data, int dataLength, byte[] pattern, int from) {
        int last = dataLength - pattern.length;
        byte first = pattern[0];
        for (int i = Math.max(0, from); i <= last; i++) {
            if (data[i] == first && matches(data, i, pattern)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matches(byte[] data, int at, byte[] pattern) {
        for (int j = 0; j < pattern.length; j++) {
            if (data[at + j] != pattern[j]) {
                return false;
            }
        }
        return true;
    }

    private void fill(long from) {
        RandomInput in = input;
        if (in == null) {
            // an in-memory source holds everything in its window; nothing to fill
            windowStart = 0;
            return;
        }
        try {
            int wanted = (int) Math.min(window.length, length - from);
            int done = 0;
            while (done < wanted) {
                int n = in.read(from + done, window, done, wanted - done);
                if (n <= 0) {
                    break;
                }
                done += n;
            }
            windowStart = from;
            windowLength = done;
            if (done == 0) {
                // the input is shorter than it claimed; behave as if it ended here
                throw new PdfSyntaxException("Unexpected end of data at " + from);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
