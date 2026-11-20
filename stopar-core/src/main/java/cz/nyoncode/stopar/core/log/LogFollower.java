package cz.nyoncode.stopar.core.log;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.extract.TextDecoding;
import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.util.Lists;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Follows a log file as it grows, the way {@code tail -f} does, without ever standing in the way of
 * the program writing it.
 *
 * <p>The file is <b>never held open</b> between looks. Each {@link #poll()} first asks the file system
 * for the size and time — that does not open the file for reading — and only when they changed opens
 * it, reads the bytes added since the last look and closes it again, all within one call. The channel
 * is opened through NIO, which on Windows shares reading, writing and deleting, so even during that
 * moment the logger keeps writing and a rotation can rename or delete the file. See FILE-READING.md.
 *
 * <p>What a look can find:
 * <ul>
 *   <li>lines added at the end — the usual case, handed on as {@link Update#lines()};</li>
 *   <li>a line still being written, without its line break yet — handed on as
 *       {@link Update#partial()} and handed on again, whole, once it is finished;</li>
 *   <li>a file that got shorter, or whose first bytes changed — truncated or rotated and recreated;
 *       read again from the start, {@link Update#reset()} says to throw the old lines away;</li>
 *   <li>no file at all — rotated away and not yet recreated; {@link Update#missing()}, and the next
 *       look that finds it starts over.</li>
 * </ul>
 */
@NotThreadSafe
public final class LogFollower {

    /** How much of a big file is shown when it is opened: its end, which is where a log is read. */
    public static final long DEFAULT_TAIL = 32L * 1024 * 1024;

    /** The most one look reads; a log that grew by more is caught up over the next looks. */
    static final int MAX_READ = 16 * 1024 * 1024;

    /** The longest line kept whole; a binary blob or a minified dump would otherwise be one huge line. */
    static final int MAX_LINE = 64 * 1024;

    private static final int HEAD = 64;
    private static final int PROBE = 64 * 1024;

    private final Path path;
    private final long tail;

    /** Where the next unread line starts; -1 before the first look. */
    private long offset = -1;
    private long size = -1;
    private long modified;
    private @Nullable Object fileKey;
    private byte[] head = new byte[0];
    private Charset charset = StandardCharsets.UTF_8;
    private int unit = 1;
    private boolean bigEndian;

    public LogFollower(Path path) {
        this(path, DEFAULT_TAIL);
    }

    /** @param tail how many bytes from the end to show of a file larger than that */
    public LogFollower(Path path, long tail) {
        this.path = path;
        this.tail = Math.max(1024, tail);
    }

    public Path path() {
        return path;
    }

    /** The encoding the file was found to be in; known after the first look. */
    public Charset charset() {
        return charset;
    }

    /** What one look found. */
    @Immutable
    public static final class Update {
        static final Update NONE = new Update(false, false, Lists.of(), null, 0, -1, false);

        private final boolean reset;
        private final boolean missing;
        private final List<String> lines;
        private final @Nullable String partial;
        private final long skipped;
        private final long size;
        private final boolean more;

        Update(boolean reset, boolean missing, List<String> lines, @Nullable String partial, long skipped, long size,
               boolean more) {
            this.reset = reset;
            this.missing = missing;
            this.lines = Lists.copyOf(lines);
            this.partial = partial;
            this.skipped = skipped;
            this.size = size;
            this.more = more;
        }

        /** The file was read from the start again: what was shown before is gone. */
        public boolean reset() {
            return reset;
        }

        /** The file is not there at the moment. */
        public boolean missing() {
            return missing;
        }

        /** Whole lines added since the last look, in order. */
        public List<String> lines() {
            return lines;
        }

        /**
         * The last line as far as it has been written, without its line break; null when the file ends
         * with a line break. It is not part of {@link #lines()}: it comes again, whole, once finished.
         */
        public @Nullable String partial() {
            return partial;
        }

        /** On a reset of a file too big to show whole: the bytes before the part that is shown. */
        public long skipped() {
            return skipped;
        }

        /** The size of the file at this look, or -1 when nothing changed. */
        public long size() {
            return size;
        }

        /** Whether there is more already written than this look read; look again straight away. */
        public boolean more() {
            return more;
        }

        /** Whether anything at all happened. */
        public boolean changed() {
            return reset || missing || !lines.isEmpty() || partial != null || size >= 0;
        }
    }

    /**
     * Looks at the file once.
     *
     * @throws IOException when the file is there but cannot be read (no access, a network error)
     */
    public Update poll() throws IOException {
        BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(path, BasicFileAttributes.class);
        } catch (NoSuchFileException e) {
            return gone();
        }
        long nowSize = attributes.size();
        long nowModified = attributes.lastModifiedTime().toMillis();
        Object nowKey = attributes.fileKey();
        if (offset >= 0 && nowSize == size && nowModified == modified && Objects.equals(nowKey, fileKey)) {
            return Update.NONE;
        }

        FileChannel opened;
        try {
            opened = FileChannel.open(path, StandardOpenOption.READ);
        } catch (NoSuchFileException e) {
            // Renamed away by a rotation between the look at its size and the open: as good as not there.
            return gone();
        }
        try (FileChannel channel = opened) {
            long length = channel.size();
            boolean start = offset < 0;
            if (!start) {
                byte[] now = read(channel, 0, (int) Math.min(HEAD, length));
                // Shorter than what was read, another file under the name, or other first bytes: replaced.
                boolean replaced = length < offset || !Objects.equals(nowKey, fileKey) || !samePrefix(now, head);
                if (replaced) {
                    start = true;
                }
            }
            size = nowSize;
            modified = nowModified;
            fileKey = nowKey;
            if (start) {
                return first(channel, length);
            }
            if (head.length < HEAD && length > head.length) {
                head = read(channel, 0, (int) Math.min(HEAD, length));
            }
            return next(channel, length, false, 0);
        }
    }

    /** The file is not there; the next look that finds one starts it over. */
    private Update gone() {
        boolean wasThere = offset >= 0;
        offset = -1;
        size = -1;
        return new Update(wasThere, true, Lists.of(), null, 0, 0, false);
    }

    /** The first look, or a look after the file was replaced: the encoding, and the end of the file. */
    private Update first(FileChannel channel, long length) throws IOException {
        head = read(channel, 0, (int) Math.min(HEAD, length));
        byte[] probe = read(channel, 0, (int) Math.min(PROBE, length));
        TextDecoding decoding = TextDecoding.detect(new BytesInput(probe));
        charset = decoding.charset();
        unit = charset.equals(StandardCharsets.UTF_16LE) || charset.equals(StandardCharsets.UTF_16BE) ? 2 : 1;
        bigEndian = charset.equals(StandardCharsets.UTF_16BE);

        long from = decoding.bomLength();
        long skipped = 0;
        if (length - from > tail) {
            long cut = length - tail;
            cut -= (cut - from) % unit;
            // Begin at a whole line: after the first line break past the cut.
            byte[] look = read(channel, cut, (int) Math.min(MAX_LINE * 2L, length - cut));
            int newline = nextNewline(look, 0);
            from = newline >= 0 ? cut + newline + unit : cut;
            skipped = from;
        }
        offset = from;
        return next(channel, length, true, skipped);
    }

    /** Whole lines from {@link #offset} on, and the unfinished one after them. */
    private Update next(FileChannel channel, long length, boolean reset, long skipped) throws IOException {
        long available = length - offset;
        if (available <= 0) {
            return new Update(reset, false, Lists.of(), null, skipped, length, false);
        }
        int count = (int) Math.min(available, MAX_READ);
        byte[] bytes = read(channel, offset, count);
        int end = lastNewlineEnd(bytes);
        boolean more = count < available;
        List<String> lines;
        String partial = null;
        if (end < 0) {
            // Not one whole line yet. A line longer than a whole read is cut where the read ends.
            if (more) {
                lines = split(decode(bytes, 0, bytes.length));
                offset += bytes.length;
            } else {
                lines = Lists.of();
                partial = trimPartial(decode(bytes, 0, bytes.length));
            }
        } else {
            lines = split(decode(bytes, 0, end));
            offset += end;
            if (end < bytes.length && !more) {
                partial = trimPartial(decode(bytes, end, bytes.length - end));
            }
        }
        return new Update(reset, false, lines, partial == null || partial.isEmpty() ? null : partial, skipped, length,
                more);
    }

    private String decode(byte[] bytes, int from, int length) {
        CharsetDecoder decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPLACE)
                .onUnmappableCharacter(CodingErrorAction.REPLACE);
        try {
            CharBuffer chars = decoder.decode(ByteBuffer.wrap(bytes, from, length));
            return chars.toString();
        } catch (java.nio.charset.CharacterCodingException e) {
            return new String(bytes, from, length, charset);
        }
    }

    /** Lines of decoded text, which ends with a line break; CR, LF and CRLF all end a line. */
    static List<String> split(String text) {
        if (text.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> lines = new ArrayList<>();
        int start = 0;
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                add(lines, text.substring(start, i));
                if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') {
                    i++;
                }
                start = i + 1;
            }
        }
        if (start < n) {
            add(lines, text.substring(start));
        }
        return lines;
    }

    private static void add(List<String> lines, String line) {
        if (line.length() <= MAX_LINE) {
            lines.add(line);
            return;
        }
        for (int from = 0; from < line.length(); from += MAX_LINE) {
            lines.add(line.substring(from, Math.min(line.length(), from + MAX_LINE)));
        }
    }

    /** A half-written character at the very end decodes to a replacement mark; it is not shown. */
    private static String trimPartial(String text) {
        String trimmed = text;
        while (trimmed.endsWith("�")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        while (trimmed.endsWith("\r")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    /** Just past the last line break, or -1; a CR on its own ends a line too, but not as the last byte. */
    private int lastNewlineEnd(byte[] bytes) {
        for (int i = bytes.length - unit; i >= 0; i -= unit) {
            if (isUnit(bytes, i, '\n')) {
                return i + unit;
            }
            if (isUnit(bytes, i, '\r') && i + unit < bytes.length) {
                return i + unit;
            }
        }
        return -1;
    }

    private int nextNewline(byte[] bytes, int from) {
        for (int i = from; i + unit <= bytes.length; i += unit) {
            if (isUnit(bytes, i, '\n')) {
                return i;
            }
        }
        return -1;
    }

    private boolean isUnit(byte[] bytes, int at, char c) {
        if (unit == 1) {
            return bytes[at] == c;
        }
        if (at + 1 >= bytes.length) {
            return false;
        }
        return bigEndian ? bytes[at] == 0 && bytes[at + 1] == c : bytes[at] == c && bytes[at + 1] == 0;
    }

    /** Whether the shorter of the two is where the longer one starts. */
    private static boolean samePrefix(byte[] a, byte[] b) {
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            if (a[i] != b[i]) {
                return false;
            }
        }
        return true;
    }

    private static byte[] read(FileChannel channel, long position, int length) throws IOException {
        byte[] bytes = new byte[Math.max(0, length)];
        int done = 0;
        while (done < bytes.length) {
            int n = channel.read(ByteBuffer.wrap(bytes, done, bytes.length - done), position + done);
            if (n < 0) {
                break;
            }
            done += n;
        }
        return done == bytes.length ? bytes : Arrays.copyOf(bytes, done);
    }
}
