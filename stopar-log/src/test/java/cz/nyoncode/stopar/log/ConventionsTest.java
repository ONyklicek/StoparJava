package cz.nyoncode.stopar.log;

import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The conventions of the core, kept by the log reader too: a user's file is never held open, and every
 * package is {@code @NullMarked}.
 */
class ConventionsTest {

    private static final Path SOURCES = Paths.get("src", "main", "java");

    /** The one class here that opens a file itself: the log follower. */
    private static final String FOLLOWER = "LogFollower.java";

    /**
     * Ways of opening a file that keep it open for as long as the reading goes on, or that do not share
     * deleting on Windows; the same list as the core's {@code ConventionsTest}.
     */
    private static final Pattern HOLDS_A_FILE = Pattern.compile(
            "new\\s+(?:[\\w.]+\\.)?(FileInputStream|FileReader|RandomAccessFile|ZipFile|JarFile)\\s*\\("
                    + "|FileChannel\\.open\\s*\\(|Files\\.(newInputStream|newByteChannel|newBufferedReader|lines)\\s*\\(");

    /** A channel kept in a field would outlive the look that opened it. */
    private static final Pattern CHANNEL_FIELD = Pattern.compile(
            "^ {4}(?:(?:private|protected|public|static|final|volatile|transient)\\s+)*FileChannel\\s+\\w+\\s*[;=]");

    private static List<Path> sources() throws IOException {
        try (Stream<Path> walk = Files.walk(SOURCES)) {
            return walk.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList());
        }
    }

    @Test
    @DisplayName("No class but the log follower opens a file directly")
    void onlyTheFollowerOpensFiles() throws IOException {
        List<String> violations = new ArrayList<>();
        for (Path source : sources()) {
            if (source.getFileName().toString().equals(FOLLOWER)) {
                continue;
            }
            List<String> lines = Files.readAllLines(source, StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                Matcher matcher = HOLDS_A_FILE.matcher(lines.get(i));
                if (matcher.find()) {
                    violations.add(SOURCES.relativize(source) + ":" + (i + 1) + ": " + matcher.group());
                }
            }
        }
        assertEquals(Lists.of(), violations);
    }

    @Test
    @DisplayName("The log follower opens a log only as a channel closed within the same look")
    void followerHoldsNothingBetweenLooks() throws IOException {
        Path follower = null;
        for (Path source : sources()) {
            if (source.getFileName().toString().equals(FOLLOWER)) {
                follower = source;
            }
        }
        assertFalse(follower == null, FOLLOWER + " not found under " + SOURCES.toAbsolutePath());

        List<String> lines = Files.readAllLines(follower, StandardCharsets.UTF_8);
        List<String> violations = new ArrayList<>();
        int opens = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Matcher matcher = HOLDS_A_FILE.matcher(line);
            while (matcher.find()) {
                if (matcher.group().startsWith("FileChannel.open")) {
                    opens++;
                } else {
                    violations.add((i + 1) + ": opened otherwise than as a FileChannel: " + matcher.group());
                }
            }
            if (CHANNEL_FIELD.matcher(line).find()) {
                violations.add((i + 1) + ": a channel kept in a field: " + line.trim());
            }
        }
        String text = String.join("\n", lines);
        if (opens != 1) {
            violations.add("FileChannel.open found " + opens + " times, expected once");
        }
        if (!text.contains("try (FileChannel ")) {
            violations.add("the opened channel is not closed by a try-with-resources");
        }
        assertEquals(Lists.of(), violations);
    }

    @Test
    @DisplayName("Every production package is @NullMarked in its package-info")
    void everyPackageIsNullMarked() throws IOException {
        Set<Path> packages = new TreeSet<>();
        for (Path source : sources()) {
            if (!source.getFileName().toString().equals("package-info.java")) {
                packages.add(source.getParent());
            }
        }
        assertFalse(packages.isEmpty(), "no packages found under " + SOURCES.toAbsolutePath());

        List<String> missing = new ArrayList<>();
        for (Path folder : packages) {
            Path info = folder.resolve("package-info.java");
            String name = SOURCES.relativize(folder).toString().replace(folder.getFileSystem().getSeparator(), ".");
            if (!Files.isRegularFile(info)) {
                missing.add(name + ": no package-info.java");
                continue;
            }
            String text = new String(Files.readAllBytes(info), StandardCharsets.UTF_8);
            if (!text.matches("(?s).*@NullMarked\\s+package\\s+" + name.replace(".", "\\.") + "\\s*;.*")
                    || !text.contains("import cz.nyoncode.stopar.core.annotation.NullMarked;")) {
                missing.add(name + ": not @NullMarked");
            }
        }
        assertEquals(Lists.of(), missing);
    }
}
