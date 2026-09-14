package cz.nyoncode.stopar.core.io;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;

/**
 * Bytes that can be read at any position: a file on disk or a copy in memory. Readers that need
 * random access (ZIP containers, compound files, PDF) work on this, so an entry copied out of an
 * archive is read exactly like a file.
 */
public interface RandomInput extends Closeable {

    long length() throws IOException;

    /**
     * Reads up to {@code length} bytes starting at {@code position}.
     *
     * @return the number of bytes read, or -1 at the end
     */
    int read(long position, byte[] buffer, int offset, int length) throws IOException;

    /** Reads exactly {@code length} bytes or throws {@link java.io.EOFException}. */
    default void readFully(long position, byte[] buffer, int offset, int length) throws IOException {
        int done = 0;
        while (done < length) {
            int n = read(position + done, buffer, offset + done, length - done);
            if (n < 0) {
                throw new java.io.EOFException("Unexpected end of data at " + (position + done));
            }
            done += n;
        }
    }

    /** A stream over a range; closing it leaves this input open. */
    default InputStream stream(long position, long length) {
        return new RandomInputStream(this, position, length);
    }

    /** A stream over everything from the start. */
    default InputStream stream() throws IOException {
        return stream(0, length());
    }

    /** Everything, as one array. Only for inputs known to be small. */
    default byte[] readAll(int limit) throws IOException {
        long size = Math.min(length(), limit);
        byte[] bytes = new byte[(int) size];
        readFully(0, bytes, 0, bytes.length);
        return bytes;
    }
}
