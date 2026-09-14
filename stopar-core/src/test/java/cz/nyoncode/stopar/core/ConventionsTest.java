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
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Conventions every production package of the core keeps. */
class ConventionsTest {

    private static final Path SOURCES = Paths.get("src", "main", "java");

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
}
