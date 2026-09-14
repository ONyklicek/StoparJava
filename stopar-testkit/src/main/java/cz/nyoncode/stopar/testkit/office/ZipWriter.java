package cz.nyoncode.stopar.testkit.office;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

/**
 * Writes a ZIP archive by hand, so a test can have what {@code java.util.zip} will not write: an entry
 * flagged as locked with a password, or stored and packed entries side by side.
 */
public final class ZipWriter {

    private static final class Item {
        final String name;
        final byte[] data;
        final boolean deflate;
        final boolean encrypted;

        Item(String name, byte[] data, boolean deflate, boolean encrypted) {
            this.name = name;
            this.data = data;
            this.deflate = deflate;
            this.encrypted = encrypted;
        }
    }

    private final List<Item> items = new ArrayList<>();

    /** A packed entry. */
    public ZipWriter add(String name, byte[] data) {
        items.add(new Item(name, data, true, false));
        return this;
    }

    /** A packed entry holding UTF-8 text. */
    public ZipWriter add(String name, String text) {
        return add(name, text.getBytes(StandardCharsets.UTF_8));
    }

    /** An entry stored as it is. */
    public ZipWriter stored(String name, byte[] data) {
        items.add(new Item(name, data, false, false));
        return this;
    }

    /** An entry marked as needing a password. Its bytes are stored as given, as if they were ciphered. */
    public ZipWriter encrypted(String name, byte[] data) {
        items.add(new Item(name, data, false, true));
        return this;
    }

    /** A folder entry. */
    public ZipWriter folder(String name) {
        items.add(new Item(name.endsWith("/") ? name : name + "/", new byte[0], false, false));
        return this;
    }

    public byte[] build() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream directory = new ByteArrayOutputStream();
        for (Item item : items) {
            byte[] name = item.name.getBytes(StandardCharsets.UTF_8);
            CRC32 crc = new CRC32();
            crc.update(item.data);
            byte[] packed = item.deflate ? deflate(item.data) : item.data;
            int method = item.deflate ? 8 : 0;
            int flags = 0x0800 | (item.encrypted ? 1 : 0);
            int offset = out.size();

            Bytes.u32(out, 0x04034b50);
            Bytes.u16(out, 20);
            Bytes.u16(out, flags);
            Bytes.u16(out, method);
            Bytes.u16(out, 0);
            Bytes.u16(out, 0x21);
            Bytes.u32(out, (int) crc.getValue());
            Bytes.u32(out, packed.length);
            Bytes.u32(out, item.data.length);
            Bytes.u16(out, name.length);
            Bytes.u16(out, 0);
            out.write(name, 0, name.length);
            out.write(packed, 0, packed.length);

            Bytes.u32(directory, 0x02014b50);
            Bytes.u16(directory, 20);
            Bytes.u16(directory, 20);
            Bytes.u16(directory, flags);
            Bytes.u16(directory, method);
            Bytes.u16(directory, 0);
            Bytes.u16(directory, 0x21);
            Bytes.u32(directory, (int) crc.getValue());
            Bytes.u32(directory, packed.length);
            Bytes.u32(directory, item.data.length);
            Bytes.u16(directory, name.length);
            Bytes.u16(directory, 0);
            Bytes.u16(directory, 0);
            Bytes.u16(directory, 0);
            Bytes.u16(directory, 0);
            Bytes.u32(directory, 0);
            Bytes.u32(directory, offset);
            directory.write(name, 0, name.length);
        }
        int directoryOffset = out.size();
        byte[] central = directory.toByteArray();
        out.write(central, 0, central.length);
        Bytes.u32(out, 0x06054b50);
        Bytes.u16(out, 0);
        Bytes.u16(out, 0);
        Bytes.u16(out, items.size());
        Bytes.u16(out, items.size());
        Bytes.u32(out, central.length);
        Bytes.u32(out, directoryOffset);
        Bytes.u16(out, 0);
        return out.toByteArray();
    }

    private static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION, true);
        try {
            deflater.setInput(data);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            while (!deflater.finished()) {
                int n = deflater.deflate(chunk);
                out.write(chunk, 0, n);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }
}
