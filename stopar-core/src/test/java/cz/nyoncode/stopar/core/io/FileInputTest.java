package cz.nyoncode.stopar.core.io;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A file is open only while bytes come off the disk. The portable tests pin down what reading in
 * pieces must still get right; the Windows ones are the point of it, because only there does an open
 * file stand in anyone's way.
 */
class FileInputTest {

    @TempDir
    Path temp;

    /** Bytes that say where they are, so a piece read from the wrong place shows. */
    private static byte[] numbered(int size) {
        byte[] bytes = new byte[size];
        for (int i = 0; i < size; i++) {
            bytes[i] = (byte) (i * 31 + 7);
        }
        return bytes;
    }

    private Path write(String name, byte[] bytes) throws IOException {
        return Files.write(temp.resolve(name), bytes);
    }

    private static byte[] everything(RandomInput input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = input.stream()) {
            byte[] chunk = new byte[7];
            int n;
            while ((n = in.read(chunk)) > 0) {
                out.write(chunk, 0, n);
            }
        }
        return out.toByteArray();
    }

    @Test
    @DisplayName("A small file is read whole when opened, and what happens to it afterwards does not matter")
    void smallFileIsReadWholeAtOnce() throws IOException {
        byte[] content = numbered(100);
        Path file = write("maly.log", content);

        try (FileInput input = new FileInput(file, 1000, 10)) {
            Files.write(file, new byte[] {1, 2, 3});
            assertEquals(100, input.length());
            assertArrayEquals(content, everything(input));

            Files.delete(file);
            byte[] tail = new byte[5];
            input.readFully(95, tail, 0, 5);
            assertArrayEquals(Arrays.copyOfRange(content, 95, 100), tail);
        }
    }

    @Test
    @DisplayName("A big file read in pieces gives the same bytes at every position, across piece boundaries")
    void bigFileReadInPiecesMatches() throws IOException {
        byte[] content = numbered(3000);
        Path file = write("velky.log", content);

        try (FileInput input = new FileInput(file, 300, 200)) {
            assertEquals(3000, input.length());
            assertArrayEquals(content, everything(input));

            // Backwards and across boundaries, the way a ZIP or PDF reader jumps about.
            for (int position : new int[] {2990, 0, 199, 200, 1500, 263, 1, 64, 65}) {
                byte[] bytes = new byte[10];
                input.readFully(position, bytes, 0, bytes.length);
                assertArrayEquals(Arrays.copyOfRange(content, position, position + 10), bytes, "at " + position);
            }

            // Bigger than a piece comes together from several.
            byte[] large = new byte[900];
            input.readFully(333, large, 0, large.length);
            assertArrayEquals(Arrays.copyOfRange(content, 333, 1233), large);

            assertEquals(-1, input.read(3000, new byte[4], 0, 4));
            assertThrows(EOFException.class, () -> input.readFully(2995, new byte[10], 0, 10));
        }
    }

    @Test
    @DisplayName("A log that grows while it is read is read as far as it reached when the search got to it")
    void growingFileIsReadToItsFirstLength() throws IOException {
        byte[] content = numbered(3000);
        Path file = write("roste.log", content);

        try (FileInput input = new FileInput(file, 300, 200)) {
            try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.APPEND)) {
                out.write(numbered(200));
            }
            assertEquals(3000, input.length());
            assertArrayEquals(content, everything(input));
        }
    }

    @Test
    @DisplayName("A big file that gets shorter mid-read is reported as changed, not passed off as whole")
    void shrunkFileIsReportedAsChanged() throws IOException {
        Path file = write("zkraceny.log", numbered(3000));

        try (FileInput input = new FileInput(file, 300, 200)) {
            Files.write(file, numbered(80));
            FileSystemException changed = assertThrows(FileSystemException.class,
                    () -> input.readFully(300, new byte[10], 0, 10));
            assertEquals(FileInput.CHANGED, changed.getReason());
        }
    }

    /** Another file under the same name, as big or bigger: what a rotation that recreates the log leaves. */
    private static byte[] other(int size) {
        byte[] bytes = new byte[size];
        for (int i = 0; i < size; i++) {
            bytes[i] = (byte) (i * 17 + 3);
        }
        return bytes;
    }

    @Test
    @DisplayName("A file replaced by a bigger one is caught where reading goes on from the last piece")
    void replacedFileIsCaughtAtTheSeam() throws IOException {
        Path file = write("rotace.log", numbered(3000));

        try (FileInput input = new FileInput(file, 300, 200)) {
            Files.write(file, other(5000));
            FileSystemException changed = assertThrows(FileSystemException.class, () -> everything(input));
            assertEquals(FileInput.CHANGED, changed.getReason());
        }
    }

    @Test
    @DisplayName("A file replaced by a bigger one is caught by its first bytes when reading jumps elsewhere")
    void replacedFileIsCaughtByItsHead() throws IOException {
        Path file = write("rotace.log", numbered(3000));

        try (FileInput input = new FileInput(file, 300, 200)) {
            Files.write(file, other(5000));
            FileSystemException changed = assertThrows(FileSystemException.class,
                    () -> input.readFully(2000, new byte[10], 0, 10));
            assertEquals(FileInput.CHANGED, changed.getReason());
        }
    }

    @Test
    @DisplayName("A file not read through is opened for its head only; the rest is read if asked for, in one go")
    void fileNotReadThroughReadsItsHeadOnly() throws IOException {
        byte[] content = numbered(3000);
        Path file = write("fotka.jpg", content);

        try (FileInput input = new FileInput(file, 4000, 200, 64)) {
            assertEquals(3000, input.length());
            byte[] head = new byte[64];
            input.readFully(0, head, 0, head.length);
            assertArrayEquals(Arrays.copyOf(content, 64), head);

            Files.delete(file);
            // Nothing past the head was read when the file was opened.
            assertThrows(java.nio.file.NoSuchFileException.class, () -> input.readFully(100, new byte[10], 0, 10));
        }

        write("fotka.jpg", content);
        try (FileInput input = new FileInput(file, 4000, 200, 64)) {
            assertArrayEquals(content, everything(input));
        }
    }

    @Test
    @DisplayName("A big file not read through goes on in pieces after its head, and a replaced one is caught")
    void bigFileNotReadThroughGoesOnInPieces() throws IOException {
        byte[] content = numbered(3000);
        Path file = write("video.mp4", content);

        try (FileInput input = new FileInput(file, 1000, 200, 64)) {
            assertArrayEquals(content, everything(input));
        }
        try (FileInput input = new FileInput(file, 4000, 200, 64)) {
            Files.write(file, other(3000));
            FileSystemException changed = assertThrows(FileSystemException.class,
                    () -> input.readFully(500, new byte[10], 0, 10));
            assertEquals(FileInput.CHANGED, changed.getReason());
        }
    }

    @Test
    @DisplayName("An empty file is read as empty")
    void emptyFile() throws IOException {
        try (FileInput input = new FileInput(write("prazdny.txt", new byte[0]))) {
            assertEquals(0, input.length());
            assertEquals(-1, input.read(0, new byte[1], 0, 1));
        }
    }

    // ---------------------------------------------------------------- Windows, where an open file is in the way

    @Test
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Mid-read, a log can be deleted and created again under the same name")
    void logCanBeRotatedMidRead() throws IOException {
        Path file = write("aplikace.log", numbered(3000));

        try (FileInput input = new FileInput(file, 300, 200)) {
            input.readFully(500, new byte[10], 0, 10);

            Files.move(file, temp.resolve("aplikace.1.log"));
            Files.write(file, numbered(10));
            Files.delete(file);
            Files.write(file, numbered(20));
            assertTrue(Files.isRegularFile(file));
        }
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Mid-read, a log can be written to and the folder around it renamed")
    void nothingIsHeldBetweenPieces() throws IOException {
        Path folder = Files.createDirectory(temp.resolve("logy"));
        Path file = Files.write(folder.resolve("aplikace.log"), numbered(3000));

        try (FileInput input = new FileInput(file, 300, 200)) {
            input.readFully(500, new byte[10], 0, 10);

            try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.APPEND)) {
                out.write(numbered(10));
            }
            // Windows refuses to rename a folder while any file inside it is open, whatever the sharing.
            Path renamed = Files.move(folder, temp.resolve("logy-stare"));
            assertFalse(Files.exists(folder));
            assertTrue(Files.isRegularFile(renamed.resolve("aplikace.log")));
        }
    }
}
