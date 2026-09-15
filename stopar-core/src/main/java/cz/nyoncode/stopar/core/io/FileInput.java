package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.annotation.NotThreadSafe;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * A file read the way Notepad++ reads one: opened, read, closed. Nothing is held open between reads,
 * so a log that is being written, rotated or deleted, or the folder around it being renamed, never
 * waits for a search to finish — however slow the query or the file.
 *
 * <p>A file up to {@link #PIECE} bytes is read at once, before the constructor returns. A bigger one
 * is read a piece at a time, each piece opening and closing the file on its own. Pieces are large on
 * purpose: on a network share every open and close is a round trip of its own, and 8 MB pieces make
 * a 200 MB log 25 of them rather than 200. NIO opens files on Windows with read, write and delete
 * sharing, so even the moment of reading gets in nobody's way — a document open in Word is searched
 * all the same.
 *
 * <p>Between two pieces the file may have been replaced. Every piece is therefore read from a few
 * bytes before where it is needed, and those bytes have to be the ones the previous piece ended with;
 * a piece that jumps elsewhere in the file checks the start of the file instead. A log that only grew
 * passes both; one that was truncated, rewritten or replaced is reported as changed rather than read
 * as a mixture of two files.
 */
@NotThreadSafe
public final class FileInput implements RandomInput {

    /**
     * Up to this size a file is one read and one open; a bigger one is read by this much. Every search
     * thread may hold one, so a small heap gets smaller pieces.
     */
    static final int PIECE = (int) Math.max(1L << 20, Math.min(8L << 20, Runtime.getRuntime().maxMemory() / 64));

    /** How far back a piece starts, to be compared with what is already known of the file. */
    static final int SEAM = 64;

    /** The reason a piece reports when the file is no longer the one that was being read. */
    public static final String CHANGED = "changed while being read";

    private final Path path;
    private final long length;
    private final byte[] window;
    /** The first bytes of the file, as they were when it was opened. */
    private final byte[] head;
    /** File position of {@code window[0]}. */
    private long windowStart;
    private int windowLength;

    public FileInput(Path path) throws IOException {
        this(path, PIECE, PIECE);
    }

    FileInput(Path path, int whole, int piece) throws IOException {
        this.path = path;
        long size;
        byte[] bytes;
        int filled;
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            size = channel.size();
            bytes = new byte[size <= whole ? (int) size : Math.max(piece, SEAM + 1)];
            // Most readers start at the beginning, so the first piece comes with the open that is needed anyway.
            filled = fill(channel, 0, bytes, 0, bytes.length);
        }
        this.window = bytes;
        this.windowLength = filled;
        this.head = Arrays.copyOf(bytes, Math.min(SEAM, filled));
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
        if (position < windowStart || position >= windowStart + windowLength) {
            load(position);
            if (position >= windowStart + windowLength) {
                return -1;
            }
        }
        int at = (int) (position - windowStart);
        int n = (int) Math.min(Math.min(length, this.length - position), windowLength - at);
        System.arraycopy(window, at, buffer, offset, n);
        return n;
    }

    @Override
    public void close() {
        // nothing held
    }

    private void load(long position) throws IOException {
        long from = Math.max(0, position - SEAM);
        // Reading on from the current window, the seam is bytes it already holds.
        byte[] seam = windowLength > 0 && from >= windowStart && position <= windowStart + windowLength
                ? Arrays.copyOfRange(window, (int) (from - windowStart), (int) (position - windowStart))
                : null;
        windowLength = 0;
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.READ)) {
            if (channel.size() < length) {
                throw changed();
            }
            if (seam == null && from >= head.length) {
                // A jump elsewhere: the start of the file is what can be compared, at the cost of a small read.
                byte[] now = new byte[head.length];
                if (fill(channel, 0, now, 0, now.length) != now.length || !Arrays.equals(now, head)) {
                    throw changed();
                }
            }
            int n = fill(channel, from, window, 0, (int) Math.min(window.length, length - from));
            boolean same = seam != null
                    ? startsWith(window, n, 0, seam, 0)
                    : startsWith(window, n, 0, head, (int) Math.min(from, head.length));
            if (!same) {
                throw changed();
            }
            windowStart = from;
            windowLength = n;
        }
    }

    /** Whether {@code bytes[at..]} holds {@code expected[from..]}; {@code from} past its end asks nothing. */
    private static boolean startsWith(byte[] bytes, int filled, int at, byte[] expected, int from) {
        int count = expected.length - from;
        if (count <= 0) {
            return true;
        }
        if (filled - at < count) {
            return false;
        }
        for (int i = 0; i < count; i++) {
            if (bytes[at + i] != expected[from + i]) {
                return false;
            }
        }
        return true;
    }

    private FileSystemException changed() {
        return new FileSystemException(path.toString(), null, CHANGED);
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
