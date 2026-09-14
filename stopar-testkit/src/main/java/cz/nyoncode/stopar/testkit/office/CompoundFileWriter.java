package cz.nyoncode.stopar.testkit.office;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Writes an OLE2 compound file: storages and streams, streams under 4096 bytes in the mini stream, the
 * directory as a balanced tree, and DIFAT sectors once the FAT outgrows the 109 places in the header.
 * 512-byte sectors (version 3) by default, 4096-byte ones (version 4) on request.
 */
public final class CompoundFileWriter {

    private static final int FREE = -1;
    private static final int END_OF_CHAIN = -2;
    private static final int FAT_SECTOR = -3;
    private static final int DIFAT_SECTOR = -4;
    private static final int CUTOFF = 4096;
    private static final int MINI = 64;

    private final int sectorSize;
    private final Storage root = new Storage("Root Entry");

    public CompoundFileWriter() {
        this(512);
    }

    private CompoundFileWriter(int sectorSize) {
        this.sectorSize = sectorSize;
    }

    /** A version 4 file with 4096-byte sectors. */
    public static CompoundFileWriter version4() {
        return new CompoundFileWriter(4096);
    }

    /** A stream in the root storage. */
    public CompoundFileWriter stream(String name, byte[] data) {
        root.stream(name, data);
        return this;
    }

    /** A storage in the root storage. */
    public Storage storage(String name) {
        return root.storage(name);
    }

    /** A storage and what is in it. */
    public static final class Storage {
        final String name;
        final byte[] data;
        final boolean isStorage;
        final List<Storage> children = new ArrayList<>();
        int index;
        int left = FREE;
        int right = FREE;
        int child = FREE;
        int start = END_OF_CHAIN;

        Storage(String name) {
            this(name, new byte[0], true);
        }

        private Storage(String name, byte[] data, boolean isStorage) {
            this.name = name;
            this.data = data;
            this.isStorage = isStorage;
        }

        public Storage stream(String name, byte[] data) {
            children.add(new Storage(name, data, false));
            return this;
        }

        public Storage storage(String name) {
            Storage storage = new Storage(name);
            children.add(storage);
            return storage;
        }
    }

    private static final Comparator<Storage> ORDER = (a, b) -> a.name.length() != b.name.length()
            ? Integer.compare(a.name.length(), b.name.length())
            : a.name.toUpperCase(Locale.ROOT).compareTo(b.name.toUpperCase(Locale.ROOT));

    public byte[] build() {
        List<Storage> entries = new ArrayList<>();
        entries.add(root);
        root.index = 0;
        tree(root, entries);

        // Mini stream and its allocation table.
        ByteArrayOutputStream mini = new ByteArrayOutputStream();
        List<Integer> miniFat = new ArrayList<>();
        List<Storage> big = new ArrayList<>();
        for (Storage entry : entries) {
            if (entry.isStorage || entry.data.length == 0) {
                continue;
            }
            if (entry.data.length < CUTOFF) {
                entry.start = miniFat.size();
                int count = (entry.data.length + MINI - 1) / MINI;
                for (int i = 0; i < count; i++) {
                    miniFat.add(i == count - 1 ? END_OF_CHAIN : miniFat.size() + 1);
                }
                mini.write(entry.data, 0, entry.data.length);
                for (int i = entry.data.length; i < count * MINI; i++) {
                    mini.write(0);
                }
            } else {
                big.add(entry);
            }
        }
        byte[] miniStream = mini.toByteArray();

        int perSector = sectorSize / 4;
        int directorySectors = ceil(entries.size() * 128, sectorSize);
        int miniFatSectors = ceil(miniFat.size() * 4, sectorSize);
        int miniStreamSectors = ceil(miniStream.length, sectorSize);
        int bigSectors = 0;
        for (Storage entry : big) {
            bigSectors += ceil(entry.data.length, sectorSize);
        }
        int dataSectors = directorySectors + miniFatSectors + miniStreamSectors + bigSectors;
        int fatSectors = 0;
        int difatSectors = 0;
        while (true) {
            int total = dataSectors + fatSectors + difatSectors;
            int neededFat = ceil(total, perSector);
            int neededDifat = neededFat > 109 ? ceil(neededFat - 109, perSector - 1) : 0;
            if (neededFat == fatSectors && neededDifat == difatSectors) {
                break;
            }
            fatSectors = neededFat;
            difatSectors = neededDifat;
        }

        int[] fat = new int[fatSectors * perSector];
        Arrays.fill(fat, FREE);
        int next = 0;
        for (int i = 0; i < fatSectors; i++) {
            fat[next++] = FAT_SECTOR;
        }
        int firstDifat = difatSectors > 0 ? next : END_OF_CHAIN;
        for (int i = 0; i < difatSectors; i++) {
            fat[next++] = DIFAT_SECTOR;
        }
        int firstDirectory = chain(fat, next, directorySectors);
        next += directorySectors;
        int firstMiniFat = miniFatSectors > 0 ? chain(fat, next, miniFatSectors) : END_OF_CHAIN;
        next += miniFatSectors;
        root.start = miniStreamSectors > 0 ? chain(fat, next, miniStreamSectors) : END_OF_CHAIN;
        next += miniStreamSectors;
        for (Storage entry : big) {
            int count = ceil(entry.data.length, sectorSize);
            entry.start = chain(fat, next, count);
            next += count;
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        // header
        byte[] header = new byte[sectorSize];
        byte[] signature = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};
        System.arraycopy(signature, 0, header, 0, 8);
        Bytes.put16(header, 0x18, 0x3E);
        Bytes.put16(header, 0x1A, sectorSize == 512 ? 3 : 4);
        Bytes.put16(header, 0x1C, 0xFFFE);
        Bytes.put16(header, 0x1E, sectorSize == 512 ? 9 : 12);
        Bytes.put16(header, 0x20, 6);
        Bytes.put32(header, 0x28, sectorSize == 512 ? 0 : directorySectors);
        Bytes.put32(header, 0x2C, fatSectors);
        Bytes.put32(header, 0x30, firstDirectory);
        Bytes.put32(header, 0x38, CUTOFF);
        Bytes.put32(header, 0x3C, firstMiniFat);
        Bytes.put32(header, 0x40, miniFatSectors);
        Bytes.put32(header, 0x44, firstDifat);
        Bytes.put32(header, 0x48, difatSectors);
        for (int i = 0; i < 109; i++) {
            Bytes.put32(header, 0x4C + i * 4, i < fatSectors ? i : FREE);
        }
        out.write(header, 0, header.length);

        // FAT
        for (int value : fat) {
            Bytes.u32(out, value);
        }
        // DIFAT: the FAT sectors beyond the first 109, and the next DIFAT sector at the end of each
        int listed = 109;
        for (int d = 0; d < difatSectors; d++) {
            for (int i = 0; i < perSector - 1; i++) {
                Bytes.u32(out, listed < fatSectors ? listed++ : FREE);
            }
            Bytes.u32(out, d + 1 < difatSectors ? fatSectors + d + 1 : END_OF_CHAIN);
        }
        // directory
        ByteArrayOutputStream directory = new ByteArrayOutputStream();
        for (Storage entry : entries) {
            writeEntry(directory, entry, entry == root ? miniStream.length : entry.data.length);
        }
        while (directory.size() % sectorSize != 0) {
            writeEmptyEntry(directory);
        }
        byte[] directoryBytes = directory.toByteArray();
        out.write(directoryBytes, 0, directoryBytes.length);
        // mini FAT
        ByteArrayOutputStream miniFatBytes = new ByteArrayOutputStream();
        for (int value : miniFat) {
            Bytes.u32(miniFatBytes, value);
        }
        padded(out, miniFatBytes.toByteArray(), FREE);
        padded(out, miniStream, 0);
        for (Storage entry : big) {
            padded(out, entry.data, 0);
        }
        return out.toByteArray();
    }

