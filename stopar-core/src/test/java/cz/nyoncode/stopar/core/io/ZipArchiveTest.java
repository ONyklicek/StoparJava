package cz.nyoncode.stopar.core.io;

import cz.nyoncode.stopar.core.testing.Searches;
import cz.nyoncode.stopar.core.util.Charsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The ZIP reader over archives written by {@link ZipOutputStream}, some of them patched by hand. */
class ZipArchiveTest {

    @TempDir
    Path temp;

    private static final String CZECH = "Zákazka Řezáč, žluťoučký kůň";

    /** One entry to write: name, content, and whether it is stored rather than deflated. */
    private static final class Part {
        final String name;
        final byte[] content;
        final boolean stored;

        Part(String name, String content, boolean stored) {
            this.name = name;
            this.content = content.getBytes(StandardCharsets.UTF_8);
            this.stored = stored;
        }
    }

    private static byte[] zip(Charset names, Part... parts) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, names)) {
            for (Part part : parts) {
                ZipEntry entry = new ZipEntry(part.name);
                if (part.stored) {
                    CRC32 crc = new CRC32();
                    crc.update(part.content);
                    entry.setMethod(ZipEntry.STORED);
                    entry.setSize(part.content.length);
                    entry.setCompressedSize(part.content.length);
                    entry.setCrc(crc.getValue());
                }
                zip.putNextEntry(entry);
                zip.write(part.content);
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static byte[] zip(Part... parts) throws IOException {
        return zip(StandardCharsets.UTF_8, parts);
    }

    private static String text(InputStream in) throws IOException {
        try (InputStream stream = in) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int n;
            while ((n = stream.read(buffer)) > 0) {
                bytes.write(buffer, 0, n);
            }
            return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> names(ZipArchive archive) {
        List<String> names = new ArrayList<>();
        for (ZipArchive.Entry entry : archive.entries()) {
            names.add(entry.fullName());
        }
        return names;
    }

    /** Offset of the end-of-directory record. */
    private static int endOfDirectory(byte[] zip) {
        for (int i = zip.length - 22; i >= 0; i--) {
            if (LittleEndian.i32(zip, i) == 0x06054b50) {
                return i;
            }
        }
        throw new AssertionError("no end of directory");
    }

    /** Sets or clears flag bits of one entry in the central directory. */
    private static byte[] patchFlags(byte[] zip, String name, int set, int clear) {
        byte[] patched = zip.clone();
        int end = endOfDirectory(patched);
        int p = (int) LittleEndian.u32(patched, end + 16);
        int count = LittleEndian.u16(patched, end + 10);
        for (int i = 0; i < count; i++) {
            int nameLength = LittleEndian.u16(patched, p + 28);
            String entry = new String(patched, p + 46, nameLength, StandardCharsets.ISO_8859_1);
            if (entry.equals(name)) {
                int flags = (LittleEndian.u16(patched, p + 8) | set) & ~clear;
                patched[p + 8] = (byte) flags;
                patched[p + 9] = (byte) (flags >> 8);
                return patched;
            }
            p += 46 + nameLength + LittleEndian.u16(patched, p + 30) + LittleEndian.u16(patched, p + 32);
        }
        throw new AssertionError(name + " not in the directory");
    }

    @Test
    @DisplayName("Reads stored and deflated entries alike")
    void readsStoredAndDeflatedEntries() throws IOException {
        StringBuilder lines = new StringBuilder();
        for (int i = 0; i < 5000; i++) {
            lines.append("radek ").append(i).append(" zakazka 4471\n");
        }
        byte[] bytes = zip(new Part("ulozeny.txt", CZECH, true), new Part("slozka/", "", true),
                new Part("slozka/zabaleny.txt", lines.toString(), false));

        ZipArchive archive = ZipArchive.open(new BytesInput(bytes));

        assertEquals(Arrays.asList("ulozeny.txt", "slozka/", "slozka/zabaleny.txt"), names(archive));
        ZipArchive.Entry stored = Objects.requireNonNull(archive.entry("ulozeny.txt"));
        ZipArchive.Entry deflated = Objects.requireNonNull(archive.entry("slozka/zabaleny.txt"));
        assertEquals(CZECH, text(archive.open(stored)));
        assertEquals(lines.toString(), text(archive.open(deflated)));
        assertEquals(lines.toString(), new String(archive.read(deflated, 10_000_000), StandardCharsets.UTF_8));
        assertEquals(lines.length(), deflated.size());
        assertEquals("zabaleny.txt", deflated.name());
        assertFalse(deflated.isDirectory());
        assertTrue(Objects.requireNonNull(archive.entry("slozka/")).isDirectory());
        assertFalse(stored.isEncrypted());
        assertNull(archive.entry("neni.txt"));
    }

    @Test
    @DisplayName("Reads an archive from a file as well as from memory")
    void readsAnArchiveFromAFile() throws IOException {
        Path path = Searches.write(temp.resolve("archiv.zip"), zip(new Part("a.txt", CZECH, false)));

        try (FileInput input = new FileInput(path)) {
            ZipArchive archive = ZipArchive.open(input);
            assertEquals(CZECH, text(archive.open(archive.entries().get(0))));
        }
    }

    @Test
    @DisplayName("Refuses to unpack more than the limit")
    void refusesToUnpackMoreThanTheLimit() throws IOException {
        ZipArchive archive = ZipArchive.open(new BytesInput(zip(new Part("a.txt", CZECH, false))));

        assertThrows(IOException.class, () -> archive.read(archive.entries().get(0), 5));
    }

    /**
     * The "needs a password" bit comes from the table of contents, so a locked entry is reported
     * instead of being decoded into nonsense that answers searches.
     */
    @Test
    @DisplayName("An entry locked with a password is recognised and not opened")
    void anEncryptedEntryIsDetected() throws IOException {
        byte[] bytes = patchFlags(zip(new Part("tajne.txt", "tajne", false), new Part("volne.txt", "volne", false)),
                "tajne.txt", 1, 0);

        ZipArchive archive = ZipArchive.open(new BytesInput(bytes));
        ZipArchive.Entry locked = Objects.requireNonNull(archive.entry("tajne.txt"));

        assertTrue(locked.isEncrypted());
        assertFalse(Objects.requireNonNull(archive.entry("volne.txt")).isEncrypted());
        assertThrows(IOException.class, () -> archive.open(locked));
        assertEquals("volne", text(archive.open(Objects.requireNonNull(archive.entry("volne.txt")))));
    }

    @Test
    @DisplayName("Names flagged as UTF-8 are read as UTF-8")
    void utf8NamesAreRead() throws IOException {
        ZipArchive archive = ZipArchive.open(new BytesInput(zip(new Part("Zakázky/Řezáč.txt", "x", false))));

        assertEquals("Zakázky/Řezáč.txt", archive.entries().get(0).fullName());
        assertEquals("Řezáč.txt", archive.entries().get(0).name());
    }

    @Test
    @DisplayName("UTF-8 names without the flag are still read as UTF-8")
    void utf8NamesWithoutTheFlagAreRead() throws IOException {
        byte[] bytes = zip(new Part("Řezáč.txt", "x", false));
        String raw = new String("Řezáč.txt".getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
        byte[] unflagged = patchFlags(bytes, raw, 0, 0x800);

        assertEquals("Řezáč.txt", ZipArchive.open(new BytesInput(unflagged)).entries().get(0).fullName());
    }

    /** Czech Windows writes entry names in the DOS code page, with no flag to say so. */
    @Test
    @DisplayName("Names in the Czech DOS code page are read as such")
    void cp852NamesAreRead() throws IOException {
        Charset cp852 = Charsets.tryFind("IBM852");
        assumeTrue(cp852 != null && Charsets.OEM.equals(cp852), "IBM852 is not available in this runtime");

        byte[] bytes = zip(cp852, new Part("Zákazka Řezáč.txt", CZECH, false));

        ZipArchive archive = ZipArchive.open(new BytesInput(bytes));
        ZipArchive.Entry entry = archive.entries().get(0);
        assertEquals("Zákazka Řezáč.txt", entry.fullName());
        assertEquals(CZECH, text(archive.open(entry)));
    }

    @Test
    @DisplayName("An ordinary archive needs no ZIP64 records")
    void anOrdinaryArchiveNeedsNoZip64() throws IOException {
        byte[] bytes = zip(new Part("a.txt", "a", true), new Part("b.txt", "b", false));
        int end = endOfDirectory(bytes);

        // No ZIP64 locator in front of the end record: the plain directory is all there is.
        assertTrue(end < 20 || LittleEndian.i32(bytes, end - 20) != 0x07064b50);
        ZipArchive archive = ZipArchive.open(new BytesInput(bytes));
        assertEquals(Arrays.asList("a.txt", "b.txt"), names(archive));
        assertEquals("b", text(archive.open(archive.entries().get(1))));
    }

    @Test
    @DisplayName("An archive with a comment after the directory is found all the same")
    void anArchiveWithACommentIsRead() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.setComment("Vytvořeno pro zakázku 4471");
            zip.putNextEntry(new ZipEntry("a.txt"));
            zip.write("obsah".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }

        ZipArchive archive = ZipArchive.open(new BytesInput(bytes.toByteArray()));
        assertEquals("obsah", text(archive.open(archive.entries().get(0))));
    }

    /** A self-extractor has a program in front of the archive, and every offset is shifted by it. */
    @Test
    @DisplayName("An archive with something in front of it is read at its shifted offsets")
    void anArchiveWithAPrefixIsRead() throws IOException {
        byte[] archive = zip(new Part("a.txt", CZECH, false), new Part("b.txt", "druhy", true));
        byte[] prefix = new byte[3000];
        Arrays.fill(prefix, (byte) 'M');
        byte[] joined = new byte[prefix.length + archive.length];
        System.arraycopy(prefix, 0, joined, 0, prefix.length);
        System.arraycopy(archive, 0, joined, prefix.length, archive.length);

        ZipArchive read = ZipArchive.open(new BytesInput(joined));

        assertEquals(CZECH, text(read.open(read.entries().get(0))));
        assertEquals("druhy", text(read.open(read.entries().get(1))));
    }

    @Test
    @DisplayName("Something that is not an archive is refused")
    void somethingThatIsNotAnArchiveIsRefused() {
        assertThrows(IOException.class, () -> ZipArchive.open(new BytesInput(new byte[10])));
        assertThrows(IOException.class, () -> ZipArchive.open(new BytesInput(
                "tohle rozhodne neni zadny zip archiv, jen obycejny text".getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    @DisplayName("An empty archive has no entries")
    void anEmptyArchiveHasNoEntries() throws IOException {
        byte[] empty = {0x50, 0x4B, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};

        assertTrue(ZipArchive.open(new BytesInput(empty)).entries().isEmpty());
    }

    @Test
    @DisplayName("A damaged directory is refused rather than half read")
    void aDamagedDirectoryIsRefused() throws IOException {
        byte[] bytes = zip(new Part("a.txt", "a", false));
        int end = endOfDirectory(bytes);
        int directory = (int) LittleEndian.u32(bytes, end + 16);
        bytes[directory] = 0;

        assertThrows(IOException.class, () -> ZipArchive.open(new BytesInput(bytes)));
    }

    @Test
    @DisplayName("A stream over part of the input reads only that part")
    void aStreamOverPartOfTheInputReadsOnlyThatPart() throws IOException {
        byte[] data = "0123456789".getBytes(StandardCharsets.US_ASCII);
        BytesInput input = new BytesInput(data, 2, 6);

        assertEquals(6, input.length());
        assertEquals("345", text(input.stream(1, 3)));
        assertArrayEquals("234567".getBytes(StandardCharsets.US_ASCII), input.readAll(100));
        assertNotNull(input.stream());
    }
}
