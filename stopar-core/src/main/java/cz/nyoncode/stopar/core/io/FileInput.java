package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * A file read the way Notepad++ reads one: opened, read, closed. Nothing is held open between reads,
 * so a log that is being written, rotated or deleted, or the folder around it being renamed, never
 * waits for a search to finish — however slow the query or the file.
 *
 * <p>A file up to {@link #WHOLE} bytes is read at once, before the constructor returns. A bigger one
 * is read a {@link #PIECE} at a time, each piece opening and closing the file on its own. NIO opens
 * files on Windows with read, write and delete sharing, so even the moment of reading gets in nobody's
 * way — a document open in Word is searched all the same.
 */
@NotThreadSafe
public final class FileInput implements RandomInput {

    /** Up to this size the whole file is one read and one open. */
    static final int WHOLE = 8 * 1024 * 1024;

    /** What a bigger file is read by. */
    static final int PIECE = 1024 * 1024;

    /** The reason a piece reports when the file turns out shorter than it was. */
    public static final String CHANGED = "changed while being read";

    private final Path path;
    private final long length;
    private final byte[] window;
    /** File position of {@code window[0]}. */
    private long windowStart;
    private int windowLength;

    public FileInput(Path path) throws IOException {
        this(path, WHOLE, PIECE);
    }

    FileInput(Path path, int whole, int piece) throws IOException {
        this.path = path;
        long size;
        byte[] bytes;
        int filled;
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            size = channel.size();
            bytes = new byte[size <= whole ? (int) size : piece];
            // Most readers start at the beginning, so the first piece comes with the open that is needed anyway.
            filled = fill(channel, 0, bytes, 0, bytes.length);
        }
        this.window = bytes;
        this.windowLength = filled;
        // A file that shrank between the size and the read ends where the read ended.
        this.length = size <= whole ? filled : size;
    }

    @Override
    public long length() {
        return length;
    }

    @Override
    public int read(long position, byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        if (position >= this.length) {
            return -1;
        }
        int wanted = (int) Math.min(length, this.length - position);
        if (position < windowStart || position >= windowStart + windowLength) {
            if (wanted >= window.length) {
                // Bigger than a piece: straight into the caller's buffer, no copy through the window.
                try (FileChannel channel = reopen()) {
                    int n = fill(channel, position, buffer, offset, wanted);
                    return n == 0 ? -1 : n;
                }
            }
            load(position);
            if (windowLength == 0) {
                return -1;
            }
        }
        int at = (int) (position - windowStart);
        int n = Math.min(wanted, windowLength - at);
        System.arraycopy(window, at, buffer, offset, n);
        return n;
    }

    @Override
    public void close() {
        // nothing held
    }

    private void load(long position) throws IOException {
        windowLength = 0;
        windowStart = position;
        try (FileChannel channel = reopen()) {
            windowLength = fill(channel, position, window, 0, (int) Math.min(window.length, length - position));
        }
    }

    /**
     * The file again, for the next piece. A log that grew in the meantime is read as far as it reached
     * at first; one that got shorter was replaced or truncated, and the rest of it would not be the
     * same file, so that is said instead of passing half a file off as the whole.
     */
    private FileChannel reopen() throws IOException {
        FileChannel channel = FileChannel.open(path, StandardOpenOption.READ);
        try {
            if (channel.size() < length) {
                throw new FileSystemException(path.toString(), null, CHANGED);
            }
            return channel;
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    private static int fill(FileChannel channel, long position, byte[] buffer, int offset, int length) throws IOException {
        int done = 0;
        while (done < length) {
            int n = channel.read(ByteBuffer.wrap(buffer, offset + done, length - done), position + done);
            if (n < 0) {
                break;
            }
            done += n;
        }
        return done;
    }
}
