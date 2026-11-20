package cz.nyoncode.stopar.core.log;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Following a log as it is written, truncated, rotated and recreated. */
class LogFollowerTest {

    @TempDir
    Path temp;

    private static void append(Path file, String text) throws IOException {
        append(file, text, StandardCharsets.UTF_8);
    }

    private static void append(Path file, String text, Charset charset) throws IOException {
        try (OutputStream out = Files.newOutputStream(file, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            out.write(text.getBytes(charset));
        }
    }

    @Test
    @DisplayName("Lines come once each, an unfinished line waits until it is finished")
    void followsAppends() throws IOException {
        Path log = temp.resolve("app.log");
        append(log, "prvni\r\ndruhy\npul");
        LogFollower follower = new LogFollower(log);

        LogFollower.Update first = follower.poll();
        assertTrue(first.reset());
        assertEquals(Arrays.asList("prvni", "druhy"), first.lines());
        assertEquals("pul", first.partial());

        assertFalse(follower.poll().changed(), "nothing new, nothing read");

        append(log, "ka řádku\ntreti\n");
        LogFollower.Update second = follower.poll();
        assertFalse(second.reset());
        assertEquals(Arrays.asList("pulka řádku", "treti"), second.lines());
        assertNull(second.partial());
    }

    @Test
    @DisplayName("The file stays free: it can be written, renamed and deleted between looks")
    void neverHoldsTheFile() throws IOException {
        Path log = temp.resolve("app.log");
        append(log, "a\n");
        LogFollower follower = new LogFollower(log);
        follower.poll();

        append(log, "b\n");
        Path rotated = temp.resolve("app.log.1");
        Files.move(log, rotated);
        LogFollower.Update gone = follower.poll();
        assertTrue(gone.missing());
        Files.delete(rotated);

        append(log, "novy\n");
        LogFollower.Update again = follower.poll();
        assertTrue(again.reset());
        assertEquals(Collections.singletonList("novy"), again.lines());
    }

    @Test
    @DisplayName("A truncated or rewritten file is read again from the start")
    void truncation() throws IOException {
        Path log = temp.resolve("app.log");
        append(log, "stary radek jedna\nstary radek dva\n");
        LogFollower follower = new LogFollower(log);
        follower.poll();

        Files.write(log, "x\n".getBytes(StandardCharsets.UTF_8));
        LogFollower.Update update = follower.poll();
        assertTrue(update.reset());
        assertEquals(Collections.singletonList("x"), update.lines());

        Files.write(log, "jiny zacatek, delsi nez predtim\n".getBytes(StandardCharsets.UTF_8));
        LogFollower.Update replaced = follower.poll();
        assertTrue(replaced.reset());
        assertEquals(Collections.singletonList("jiny zacatek, delsi nez predtim"), replaced.lines());
    }

    @Test
    @DisplayName("A big file shows its end, from a whole line, and says how much was left out")
    void bigFileShowsItsEnd() throws IOException {
        Path log = temp.resolve("big.log");
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 1000; i++) {
            text.append("radek ").append(i).append('\n');
        }
        append(log, text.toString());
        LogFollower.Update update = new LogFollower(log, 2048).poll();
        assertTrue(update.skipped() > 0);
        assertEquals("radek 999", update.lines().get(update.lines().size() - 1));
        assertTrue(update.lines().get(0).startsWith("radek "), update.lines().get(0));
        assertTrue(update.lines().size() < 1000);
    }

    @Test
    @DisplayName("Old Windows encoding and UTF-16 with a mark are read right")
    void encodings() throws IOException {
        Path ansi = temp.resolve("ansi.log");
        append(ansi, "Chyba při ukládání\n", Charset.forName("windows-1250"));
        assertEquals(Collections.singletonList("Chyba při ukládání"), new LogFollower(ansi).poll().lines());

        Path wide = temp.resolve("wide.log");
        append(wide, "﻿Řádek jedna\r\ndva\r\n", StandardCharsets.UTF_16LE);
        LogFollower follower = new LogFollower(wide);
        assertEquals(Arrays.asList("Řádek jedna", "dva"), follower.poll().lines());
        append(wide, "tri\r\n", StandardCharsets.UTF_16LE);
        assertEquals(Collections.singletonList("tri"), follower.poll().lines());
    }
}
