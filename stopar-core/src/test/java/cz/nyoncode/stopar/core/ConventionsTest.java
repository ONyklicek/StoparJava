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
     * Ways of opening a file that keep it open while it is searched, or that do not share deleting on
     * Windows. What the search reads goes through {@code FileInput}, which holds nothing between reads.
     */
    private static final Pattern HOLDS_A_FILE = Pattern.compile(
            "new\\s+(?:[\\w.]+\\.)?(FileInputStream|FileReader|RandomAccessFile|ZipFile|JarFile)\\s*\\(|FileChannel\\.open\\s*\\(");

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
                if (source.getFileName().toString().equals("FileInput.java")) {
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
