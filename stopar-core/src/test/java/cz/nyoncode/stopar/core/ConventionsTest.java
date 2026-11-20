package cz.nyoncode.stopar.core;

import cz.nyoncode.stopar.core.util.Lists;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Conventions every production package of the core keeps. */
class ConventionsTest {

    private static final Path SOURCES = Paths.get("src", "main", "java");

    /**
     * Ways of opening a file for reading that keep it open for as long as the reading goes on, or that do
     * not share deleting on Windows. Whatever reads a user's file goes through {@code FileInput}, which
     * holds nothing between reads. {@code Files.readAllBytes} opens, reads and closes, and may stay.
     */
    private static final Pattern HOLDS_A_FILE = Pattern.compile(
            "new\\s+(?:[\\w.]+\\.)?(FileInputStream|FileReader|RandomAccessFile|ZipFile|JarFile)\\s*\\("
                    + "|FileChannel\\.open\\s*\\(|Files\\.(newInputStream|newByteChannel|newBufferedReader|lines)\\s*\\(");

    /**
     * Where opening a file directly is the point: {@code FileInput} itself, the class that makes
     * Windows refuse a scratch file on purpose to learn how it words the refusal, and the log follower,
     * which reads past the length a {@code FileInput} fixes when it opens — the bytes a logger wrote
     * since. It keeps the same rule: an NIO channel (sharing writing and deleting), opened and closed
     * within one look, nothing held between looks.
     */
    private static final Set<String> OPENS_FILES = new TreeSet<>(Arrays.asList("FileInput.java", "WindowsErrors.java",
            "LogFollower.java"));

    /** Every folder that holds at least one class. */
    private static Set<Path> packages() throws IOException {
        try (Stream<Path> walk = Files.walk(SOURCES)) {
            return walk.filter(p -> p.toString().endsWith(".java") && !p.getFileName().toString().equals("package-info.java"))
                    .map(Path::getParent)
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }

    @Test
    @DisplayName("Every production package is @NullMarked in its package-info")
    void everyPackageIsNullMarked() throws IOException {
        Set<Path> packages = packages();
        assertFalse(packages.isEmpty(), "no core packages found under " + SOURCES.toAbsolutePath());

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
                    || !(name.equals("cz.nyoncode.stopar.core.annotation")
                    || text.contains("import cz.nyoncode.stopar.core.annotation.NullMarked;"))) {
                missing.add(name + ": not @NullMarked");
            }
        }
        assertEquals(Lists.of(), missing);
    }

    @Test
    @DisplayName("Files are opened for reading only through FileInput")
    void filesAreOpenedOnlyThroughFileInput() throws IOException {
        List<String> violations = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(SOURCES)) {
            for (Path source : walk.filter(p -> p.toString().endsWith(".java")).sorted().collect(Collectors.toList())) {
                if (OPENS_FILES.contains(source.getFileName().toString())) {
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
        }
        assertEquals(Lists.of(), violations);
    }
}
