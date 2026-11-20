package cz.nyoncode.stopar.core.log;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A logger writing as fast as it can while the reader follows it far more often than the window does
 * (every millisecond instead of every 500). The writer must never fail, and every line must arrive
 * exactly once and whole — also when the writes cut a line, or a Czech character, in half.
 */
class LogFollowerStressTest {

    private static final int LINES = 20_000;

    @TempDir
    Path temp;

    private static String line(int n) {
        return "2026-11-20 14:03:22,481 INFO [worker-" + (n % 7) + "] záznam č. " + n + " – Řezáč, žluťoučký kůň";
    }

    /** Polls until told to stop, then once more; every whole line it was given, in order. */
    /** Looks that found a line still being written: proof the reader really looked while the writer was mid-line. */
    private final java.util.concurrent.atomic.AtomicInteger halfLines = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicInteger looks = new java.util.concurrent.atomic.AtomicInteger();

    private Thread follow(LogFollower follower, List<String> seen, List<Throwable> failures, AtomicBoolean done) {
        Thread thread = new Thread(() -> {
            try {
                boolean last = false;
                while (true) {
                    LogFollower.Update update = follower.poll();
                    looks.incrementAndGet();
                    if (update.partial() != null) {
                        halfLines.incrementAndGet();
                    }
                    if (update.reset() && !update.missing()) {
                        // a new file after a rotation: what follows is its content
                        seen.add("<reset>");
                    }
                    seen.addAll(update.lines());
                    if (update.more()) {
                        continue;
                    }
                    if (last) {
                        return;
                    }
                    last = done.get();
                    Thread.sleep(1);
                }
            } catch (Throwable e) {
                failures.add(e);
            }
        }, "follower");
        thread.start();
        return thread;
    }

    @Test
    @DisplayName("A logger holding the file open is never in the way, and no line is lost or doubled")
    void loggerHoldingTheFileOpen() throws Exception {
        Path log = temp.resolve("server.log");
        Files.createFile(log);
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean done = new AtomicBoolean();
        Thread reader = follow(new LogFollower(log), seen, failures, done);

        Random random = new Random(42);
        // Held open for the whole run, as log4j, logback and most .NET loggers do.
        try (OutputStream out = Files.newOutputStream(log, StandardOpenOption.APPEND)) {
            for (int n = 0; n < LINES; n++) {
                byte[] bytes = (line(n) + (n % 3 == 0 ? "\r\n" : "\n")).getBytes(StandardCharsets.UTF_8);
                // Written in pieces that cut the line — and now and then a character — in half.
                int at = 0;
                while (at < bytes.length) {
                    int piece = Math.min(bytes.length - at, 1 + random.nextInt(40));
                    out.write(bytes, at, piece);
                    out.flush();
                    at += piece;
                }
                if (n % 500 == 0) {
                    Thread.sleep(1);
                }
            }
        }
        done.set(true);
        reader.join(60_000);

        assertTrue(failures.isEmpty(), failures.toString());
        List<String> lines = new ArrayList<>(seen);
        lines.remove("<reset>");
        assertEquals(LINES, lines.size(), "every line exactly once");
        assertTrue(halfLines.get() > 0, "the reader looked while a line was half written");
        for (int n = 0; n < LINES; n++) {
            assertEquals(line(n), lines.get(n));
        }
    }

    @Test
    @DisplayName("A logger opening the file for each write, and a rotation half way, are never in the way")
    void loggerReopeningAndRotating() throws Exception {
        Path log = temp.resolve("server.log");
        Files.createFile(log);
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean done = new AtomicBoolean();
        Thread reader = follow(new LogFollower(log), seen, failures, done);

        int rotateAt = LINES / 4;
        for (int n = 0; n < LINES / 2; n++) {
            if (n == rotateAt) {
                // Rotation as most tools do it: the old file renamed away, a new one begun under the name.
                Files.move(log, temp.resolve("server.log.1"));
            }
            try (OutputStream out = Files.newOutputStream(log, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                out.write((line(n) + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        done.set(true);
        reader.join(60_000);

        assertTrue(failures.isEmpty(), failures.toString());
        // After the last reset is the new file, whole and in order.
        List<String> lines = new ArrayList<>(seen);
        int reset = lines.lastIndexOf("<reset>");
        List<String> after = lines.subList(reset + 1, lines.size());
        assertEquals(LINES / 2 - rotateAt, after.size());
        for (int i = 0; i < after.size(); i++) {
            assertEquals(line(rotateAt + i), after.get(i));
        }
        assertTrue(Files.isRegularFile(temp.resolve("server.log.1")));
    }

    // ---------------------------------------------------------------- Windows, where an open file is in the way

    @Test
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Windows: between looks nothing is open — the folder of the log can even be renamed")
    void nothingIsHeldBetweenLooks() throws IOException {
        Path folder = Files.createDirectory(temp.resolve("logy"));
        Path log = folder.resolve("server.log");
        Files.write(log, (line(0) + "\n").getBytes(StandardCharsets.UTF_8));
        LogFollower follower = new LogFollower(log);

        for (int round = 0; round < 50; round++) {
            follower.poll();
            Files.write(log, (line(round + 1) + "\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
            follower.poll();
            // Windows refuses to rename a folder while any file inside it is open, whatever the sharing.
            Path moved = Files.move(folder, temp.resolve("logy-" + round));
            assertFalse(Files.exists(folder));
            Files.move(moved, folder);
        }
        // and the log itself can be deleted, as a rotation would
        follower.poll();
        Files.delete(log);
        assertTrue(follower.poll().missing());
    }

    @Test
    @EnabledOnOs(OS.WINDOWS)
    @DisplayName("Windows: a logger that opens without sharing deletion still writes while the reader looks")
    void writerWithoutDeleteSharingIsNeverRefused() throws Exception {
        Path log = temp.resolve("server.log");
        Files.createFile(log);
        List<String> seen = Collections.synchronizedList(new ArrayList<>());
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        AtomicBoolean done = new AtomicBoolean();
        Thread reader = follow(new LogFollower(log), seen, failures, done);

        // java.io opens sharing reading and writing but not deletion — the strictest a usual logger gets.
        for (int n = 0; n < 2000; n++) {
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(log.toFile(), true)) {
                out.write((line(n) + "\r\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        done.set(true);
        reader.join(60_000);

        assertTrue(failures.isEmpty(), failures.toString());
        List<String> lines = new ArrayList<>(seen);
        lines.remove("<reset>");
        assertEquals(2000, lines.size());
    }
}
