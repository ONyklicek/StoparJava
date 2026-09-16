package cz.nyoncode.stopar.core.extract;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.io.RandomInput;

import java.io.IOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CoderResult;

/**
 * Characters decoded straight from a range of a {@link RandomInput}, with a byte buffer no bigger than
 * the range. {@code InputStreamReader} allocates 8 kB and takes a lock for every read; over a folder of
 * small notes, that was a fifth of the search.
 */
@NotThreadSafe
final class DecodingReader extends Reader {

    private static final int BUFFER = 8192;

    private final RandomInput input;
    private final long end;
    private final CharsetDecoder decoder;
    private final ByteBuffer bytes;
    private long position;
    private boolean endOfInput;
    private boolean flushed;
    /** The second half of a surrogate pair that did not fit into a one-character read; -1 when none. */
    private int pending = -1;
    private final char[] pair = new char[2];

    DecodingReader(RandomInput input, long start, long end, CharsetDecoder decoder) {
        this.input = input;
        this.position = start;
        this.end = Math.max(start, end);
        this.decoder = decoder;
        // Room for the longest multi-byte sequence to wait for its end, however short the file.
        this.bytes = ByteBuffer.allocate((int) Math.max(16, Math.min(BUFFER, this.end - start)));
        this.bytes.flip();
    }

    @Override
    public int read(char[] target, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        int written = 0;
        if (pending >= 0) {
            target[offset] = (char) pending;
            pending = -1;
            written = 1;
        }
        if (length - written >= 2) {
            written += decode(target, offset + written, length - written);
        } else if (written == 0) {
            // One place left and a surrogate pair may come next: decode into two, keep the second for later.
            int count = decode(pair, 0, 2);
            if (count > 0) {
                target[offset] = pair[0];
                written = 1;
                if (count == 2) {
                    pending = pair[1];
                }
            }
        }
        return written == 0 ? -1 : written;
    }

    /** Decodes into at least two places; returns how many characters, 0 only at the end. */
    private int decode(char[] target, int offset, int length) throws IOException {
        // A decoder that has been flushed takes no more calls.
        if (flushed) {
            return 0;
        }
        CharBuffer out = CharBuffer.wrap(target, offset, length);
        while (out.hasRemaining()) {
            CoderResult result = decoder.decode(bytes, out, endOfInput);
            if (result.isOverflow()) {
                break;
            }
            if (result.isError()) {
                result.throwException();
            }
            // Underflow: the bytes are used up, or what is left is the start of a sequence.
            if (endOfInput) {
                if (decoder.flush(out).isOverflow()) {
                    break;
                }
                flushed = true;
                break;
            }
            if (out.position() > offset) {
                // Hand over what there is; the next read goes on from here.
                break;
            }
            fill();
        }
        return out.position() - offset;
    }

    private void fill() throws IOException {
        bytes.compact();
        int room = (int) Math.min(bytes.remaining(), end - position);
        int read = room <= 0 ? -1 : input.read(position, bytes.array(), bytes.arrayOffset() + bytes.position(), room);
        if (read <= 0) {
            endOfInput = true;
        } else {
            position += read;
            bytes.position(bytes.position() + read);
        }
        bytes.flip();
    }

    @Override
    public void close() {
        // the input belongs to the caller
    }
}
