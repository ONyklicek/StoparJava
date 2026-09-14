package cz.nyoncode.stopar.app;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Project-wide rules the compiler cannot check: every production package declares its nullness default,
 * and no production source imports anything that is not the JDK or the project itself.
 */
class CodeConventionsTest {

    private static final Path PROJECT = Paths.get("..").toAbsolutePath().normalize();

    private static final Pattern IMPORT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([\\w.]+(?:\\.\\*)?)\\s*;");

    private static final List<String> ALLOWED = Arrays.asList("java.", "javax.", "org.w3c.dom.", "org.xml.sax.", "cz.nyoncode.stopar.");

    @Test
    void everyPackageIsNullMarked() throws IOException {
        List<String> missing = new ArrayList<>();
        List<Path> packages = packages();
        for (Path dir : packages) {
            Path info = dir.resolve("package-info.java");
            if (!Files.isRegularFile(info)
                    || !new String(Files.readAllBytes(info), StandardCharsets.UTF_8).contains("@NullMarked")) {
                missing.add(PROJECT.relativize(dir).toString());
            }
        }
        assertTrue(packages.size() > 15, "sources not found from " + PROJECT);
        assertEquals(Collections.emptyList(), missing, "packages without @NullMarked");
    }

    @Test
    void productionCodeImportsOnlyTheJdkAndTheProject() throws IOException {
        List<String> offending = new ArrayList<>();
        for (Path file : javaSources()) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                Matcher m = IMPORT.matcher(line);
                if (m.find() && ALLOWED.stream().noneMatch(m.group(1)::startsWith)) {
                    offending.add(PROJECT.relativize(file) + ": " + m.group(1));
                }
            }
        }
        assertEquals(Collections.emptyList(), offending);
    }

    private static List<Path> packages() throws IOException {
        List<Path> result = new ArrayList<>();
        for (Path file : javaSources()) {
            Path dir = file.getParent();
            if (!file.getFileName().toString().equals("package-info.java") && !result.contains(dir)) {
                result.add(dir);
            }
        }
        return result;
    }

    /** Main sources of every shipped module; the testkit only ever runs inside tests. */
    private static List<Path> javaSources() throws IOException {
        List<Path> result = new ArrayList<>();
        try (Stream<Path> modules = Files.list(PROJECT)) {
            for (Path module : modules.filter(p -> p.getFileName().toString().startsWith("stopar-")
                    && !p.getFileName().toString().equals("stopar-testkit")).sorted().collect(Collectors.toList())) {
                Path main = module.resolve("src/main/java");
                if (Files.isDirectory(main)) {
                    try (Stream<Path> files = Files.walk(main)) {
                        files.filter(p -> p.toString().endsWith(".java")).forEach(result::add);
                    }
                }
            }
        }
        return result;
    }
}
