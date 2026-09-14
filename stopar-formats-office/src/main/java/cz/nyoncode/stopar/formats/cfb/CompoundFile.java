package cz.nyoncode.stopar.formats.cfb;

import cz.nyoncode.stopar.core.annotation.Immutable;
import cz.nyoncode.stopar.core.annotation.NotThreadSafe;
import cz.nyoncode.stopar.core.annotation.Nullable;
import cz.nyoncode.stopar.core.io.LittleEndian;
import cz.nyoncode.stopar.core.io.RandomInput;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * An OLE2 compound file ([MS-CFB]) read over any {@link RandomInput}: a small file system of
 * storages and streams inside one file, which is what Word 97-2003, Excel 97-2003 and Outlook
 * messages are.
 *
 * <p>Every number in the file is checked before it is used: a sector outside the file, a chain
 * that loops back onto itself or a directory entry pointing nowhere ends as an
 * {@link IOException}, never as a hang or a gigantic allocation.
 */
@NotThreadSafe
public final class CompoundFile {

    private static final byte[] SIGNATURE = {
            (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};

    private static final int END_OF_CHAIN = -2;
    private static final int HEADER_DIFAT = 109;
    private static final int ENTRY_SIZE = 128;

    private final RandomInput input;
    private final int sectorSize;
    private final int miniSectorSize;
    private final long miniStreamCutoff;
    private final int[] fat;
    private final int[] miniFat;
    private final int[] miniStreamSectors;
    private final List<Entry> entries;

    private CompoundFile(RandomInput input, int sectorSize, int miniSectorSize, long miniStreamCutoff,
                         int[] fat, int[] miniFat, int[] miniStreamSectors, List<Entry> entries) {
        this.input = input;
        this.sectorSize = sectorSize;
        this.miniSectorSize = miniSectorSize;
        this.miniStreamCutoff = miniStreamCutoff;
        this.fat = fat;
        this.miniFat = miniFat;
        this.miniStreamSectors = miniStreamSectors;
        this.entries = entries;
    }

    /** Whether the input starts with the compound file signature. Says nothing about the rest. */
    public static boolean hasSignature(RandomInput input) throws IOException {
        if (input.length() < 512) {
            return false;
        }
        byte[] start = new byte[SIGNATURE.length];
        input.readFully(0, start, 0, start.length);
        for (int i = 0; i < SIGNATURE.length; i++) {
            if (start[i] != SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reads the header, the allocation tables and the directory.
     *
     * @throws IOException when the input is not a compound file or its structure is damaged
     */
    public static CompoundFile open(RandomInput input) throws IOException {
        if (!hasSignature(input)) {
            throw new IOException("Not a compound file");
        }
        byte[] header = new byte[512];
        input.readFully(0, header, 0, header.length);

        if (LittleEndian.u16(header, 0x1C) != 0xFFFE) {
            throw new IOException("Unknown byte order");
        }
        int sectorShift = LittleEndian.u16(header, 0x1E);
        if (sectorShift != 9 && sectorShift != 12) {
            throw new IOException("Unsupported sector size");
        }
        int miniSectorShift = LittleEndian.u16(header, 0x20);
        if (miniSectorShift < 1 || miniSectorShift >= sectorShift) {
            throw new IOException("Unsupported mini sector size");
        }
        int sectorSize = 1 << sectorShift;
        int perSector = sectorSize / 4;
        long fatSectorCount = LittleEndian.u32(header, 0x2C);
        int firstDirectory = LittleEndian.i32(header, 0x30);
        long cutoff = LittleEndian.u32(header, 0x38);
        int firstMiniFat = LittleEndian.i32(header, 0x3C);
        long miniFatSectorCount = LittleEndian.u32(header, 0x40);
        int firstDifat = LittleEndian.i32(header, 0x44);
        long difatSectorCount = LittleEndian.u32(header, 0x48);

        // Everything is bounded by what the file can physically hold.
        long sectorsInFile = (input.length() + sectorSize - 1) / sectorSize - 1;
        if (sectorsInFile <= 0 || fatSectorCount > sectorsInFile || difatSectorCount > sectorsInFile
                || miniFatSectorCount > sectorsInFile) {
            throw new IOException("Compound file header out of range");
        }

        // Which sectors hold the FAT: the first 109 are listed in the header, the rest in a chain of DIFAT sectors.
        int[] fatSectors = new int[(int) fatSectorCount];
        int known = 0;
        for (int i = 0; i < HEADER_DIFAT && known < fatSectors.length; i++) {
            fatSectors[known++] = LittleEndian.i32(header, 0x4C + i * 4);
        }
        int difat = firstDifat;
        BitSet seenDifat = new BitSet();
        byte[] sector = new byte[sectorSize];
        while (known < fatSectors.length) {
            if (difat < 0 || difat >= sectorsInFile || seenDifat.get(difat)) {
                throw new IOException("Damaged DIFAT chain");
            }
            seenDifat.set(difat);
            readSector(input, sectorSize, difat, sector);
            for (int i = 0; i < perSector - 1 && known < fatSectors.length; i++) {
                fatSectors[known++] = LittleEndian.i32(sector, i * 4);
            }
            difat = LittleEndian.i32(sector, (perSector - 1) * 4);
        }

        int[] fat = new int[(int) Math.min(Integer.MAX_VALUE - 8, fatSectorCount * perSector)];
        for (int i = 0; i < fatSectors.length; i++) {
            int at = fatSectors[i];
            if (at < 0 || at >= sectorsInFile) {
                throw new IOException("FAT sector out of range");
            }
            readSector(input, sectorSize, at, sector);
            for (int j = 0; j < perSector; j++) {
                fat[i * perSector + j] = LittleEndian.i32(sector, j * 4);
            }
        }

        // The directory: 128-byte entries in a chain of ordinary sectors.
        int[] directorySectors = chain(fat, firstDirectory, -1);
        if (directorySectors.length == 0) {
            throw new IOException("Empty directory");
        }
        List<Entry> entries = new ArrayList<>();
        byte[] block = new byte[sectorSize];
        for (int at : directorySectors) {
            readSector(input, sectorSize, at, block);
            for (int offset = 0; offset + ENTRY_SIZE <= sectorSize; offset += ENTRY_SIZE) {
                entries.add(Entry.parse(block, offset, entries.size(), sectorShift == 9));
            }
        }
        Entry root = entries.get(0);
        if (root.type != Entry.ROOT) {
            throw new IOException("Directory has no root entry");
        }

        int[] miniFat = new int[0];
        if (miniFatSectorCount > 0 && firstMiniFat >= 0) {
            int[] miniFatSectors = chain(fat, firstMiniFat, -1);
            miniFat = new int[miniFatSectors.length * perSector];
            for (int i = 0; i < miniFatSectors.length; i++) {
                readSector(input, sectorSize, miniFatSectors[i], sector);
                for (int j = 0; j < perSector; j++) {
                    miniFat[i * perSector + j] = LittleEndian.i32(sector, j * 4);
                }
            }
        }

        int[] miniStream = new int[0];
        if (root.size > 0) {
            if (root.size > input.length()) {
                throw new IOException("Mini stream larger than the file");
            }
            long needed = (root.size + sectorSize - 1) / sectorSize;
            if (needed > sectorsInFile) {
                throw new IOException("Mini stream larger than the file");
            }
            miniStream = chain(fat, root.startSector, (int) needed);
        }

        return new CompoundFile(input, sectorSize, 1 << miniSectorShift, cutoff, fat, miniFat, miniStream,
                Collections.unmodifiableList(entries));
    }

    private static void readSector(RandomInput input, int sectorSize, int sector, byte[] into) throws IOException {
        input.readFully(((long) sector + 1) * sectorSize, into, 0, sectorSize);
    }

    /**
     * Follows a chain of sectors through an allocation table.
     *
     * @param expected how many sectors the chain must yield at least, or -1 to take it to its end
     */
    private static int[] chain(int[] table, int start, int expected) throws IOException {
        int capacity = expected >= 0 ? expected : 16;
        int[] result = new int[Math.max(1, capacity)];
        int count = 0;
        BitSet seen = new BitSet();
        int current = start;
        while (current != END_OF_CHAIN && (expected < 0 || count < expected)) {
            if (current < 0 || current >= table.length || seen.get(current)) {
                throw new IOException("Damaged sector chain");
            }
            seen.set(current);
            if (count == result.length) {
                int[] grown = new int[result.length * 2];
                System.arraycopy(result, 0, grown, 0, count);
                result = grown;
            }
            result[count++] = current;
            current = table[current];
        }
        if (expected >= 0 && count < expected) {
            throw new IOException("Sector chain shorter than its stream");
        }
        int[] exact = new int[count];
        System.arraycopy(result, 0, exact, 0, count);
        return exact;
    }

    /** The root storage. */
    public Entry root() {
        return entries.get(0);
    }

    /**
     * The storages and streams directly inside a storage, in the order of the directory's tree.
     * Entries the tree points at wrongly are left out rather than followed.
     */
    public List<Entry> children(Entry storage) {
        List<Entry> result = new ArrayList<>();
        if (storage.type != Entry.ROOT && storage.type != Entry.STORAGE) {
            return result;
        }
        BitSet seen = new BitSet();
        Deque<Entry> stack = new ArrayDeque<>();
        Entry current = valid(storage.child, seen);
        while (current != null || !stack.isEmpty()) {
            while (current != null) {
                stack.push(current);
                current = valid(current.left, seen);
            }
            Entry visited = stack.pop();
            result.add(visited);
            current = valid(visited.right, seen);
        }
        return result;
    }

    private @Nullable Entry valid(int index, BitSet seen) {
        if (index <= 0 || index >= entries.size() || seen.get(index)) {
            return null;
        }
        Entry entry = entries.get(index);
        if (entry.type != Entry.STREAM && entry.type != Entry.STORAGE) {
            return null;
        }
        seen.set(index);
        return entry;
    }

    /** A child of a storage by name, compared without regard to case as the format does. */
    public @Nullable Entry child(Entry storage, String name) {
        for (Entry entry : children(storage)) {
            if (entry.name.equalsIgnoreCase(name)) {
                return entry;
            }
        }
        return null;
    }

    /** A child of the root storage by name. */
    public @Nullable Entry find(String name) {
        return child(root(), name);
    }

    /**
     * The whole content of a stream.
     *
     * @throws IOException when the stream is larger than {@code limit} or its sectors are damaged
     */
    public byte[] read(Entry stream, int limit) throws IOException {
        if (stream.type != Entry.STREAM) {
            throw new IOException("Not a stream: " + stream.name);
        }
        if (stream.size > limit || stream.size > input.length()) {
            throw new IOException("Stream too large: " + stream.name);
        }
        int size = (int) stream.size;
        byte[] data = new byte[size];
        if (size == 0) {
            return data;
        }
        if (stream.size < miniStreamCutoff) {
            int count = (size + miniSectorSize - 1) / miniSectorSize;
            int[] sectors = chain(miniFat, stream.startSector, count);
            for (int i = 0; i < count; i++) {
                int length = Math.min(miniSectorSize, size - i * miniSectorSize);
                readMini(sectors[i], data, i * miniSectorSize, length);
            }
        } else {
            int count = (size + sectorSize - 1) / sectorSize;
            int[] sectors = chain(fat, stream.startSector, count);
            for (int i = 0; i < count; i++) {
                int length = Math.min(sectorSize, size - i * sectorSize);
                input.readFully(((long) sectors[i] + 1) * sectorSize, data, i * sectorSize, length);
            }
        }
        return data;
    }

    /** A mini sector lives inside the mini stream, which is itself an ordinary chain of sectors. */
    private void readMini(int miniSector, byte[] into, int offset, int length) throws IOException {
        long position = (long) miniSector * miniSectorSize;
        int done = 0;
        while (done < length) {
            long at = position + done;
            long index = at / sectorSize;
            if (index >= miniStreamSectors.length) {
                throw new IOException("Mini sector outside the mini stream");
            }
            int within = (int) (at % sectorSize);
            int n = Math.min(length - done, sectorSize - within);
            input.readFully(((long) miniStreamSectors[(int) index] + 1) * sectorSize + within, into, offset + done, n);
            done += n;
        }
    }

    /** One entry of the directory: a storage, a stream or the root. */
    @Immutable
    public static final class Entry {
        static final int STORAGE = 1;
        static final int STREAM = 2;
        static final int ROOT = 5;

        private final String name;
        private final int type;
        private final int left;
        private final int right;
        private final int child;
        private final int startSector;
        private final long size;
        private final int index;

        private Entry(String name, int type, int left, int right, int child, int startSector, long size, int index) {
            this.name = name;
            this.type = type;
            this.left = left;
            this.right = right;
            this.child = child;
            this.startSector = startSector;
            this.size = size;
            this.index = index;
        }

        static Entry parse(byte[] data, int offset, int index, boolean version3) {
            int nameBytes = LittleEndian.u16(data, offset + 0x40);
            int chars = Math.max(0, Math.min(32, nameBytes / 2) - 1);
            StringBuilder name = new StringBuilder(chars);
            for (int i = 0; i < chars; i++) {
                char c = (char) LittleEndian.u16(data, offset + i * 2);
                if (c == 0) {
                    break;
                }
                name.append(c);
            }
            int type = LittleEndian.u8(data, offset + 0x42);
            // Version 3 files leave the high half of the size undefined; some writers put garbage there.
            long size = version3 ? LittleEndian.u32(data, offset + 0x78) : LittleEndian.i64(data, offset + 0x78);
            return new Entry(name.toString(), type,
                    LittleEndian.i32(data, offset + 0x44),
                    LittleEndian.i32(data, offset + 0x48),
                    LittleEndian.i32(data, offset + 0x4C),
                    LittleEndian.i32(data, offset + 0x74),
                    size < 0 ? Long.MAX_VALUE : size,
                    index);
        }

        public String name() {
            return name;
        }

        public boolean isStream() {
            return type == STREAM;
        }

        public boolean isStorage() {
            return type == STORAGE || type == ROOT;
        }

        /** Size in bytes; only meaningful for a stream. */
        public long size() {
            return size;
        }

        /** Position in the directory. */
        public int index() {
            return index;
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
