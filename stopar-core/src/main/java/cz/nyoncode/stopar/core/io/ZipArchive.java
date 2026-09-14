package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.util.Charsets;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/**
 * A ZIP archive read from its central directory, over any {@link RandomInput}.
 *
 * <p>{@code java.util.zip.ZipFile} only opens files on disk and does not say which entries are
 * locked with a password; {@code ZipInputStream} cannot see the central directory at all. This
 * reader does both: an entry copied out of an archive is opened like a file, and the
 * "needs a password" flag comes straight from the table of contents, so a locked entry is
 * reported instead of being decoded into nonsense that answers searches.
 */
@NotThreadSafe
public final class ZipArchive {

    private static final int END_OF_DIRECTORY = 0x06054b50;
    private static final int ZIP64_LOCATOR = 0x07064b50;
    private static final int ZIP64_END = 0x06064b50;
    private static final int DIRECTORY_ENTRY = 0x02014b50;
    private static final int LOCAL_HEADER = 0x04034b50;

    private final RandomInput input;
    private final List<Entry> entries;
    private final Map<String, Entry> byName;

    private ZipArchive(RandomInput input, List<Entry> entries) {
        this.input = input;
        this.entries = Collections.unmodifiableList(entries);
        this.byName = new HashMap<>();
        for (Entry entry : entries) {
            byName.putIfAbsent(entry.fullName, entry);
        }
    }

    /**
     * Reads the table of contents.
     *
     * @throws IOException when the data is not a ZIP archive or its directory is damaged
     */
    public static ZipArchive open(RandomInput input) throws IOException {
        long size = input.length();
        if (size < 22) {
            throw new IOException("Not a ZIP archive");
        }
        int tail = (int) Math.min(size, 22 + 0xFFFF);
        byte[] buffer = new byte[tail];
        input.readFully(size - tail, buffer, 0, tail);

        int end = -1;
        for (int i = tail - 22; i >= 0; i--) {
            if (LittleEndian.i32(buffer, i) == END_OF_DIRECTORY) {
                end = i;
                break;
            }
        }
        if (end < 0) {
            throw new IOException("Not a ZIP archive");
        }

        long count = LittleEndian.u16(buffer, end + 10);
        long directorySize = LittleEndian.u32(buffer, end + 12);
        long directoryOffset = LittleEndian.u32(buffer, end + 16);

        if ((count == 0xFFFF || directoryOffset == 0xFFFFFFFFL || directorySize == 0xFFFFFFFFL) && end >= 20
                && LittleEndian.i32(buffer, end - 20) == ZIP64_LOCATOR) {
            long zip64End = LittleEndian.i64(buffer, end - 20 + 8);
            byte[] record = new byte[56];
            input.readFully(zip64End, record, 0, record.length);
            if (LittleEndian.i32(record, 0) != ZIP64_END) {
                throw new IOException("Damaged ZIP64 directory");
            }
            count = LittleEndian.i64(record, 32);
            directorySize = LittleEndian.i64(record, 40);
            directoryOffset = LittleEndian.i64(record, 48);
        }

        // An archive with something prepended (a self-extractor) has its offsets shifted by that much.
        long directoryEnd = size - tail + end;
        long shift = 0;
        if (directoryOffset + directorySize < directoryEnd && directorySize > 0) {
            shift = directoryEnd - (directoryOffset + directorySize);
        }
        if (directoryOffset + shift < 0 || directoryOffset + shift + directorySize > size || count < 0
                || directorySize > Integer.MAX_VALUE) {
            throw new IOException("ZIP directory out of range");
        }

        byte[] directory = new byte[(int) directorySize];
        input.readFully(directoryOffset + shift, directory, 0, directory.length);

        List<Entry> entries = new ArrayList<>();
        int p = 0;
        while (entries.size() < count && p + 46 <= directory.length) {
            if (LittleEndian.i32(directory, p) != DIRECTORY_ENTRY) {
                throw new IOException("Damaged ZIP directory");
            }
            int flags = LittleEndian.u16(directory, p + 8);
            int method = LittleEndian.u16(directory, p + 10);
            long compressed = LittleEndian.u32(directory, p + 20);
            long uncompressed = LittleEndian.u32(directory, p + 24);
            int nameLength = LittleEndian.u16(directory, p + 28);
            int extraLength = LittleEndian.u16(directory, p + 30);
            int commentLength = LittleEndian.u16(directory, p + 32);
            long localOffset = LittleEndian.u32(directory, p + 42);
            if (p + 46 + nameLength + extraLength + commentLength > directory.length) {
                throw new IOException("Damaged ZIP directory");
            }
            String name = decodeName(directory, p + 46, nameLength, (flags & 0x800) != 0);

            // ZIP64 extra field: the values that did not fit are there, in this order.
            int extra = p + 46 + nameLength;
            int extraEnd = extra + extraLength;
            while (extra + 4 <= extraEnd) {
                int id = LittleEndian.u16(directory, extra);
                int length = LittleEndian.u16(directory, extra + 2);
                if (id == 0x0001) {
                    int q = extra + 4;
                    int stop = Math.min(extraEnd, q + length);
                    if (uncompressed == 0xFFFFFFFFL && q + 8 <= stop) {
                        uncompressed = LittleEndian.i64(directory, q);
                        q += 8;
                    }
                    if (compressed == 0xFFFFFFFFL && q + 8 <= stop) {
                        compressed = LittleEndian.i64(directory, q);
                        q += 8;
                    }
                    if (localOffset == 0xFFFFFFFFL && q + 8 <= stop) {
                        localOffset = LittleEndian.i64(directory, q);
                    }
                }
                extra += 4 + length;
            }

            entries.add(new Entry(name, flags, method, compressed, uncompressed, localOffset + shift));
            p += 46 + nameLength + extraLength + commentLength;
        }
        return new ZipArchive(input, entries);
    }

