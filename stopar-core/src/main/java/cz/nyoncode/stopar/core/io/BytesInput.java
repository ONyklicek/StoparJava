package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.annotation.Immutable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Bytes held in memory: an entry copied out of an archive, or a test document. */
@Immutable
public final class BytesInput implements RandomInput {

    private final byte[] bytes;
    private final int from;
    private final int size;

    public BytesInput(byte[] bytes) {
        this(bytes, 0, bytes.length);
    }

    public BytesInput(byte[] bytes, int from, int size) {
        this.bytes = bytes;
        this.from = from;
        this.size = size;
    }

    /** Copies a stream into memory, stopping with an exception past {@code limit} bytes. */
    public static BytesInput copyOf(InputStream in, long limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] chunk = new byte[65536];
        long total = 0;
        int n;
        while ((n = in.read(chunk)) > 0) {
            total += n;
            if (total > limit) {
                throw new IOException("Data larger than " + limit + " bytes");
            }
            out.write(chunk, 0, n);
        }
        return new BytesInput(out.toByteArray());
    }

    @Override
    public long length() {
        return size;
    }

    @Override
    public int read(long position, byte[] buffer, int offset, int length) {
        if (position >= size) {
            return -1;
        }
        int n = (int) Math.min(length, size - position);
        System.arraycopy(bytes, from + (int) position, buffer, offset, n);
        return n;
    }

    @Override
    public void close() {
        // nothing held
    }
}
