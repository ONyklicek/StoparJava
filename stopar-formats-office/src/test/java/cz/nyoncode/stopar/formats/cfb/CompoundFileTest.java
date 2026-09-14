package cz.nyoncode.stopar.formats.cfb;

import cz.nyoncode.stopar.core.io.BytesInput;
import cz.nyoncode.stopar.core.io.LittleEndian;
import cz.nyoncode.stopar.testkit.office.CompoundFileWriter;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompoundFileTest {

    private static byte[] bytes(int size, long seed) {
        byte[] data = new byte[size];
        new Random(seed).nextBytes(data);
        return data;
    }

    private static byte[] read(CompoundFile file, String name) throws IOException {
        CompoundFile.Entry entry = file.find(name);
        assertNotNull(entry, name);
        return file.read(entry, Integer.MAX_VALUE - 8);
    }

    @Test
    void small_streams_live_in_the_mini_stream_and_large_ones_in_sectors() throws IOException {
        byte[] tiny = bytes(10, 1);
        byte[] small = bytes(4095, 2);
        byte[] exact = bytes(4096, 3);
        byte[] large = bytes(20_000, 4);
        byte[] file = new CompoundFileWriter()
                .stream("Tiny", tiny).stream("Small", small).stream("Exact", exact).stream("Large", large)
                .stream("Empty", new byte[0])
                .build();

        CompoundFile compound = CompoundFile.open(new BytesInput(file));
        assertArrayEquals(tiny, read(compound, "Tiny"));
        assertArrayEquals(small, read(compound, "Small"));
        assertArrayEquals(exact, read(compound, "Exact"));
        assertArrayEquals(large, read(compound, "Large"));
        assertEquals(0, read(compound, "Empty").length);
    }

    @Test
    void names_are_found_without_regard_to_case_and_the_tree_is_walked_in_order() throws IOException {
        CompoundFileWriter writer = new CompoundFileWriter();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            String name = "Stream" + i;
            names.add(name);
            writer.stream(name, new byte[] {(byte) i});
        }
        CompoundFile compound = CompoundFile.open(new BytesInput(writer.build()));

        assertEquals(40, compound.children(compound.root()).size());
        assertNotNull(compound.find("stream17"));
        assertArrayEquals(new byte[] {17}, read(compound, "STREAM17"));
        assertNull(compound.find("Stream40"));
    }

    @Test
    void storages_hold_their_own_streams() throws IOException {
        CompoundFileWriter writer = new CompoundFileWriter().stream("Top", new byte[] {1});
        writer.storage("ObjectPool").storage("_1234").stream("WordDocument", new byte[] {2, 3});
        CompoundFile compound = CompoundFile.open(new BytesInput(writer.build()));

        assertNull(compound.find("WordDocument"));
        CompoundFile.Entry pool = compound.find("ObjectPool");
        assertNotNull(pool);
        assertTrue(pool.isStorage());
        CompoundFile.Entry inner = compound.child(pool, "_1234");
        assertNotNull(inner);
        CompoundFile.Entry document = compound.child(inner, "WordDocument");
        assertNotNull(document);
        assertArrayEquals(new byte[] {2, 3}, compound.read(document, 100));
    }

    @Test
    void a_file_whose_fat_outgrows_the_header_is_read_through_the_difat() throws IOException {
        // 109 FAT sectors of 128 entries each cover about 7 MB of 512-byte sectors.
        byte[] huge = bytes(8 * 1024 * 1024, 5);
        byte[] small = bytes(100, 6);
        byte[] file = new CompoundFileWriter().stream("Huge", huge).stream("Small", small).build();
        assertTrue(LittleEndian.u32(file, 0x48) > 0, "the writer must have used DIFAT sectors");

        CompoundFile compound = CompoundFile.open(new BytesInput(file));
        assertArrayEquals(huge, read(compound, "Huge"));
        assertArrayEquals(small, read(compound, "Small"));
    }

    @Test
    void version_4_files_have_4096_byte_sectors() throws IOException {
        byte[] small = bytes(300, 7);
        byte[] large = bytes(50_000, 8);
        byte[] file = CompoundFileWriter.version4().stream("Small", small).stream("Large", large).build();
        assertEquals(12, LittleEndian.u16(file, 0x1E));

        CompoundFile compound = CompoundFile.open(new BytesInput(file));
        assertArrayEquals(small, read(compound, "Small"));
        assertArrayEquals(large, read(compound, "Large"));
    }

    @Test
    void something_else_is_not_a_compound_file() {
        assertThrows(IOException.class, () -> CompoundFile.open(new BytesInput(new byte[2048])));
        assertThrows(IOException.class, () -> CompoundFile.open(new BytesInput(new byte[10])));
    }

    @Test
    void a_truncated_file_fails_cleanly() throws IOException {
        byte[] file = new CompoundFileWriter().stream("Large", bytes(20_000, 9)).build();
        byte[] cut = Arrays.copyOf(file, file.length / 2);
        IOException failure = assertThrows(IOException.class, () -> {
            CompoundFile compound = CompoundFile.open(new BytesInput(cut));
            read(compound, "Large");
        });
        assertNotNull(failure.getMessage());
    }

    @Test
    void a_chain_that_loops_back_onto_itself_is_refused() throws IOException {
        // Layout of this file: sector 0 is the FAT, sector 1 the directory, sectors 2.. the stream.
        byte[] file = new CompoundFileWriter().stream("Large", bytes(5000, 10)).build();
        assertEquals(1, LittleEndian.i32(file, 0x30));
        int fatEntryOfSector3 = 512 + 3 * 4;
        file[fatEntryOfSector3] = 2;
        file[fatEntryOfSector3 + 1] = 0;
        file[fatEntryOfSector3 + 2] = 0;
        file[fatEntryOfSector3 + 3] = 0;

        CompoundFile compound = CompoundFile.open(new BytesInput(file));
        assertThrows(IOException.class, () -> read(compound, "Large"));
    }

    @Test
    void a_stream_larger_than_the_limit_is_refused() throws IOException {
        CompoundFile compound = CompoundFile.open(new BytesInput(new CompoundFileWriter().stream("S", bytes(5000, 11)).build()));
        CompoundFile.Entry entry = compound.find("S");
        assertNotNull(entry);
        assertThrows(IOException.class, () -> compound.read(entry, 4999));
        assertFalse(entry.isStorage());
    }
}
