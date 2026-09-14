package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

import java.io.IOException;
import java.io.InputStream;

/** A sequential view of a range of a {@link RandomInput}. Closing it does not close the input. */
@NotThreadSafe
final class RandomInputStream extends InputStream {

    private final RandomInput input;
    private final long end;
    private long position;
    private long mark;

    RandomInputStream(RandomInput input, long position, long length) {
        this.input = input;
        this.position = position;
        this.mark = position;
        this.end = position + Math.max(0, length);
    }

    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        return n <= 0 ? -1 : one[0] & 0xFF;
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
        if (len == 0) {
            return 0;
        }
        if (position >= end) {
            return -1;
        }
        int wanted = (int) Math.min(len, end - position);
        int n = input.read(position, b, off, wanted);
        if (n > 0) {
            position += n;
        }
        return n;
    }

    @Override
    public long skip(long n) {
        long skipped = Math.max(0, Math.min(n, end - position));
        position += skipped;
        return skipped;
    }

    @Override
    public int available() {
        return (int) Math.min(Integer.MAX_VALUE, end - position);
    }

    @Override
    public boolean markSupported() {
        return true;
    }

    @Override
    public synchronized void mark(int readlimit) {
        mark = position;
    }

    @Override
    public synchronized void reset() {
        position = mark;
    }
}