    /** UTF-8 when the archive says so; otherwise UTF-8 if it decodes cleanly, the DOS code page if not. */
    private static String decodeName(byte[] data, int offset, int length, boolean utf8) {
        if (utf8) {
            return new String(data, offset, length, StandardCharsets.UTF_8);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data, offset, length)).toString();
        } catch (CharacterCodingException e) {
            return new String(data, offset, length, Charsets.OEM);
        }
    }

    /** Every entry in the order of the table of contents. */
    public List<Entry> entries() {
        return entries;
    }

    /** The entry with exactly this path, or null. */
    public @Nullable Entry entry(String fullName) {
        return byName.get(fullName);
    }

    /**
     * The unpacked content of an entry.
     *
     * @throws IOException for a locked entry, an unsupported compression method or damaged data
     */
    public InputStream open(Entry entry) throws IOException {
        if (entry.isEncrypted()) {
            throw new IOException("Entry is encrypted");
        }
        byte[] header = new byte[30];
        input.readFully(entry.localOffset, header, 0, header.length);
        if (LittleEndian.i32(header, 0) != LOCAL_HEADER) {
            throw new IOException("Damaged ZIP entry");
        }
        long data = entry.localOffset + 30 + LittleEndian.u16(header, 26) + LittleEndian.u16(header, 28);
        InputStream raw = input.stream(data, entry.compressedSize);
        switch (entry.method) {
            case 0:
                return raw;
            case 8:
                // The raw inflater wants one extra byte past the end of the data to finish.
                InputStream padded = new SequenceInputStream(raw, new ByteArrayInputStream(new byte[1]));
                return new OwnedInflaterStream(padded);
            default:
                throw new IOException("Unsupported ZIP compression method " + entry.method);
        }
    }

    /** The whole entry in memory, refusing more than {@code limit} bytes. */
    public byte[] read(Entry entry, long limit) throws IOException {
        if (entry.size > limit) {
            throw new IOException("Entry larger than " + limit + " bytes");
        }
        try (InputStream in = open(entry)) {
            return BytesInput.copyOf(in, limit).readAll(Integer.MAX_VALUE);
        }
    }

    /** One entry of the table of contents. */
    @Immutable
    public static final class Entry {
        private final String fullName;
        private final int flags;
        private final int method;
        private final long compressedSize;
        private final long size;
        private final long localOffset;

        Entry(String fullName, int flags, int method, long compressedSize, long size, long localOffset) {
            this.fullName = fullName;
            this.flags = flags;
            this.method = method;
            this.compressedSize = compressedSize;
            this.size = size;
            this.localOffset = localOffset;
        }

        /** The path inside the archive, with forward slashes. */
        public String fullName() {
            return fullName;
        }

        /** The last segment of the path; empty for a folder. */
        public String name() {
            int slash = Math.max(fullName.lastIndexOf('/'), fullName.lastIndexOf('\\'));
            return fullName.substring(slash + 1);
        }

        /** Unpacked size as the directory declares it. */
        public long size() {
            return size;
        }

        public boolean isDirectory() {
            return fullName.endsWith("/") || fullName.endsWith("\\");
        }

        /** The lowest flag bit: "this needs a password". */
        public boolean isEncrypted() {
            return (flags & 1) != 0;
        }

        @Override
        public String toString() {
            return fullName;
        }
    }

    /** Ends its inflater on close; the JDK stream only does that for an inflater it created itself. */
    private static final class OwnedInflaterStream extends InflaterInputStream {
        private boolean closed;

        OwnedInflaterStream(InputStream in) {
            super(in, new Inflater(true), 65536);
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                closed = true;
                inf.end();
                super.close();
            }
        }
    }
}