    private void padded(ByteArrayOutputStream out, byte[] data, int fill) {
        out.write(data, 0, data.length);
        int rest = data.length % sectorSize == 0 ? 0 : sectorSize - data.length % sectorSize;
        for (int i = 0; i < rest; i++) {
            out.write(fill);
        }
    }

    private static int chain(int[] fat, int first, int count) {
        for (int i = 0; i < count; i++) {
            fat[first + i] = i == count - 1 ? END_OF_CHAIN : first + i + 1;
        }
        return count == 0 ? END_OF_CHAIN : first;
    }

    private static int ceil(int value, int unit) {
        return (value + unit - 1) / unit;
    }

    /** Numbers the children of a storage and links them as a balanced binary tree. */
    private static void tree(Storage storage, List<Storage> entries) {
        List<Storage> sorted = new ArrayList<>(storage.children);
        sorted.sort(ORDER);
        for (Storage child : sorted) {
            child.index = entries.size();
            entries.add(child);
        }
        storage.child = link(sorted, 0, sorted.size() - 1);
        for (Storage child : sorted) {
            if (child.isStorage) {
                tree(child, entries);
            }
        }
    }

    private static int link(List<Storage> sorted, int from, int to) {
        if (from > to) {
            return FREE;
        }
        int middle = (from + to) >>> 1;
        Storage node = sorted.get(middle);
        node.left = link(sorted, from, middle - 1);
        node.right = link(sorted, middle + 1, to);
        return node.index;
    }

    private static void writeEntry(ByteArrayOutputStream out, Storage entry, int size) {
        byte[] bytes = new byte[128];
        String name = entry.name.length() > 31 ? entry.name.substring(0, 31) : entry.name;
        for (int i = 0; i < name.length(); i++) {
            Bytes.put16(bytes, i * 2, name.charAt(i));
        }
        Bytes.put16(bytes, 0x40, (name.length() + 1) * 2);
        bytes[0x42] = (byte) (entry.index == 0 ? 5 : entry.isStorage ? 1 : 2);
        bytes[0x43] = 1;
        Bytes.put32(bytes, 0x44, entry.left);
        Bytes.put32(bytes, 0x48, entry.right);
        Bytes.put32(bytes, 0x4C, entry.child);
        Bytes.put32(bytes, 0x74, entry.isStorage && entry.index != 0 ? 0 : entry.start);
        Bytes.put32(bytes, 0x78, size);
        out.write(bytes, 0, bytes.length);
    }

    private static void writeEmptyEntry(ByteArrayOutputStream out) {
        byte[] bytes = new byte[128];
        Bytes.put32(bytes, 0x44, FREE);
        Bytes.put32(bytes, 0x48, FREE);
        Bytes.put32(bytes, 0x4C, FREE);
        out.write(bytes, 0, bytes.length);
    }
}
